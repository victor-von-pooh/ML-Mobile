package io.github.victor_von_pooh.mlmobile.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 端末に覚える値のファイル (アプリだけが読める置き場に置かれる).
 *
 * `by preferencesDataStore` は, 1 つのファイルに 1 つの DataStore を作って使い回す書き方.
 * 同じファイルに 2 つの DataStore を作ると壊れるので, ファイルの外側 (トップレベル) に 1 度だけ書く.
 */
val Context.connectionDataStore: DataStore<Preferences> by preferencesDataStore(name = "connection")

/**
 * つなぐ先の ML-Studio (宛先とトークン) と, 学習の終わりの知らせを読んだ所までの時刻 (`since`) を覚える.
 *
 * 覚えられる ML-Studio は [MAX_STUDIOS] 件まで. 今使う 1 件は `url`, `token_encrypted`, `events_since`, `studio_name` の欄に置き
 * ([connection] はこれだけを流す), ほかの件は 1 つの欄 `other_studios` に宛先, 名前, 暗号にしたトークンの並びとして置く.
 * 切り替えは, 2 つの置き場の間で暗号のままの文字を入れ替えるだけで, トークンを復号して書き直さない.
 * 今使う 1 件の欄は前の版と同じなので, 前の版の保存は移さずにそのまま読める (移行で失敗して今の接続を壊す道が無い).
 *
 * トークンは [cipher] で暗号にしてから書く (DataStore のファイルを読まれても, トークンをそのまま渡さないため).
 * 宛先と `since` は秘密ではないので, 平文のまま書く.
 *
 * `since` は「どの時刻より後に終わった学習をまだ知らせていないか」の印で, つなぐ先ごとの値なので,
 * つなぐ先と同じファイルに置き, つなぐ先を変えるときは同じ書き込みで消す (別の ML-Studio の時刻を引き継がないため).
 *
 * DataStore は値を非同期に読み書きし, 変わるたびに新しい値を Flow で流す.
 * 画面を描く糸 (スレッド. 処理を 1 つずつ順に進める流れ. このアプリのコメントでは「糸」と呼ぶ) を
 * ファイルの読み書きで止めないため, SharedPreferences でなくこちらを使う.
 * 控え (backup) は切ってあるので, ここに書いた値はクラウドや新しい端末に写らない.
 *
 * アプリの中で 1 つだけ作って使う ([io.github.victor_von_pooh.mlmobile.AppContainer]). 平文の移行に失敗した回数は,
 * このインスタンスの寿命 (= アプリの 1 回の起動) につき 1 回までしか増やさない ([recordMigrationFailure]).
 *
 * @param cipher トークンの暗号と復号. 本物は [KeystoreTokenCipher], 単体テストでは偽物を渡す
 * @param onForget つなぐ先を消したとき, 替えたとき, 読めなくて捨てたときに呼ぶ. 別の ML-Studio の問題の履歴 (写真の履歴) が
 *   残らないよう, 端末に残した物を消す側が渡す
 */
class ConnectionStore(
    private val dataStore: DataStore<Preferences>,
    private val cipher: TokenCipher,
    private val onForget: suspend () -> Unit = {},
) {
    /**
     * 覚えたつなぐ先. 覚えていなければ null.
     *
     * 読むたびにトークンを復号する. 読み直しても戻らない失敗 (鍵が無い, 暗号文が壊れているなど) なら
     * ([discardUnreadable]) 覚えた物を消して null にする. 一時の失敗なら消さずに null を返し, 次に読むときにやり直す
     * (そのとき接続の画面は [hasUnreadableSaved] で, 何も覚えていないのとは別の案内を出す).
     * 暗号にする前の形 (平文) で覚えた値が残っていれば, そのまま使い, 暗号にして書き直す ([migrate]).
     */
    val connection: Flow<Connection?> = dataStore.data.map { preferences ->
        val url = preferences[URL]
        val encrypted = preferences[ENCRYPTED_TOKEN]
        val legacyToken = preferences[TOKEN]
        when {
            url == null -> null
            encrypted != null -> when (val result = decrypt(encrypted)) {
                is Decrypted.Token -> Connection(url, result.value)
                // 読み直しても戻らない失敗だけ消す
                Decrypted.Permanent -> {
                    discardUnreadable(encrypted)
                    null
                }
                // 一時の失敗は消さず, 今回は読めなかったことにする (次に読むときにやり直す)
                Decrypted.Temporary -> null
            }
            legacyToken != null -> if (migrate(legacyToken)) Connection(url, legacyToken) else null
            else -> null
        }
    }


    /**
     * 覚えた ML-Studio の一覧 (今使う 1 件が先頭, 残りは新しく使った順). トークンは含まない (復号もしない).
     * 設定の画面が出す物で, 切り替えと削除は宛先 [SavedStudio.url] で指す.
     */
    val studios: Flow<List<SavedStudio>> = dataStore.data.map { preferences ->
        buildList {
            preferences[URL]?.let { add(SavedStudio(it, preferences[NAME], active = true)) }
            readOthers(preferences).forEach { add(SavedStudio(it.url, it.name, active = false)) }
        }
    }

    /**
     * 宛先 [url] の ML-Studio を, 上限を超えずに [save] できるか.
     * もう覚えている宛先なら上書きか切り替えなので真. 新しい宛先は, 覚えた件数が [MAX_STUDIOS] 未満のときだけ真.
     * 接続コードを交換する前 (使い捨ての接続コードを無駄にする前) に調べるのに使う.
     */
    suspend fun canSave(url: String): Boolean {
        val list = studios.first()
        return list.any { it.url == url } || list.size < MAX_STUDIOS
    }

    /**
     * 覚えたトークンを読めなくて消したままか.
     *
     * 真なら, 接続の画面で QR コードを読み直す案内を出す. 次に [save] か [clear] を呼ぶまで真のまま
     * (知らせの確認が裏で先に消したときも, アプリを開いたときに案内を出せるように, 値を書いて残す).
     */
    suspend fun wasDiscarded(): Boolean = dataStore.data.first()[DISCARDED] == true

    /**
     * 覚えたつなぐ先があるのに, 一時の失敗で今は読めないか.
     *
     * [connection] が null で [wasDiscarded] も偽のとき, これが真なら「何も覚えていない」のでなく「今は読めない」.
     * アプリを開き直せば読めるかもしれないので, 消さずに案内する.
     */
    suspend fun hasUnreadableSaved(): Boolean {
        val preferences = dataStore.data.first()
        return preferences[URL] != null && preferences[ENCRYPTED_TOKEN] != null
    }

    /**
     * つなぐ先を覚えて, 今使う 1 件にする. [name] は ML-Studio の名前 (`GET /info`. 分からなければ null).
     *
     * - 今使う宛先と同じなら上書き (QR コードを読み直しただけ). `since` は残し, つながらなかった間に終わった学習も知らせる
     * - 覚えてある別の宛先と同じなら, その件を今使う 1 件にして, 今まで使っていた件を覚えたままほかの件へ回す
     * - 新しい宛先なら, 今まで使っていた件をほかの件へ回して足す
     *
     * 宛先が替わったら `since` を消し (別の ML-Studio の時刻を引き継がないため), [onForget] を呼ぶ.
     * 新しい宛先で [MAX_STUDIOS] 件を超えるときは何も書かずに投げる (前もって [canSave] で調べる).
     *
     * @throws TokenCipherException トークンを暗号にできなかったとき (何も書かない)
     * @throws TooManyStudiosException 覚えられる件数を超えるとき (何も書かない)
     */
    suspend fun save(connection: Connection, name: String? = null) {
        // 暗号にするのは edit の外で先に行う (失敗したら何も書かずに投げ, edit の中を短く保つ)
        val encrypted = cipher.encrypt(connection.token).encode()
        // edit の中の書き換えはまとめて 1 度にファイルへ書かれる (途中で止まっても半分だけ書かれない)
        var changed = false
        var full = false
        editAndForget(forget = { changed }) { preferences ->
            val activeUrl = preferences[URL]
            val others = readOthers(preferences)
            val same = others.firstOrNull { it.url == connection.url }
            if (activeUrl != connection.url) {
                val pushed = activeAsStored(preferences)
                val rest = others.filterNot { it.url == connection.url }
                if ((pushed?.let { 1 } ?: 0) + rest.size + 1 > MAX_STUDIOS) {
                    full = true
                    return@editAndForget
                }
                writeOthers(preferences, listOfNotNull(pushed) + rest)
                preferences.remove(EVENTS_SINCE)
                preferences.remove(WARNINGS_NOTIFIED)
                preferences.remove(RESULTS_SEEN)
                changed = activeUrl != null
            } else if (same != null) {
                writeOthers(preferences, others - same)
            }
            preferences[URL] = connection.url
            preferences[ENCRYPTED_TOKEN] = encrypted
            val shownName = name ?: if (activeUrl == connection.url) preferences[NAME] else same?.name
            if (shownName == null) preferences.remove(NAME) else preferences[NAME] = shownName
            preferences.remove(TOKEN)
            preferences.remove(DISCARDED)
            preferences.remove(MIGRATION_FAILURES)
        }
        if (full) throw TooManyStudiosException()
    }

    /**
     * 覚えてある別の ML-Studio [url] に切り替える. 今まで使っていた件は覚えたまま, ほかの件へ回す.
     *
     * 切り替えると `since` は消え (知らせは切り替えた先の基準から数え直す. 長く使っていなかった先の古い学習をまとめて知らせないため),
     * [onForget] で写真の履歴も消える (別の ML-Studio の問題の履歴を残さないため).
     * 切り替える前に, 先のトークンを復号できるか調べる. 読み直しても戻らない失敗ならその件を消し,
     * 一時の失敗なら何も変えない. 今使っている宛先と同じなら何もせず [SwitchResult.Switched].
     */
    suspend fun switchTo(url: String): SwitchResult {
        var result: SwitchResult = SwitchResult.NotFound
        var changed = false
        editAndForget(forget = { changed }) { preferences ->
            if (preferences[URL] == url) {
                result = SwitchResult.Switched
                return@editAndForget
            }
            val others = readOthers(preferences)
            val target = others.firstOrNull { it.url == url } ?: return@editAndForget
            when (decrypt(target.token)) {
                is Decrypted.Permanent -> {
                    writeOthers(preferences, others - target)
                    result = SwitchResult.Unreadable
                    return@editAndForget
                }
                is Decrypted.Temporary -> {
                    result = SwitchResult.TemporarilyUnreadable
                    return@editAndForget
                }
                is Decrypted.Token -> Unit
            }
            writeOthers(preferences, listOfNotNull(activeAsStored(preferences)) + (others - target))
            activate(preferences, target)
            result = SwitchResult.Switched
            changed = true
        }
        return result
    }

    /**
     * 覚えた ML-Studio [url] を消す (トークンも端末から消える).
     *
     * 今使う 1 件を消したときは, ほかの件の先頭から順に, 復号できる件を今使う 1 件にする ([switchTo] と同じ確認).
     * 読み直しても戻らない失敗の件は一覧から消して次へ進み, 一時の失敗の件は読めるかもしれないのでそのまま使う.
     * 全て読めなければ今使う件は無くなる. 今使う件が替わるので `since` を消し, [onForget] で写真の履歴も消す.
     * 覚えていない宛先なら何もしない.
     */
    suspend fun remove(url: String): RemoveResult {
        var result: RemoveResult = RemoveResult.Removed
        var changed = false
        editAndForget(forget = { changed }) { preferences ->
            val others = readOthers(preferences)
            if (preferences[URL] != url) {
                writeOthers(preferences, others.filterNot { it.url == url })
                return@editAndForget
            }
            changed = true
            val removed = SavedStudio(url, preferences[NAME], active = true)
            clearActive(preferences)
            // 読み直しても戻らない件は捨て, 最初の読める件 (一時の失敗を含む) を探す
            val usable = others.filter { decrypt(it.token) !is Decrypted.Permanent }
            val next = usable.firstOrNull()
            if (next == null) {
                writeOthers(preferences, emptyList())
                result = RemoveResult.NoneLeft(removed)
            } else {
                writeOthers(preferences, usable - next)
                activate(preferences, next)
                result = RemoveResult.SwitchedToOther(removed, SavedStudio(next.url, next.name, active = true))
            }
        }
        return result
    }

    /** 今使う 1 件を消す. ほかの件は残す (後から [remove] か [switchTo] で扱う). 写真の履歴なども消す ([onForget]). */
    suspend fun clear() {
        editAndForget(forget = { true }) { preferences -> clearActive(preferences) }
    }

    /**
     * 今使うつなぐ先の印. 宛先と, 保存した暗号文 (復号しない) の SHA-256. 覚えていなければ null.
     *
     * つなぐ先が替わったか (別の ML-Studio か, 同じ宛先で QR コードを読み直したか) を, 復号せずに軽く比べるための値.
     * [connection] と違い, 復号に失敗しても何も消さず, [onForget] も呼ばない. だから他の書き込みの順番待ちの中
     * (写真の履歴を書く直前) からも呼べる. 印そのものからトークンは取り出せない.
     */
    suspend fun identity(): String? {
        val preferences = dataStore.data.first()
        val url = preferences[URL] ?: return null
        val token = preferences[ENCRYPTED_TOKEN] ?: preferences[TOKEN] ?: return null
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest("$url\n$token".toByteArray())
        return digest.joinToString("") { "%02x".format(it) }
    }

    /**
     * 今使うつなぐ先の宛先. 覚えていなければ null.
     *
     * トークンを復号しない (宛先は暗号にしていない). [connection] と違い, 復号に失敗しても何も消さず, [onForget] も呼ばない.
     * 通知の要求が今のつなぐ先の物かを見るために使う (確認のために保存したつなぐ先を消さないため).
     */
    suspend fun activeUrl(): String? = dataStore.data.first()[URL]

    /** 学習の終わりを読んだ所までの時刻 (ML-Studio が返した `now`). まだ無ければ null. */
    suspend fun eventsSince(): String? = dataStore.data.first()[EVENTS_SINCE]

    /**
     * `since` を [since] に替える (null なら消して初めからにする). [connection] が今覚えているつなぐ先と同じときだけ書く.
     *
     * 知らせの確認は時間がかかるので, その間に別の ML-Studio につなぎ替えることがある.
     * そのとき古いつなぐ先の時刻で新しいつなぐ先の `since` を上書きしないよう, 確認と書き込みを 1 つの `edit` の中で行う.
     * 覚えたトークンは暗号なので, 比べるために復号する (復号できなければ同じとは言えないので書かない).
     *
     * @return 書いたら true. 接続先が切り替わっていて書かなかったら false
     */
    suspend fun saveEventsSince(connection: Connection, since: String?): Boolean {
        var written = false
        dataStore.edit { preferences ->
            if (preferences[URL] == connection.url && storedToken(preferences) == connection.token) {
                if (since == null) preferences.remove(EVENTS_SINCE) else preferences[EVENTS_SINCE] = since
                written = true
            }
        }
        return written
    }

    /**
     * 学習の警告をもう通知したジョブ. ジョブの ID から警告の値 (`loss_stalled` など) への対応.
     * まだ無い, または読めなければ空.
     */
    suspend fun warningsNotified(): Map<String, String> =
        dataStore.data.first()[WARNINGS_NOTIFIED]?.let {
            try {
                json.decodeFromString<Map<String, String>>(it)
            } catch (_: SerializationException) {
                emptyMap()
            }
        } ?: emptyMap()

    /**
     * 通知した警告を [notified] に置き換えて保存する. 空なら削除する. [saveEventsSince] と同じに, [connection] が今の接続先と同じときだけ書く.
     *
     * @return 書いたら true. 接続先が切り替わっていて書かなかったら false
     */
    suspend fun saveWarningsNotified(connection: Connection, notified: Map<String, String>): Boolean {
        var written = false
        dataStore.edit { preferences ->
            if (preferences[URL] == connection.url && storedToken(preferences) == connection.token) {
                if (notified.isEmpty()) {
                    preferences.remove(WARNINGS_NOTIFIED)
                    preferences.remove(RESULTS_SEEN)
                } else {
                    preferences[WARNINGS_NOTIFIED] = json.encodeToString(notified)
                }
                written = true
            }
        }
        return written
    }

    /**
     * 結果の通知で, もう見た結果. 要素は `問題の ID/結果の ID`.
     * まだ基準を決めていない (最初の確認がまだ), または読めなければ null.
     * 空の一覧と null は違う. 空は「基準を決めたが, 結果が 1 件も無い」ことを表す.
     */
    suspend fun resultsSeen(): List<String>? =
        dataStore.data.first()[RESULTS_SEEN]?.let {
            try {
                json.decodeFromString<List<String>>(it)
            } catch (_: SerializationException) {
                null
            }
        }

    /**
     * もう見た結果を [seen] に置き換えて保存する. null なら削除し, 次の確認を最初の回 (基準を決めるだけ) にする.
     * [saveEventsSince] と同じに, [connection] が今の接続先と同じときだけ書く.
     *
     * @return 書いたら true. 接続先が切り替わっていて書かなかったら false
     */
    suspend fun saveResultsSeen(connection: Connection, seen: List<String>?): Boolean {
        var written = false
        dataStore.edit { preferences ->
            if (preferences[URL] == connection.url && storedToken(preferences) == connection.token) {
                if (seen == null) preferences.remove(RESULTS_SEEN) else preferences[RESULTS_SEEN] = json.encodeToString(seen)
                written = true
            }
        }
        return written
    }

    /** 覚えているトークンを平文で返す (暗号なら復号する). 無いか読めなければ null. */
    private fun storedToken(preferences: Preferences): String? =
        preferences[ENCRYPTED_TOKEN]?.let { (decrypt(it) as? Decrypted.Token)?.value } ?: preferences[TOKEN]

    /** 今使う 1 件の欄を空にする (ほかの件の欄は触らない). */
    private fun clearActive(preferences: MutablePreferences) {
        preferences.remove(URL)
        preferences.remove(TOKEN)
        preferences.remove(ENCRYPTED_TOKEN)
        preferences.remove(NAME)
        preferences.remove(EVENTS_SINCE)
        preferences.remove(WARNINGS_NOTIFIED)
        preferences.remove(RESULTS_SEEN)
        preferences.remove(DISCARDED)
        preferences.remove(MIGRATION_FAILURES)
    }

    /** [studio] を今使う 1 件の欄に置く. `since` は消す (別の ML-Studio の時刻を引き継がないため). */
    private fun activate(preferences: MutablePreferences, studio: StoredStudio) {
        preferences[URL] = studio.url
        preferences[ENCRYPTED_TOKEN] = studio.token
        if (studio.name == null) preferences.remove(NAME) else preferences[NAME] = studio.name
        preferences.remove(TOKEN)
        preferences.remove(EVENTS_SINCE)
        preferences.remove(WARNINGS_NOTIFIED)
        preferences.remove(RESULTS_SEEN)
        preferences.remove(DISCARDED)
        preferences.remove(MIGRATION_FAILURES)
    }

    /**
     * 今使う 1 件を, ほかの件の形にして返す. 暗号にしたトークンが無ければ (平文の移行がまだ, など) null.
     * そのときは平文のトークンを覚えた欄へ回さない (暗号にしないまま置く道を作らないため).
     */
    private fun activeAsStored(preferences: Preferences): StoredStudio? {
        val url = preferences[URL] ?: return null
        val token = preferences[ENCRYPTED_TOKEN] ?: return null
        return StoredStudio(url, preferences[NAME], token)
    }

    /** ほかの件を読む. 欄が無いか読めなければ空. */
    private fun readOthers(preferences: Preferences): List<StoredStudio> {
        val text = preferences[OTHERS] ?: return emptyList()
        return try {
            json.decodeFromString<List<StoredStudio>>(text)
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** ほかの件を書く. 空なら欄ごと消す. 暗号にした形でないトークンの件は書かない. */
    private fun writeOthers(preferences: MutablePreferences, requested: List<StoredStudio>) {
        // 暗号にした形でない文字は書かない (平文のトークンが入る道を, 呼ぶ側の誤りでも塞ぐため)
        val others = requested.filter { SealedToken.decode(it.token) != null }
        if (others.isEmpty()) preferences.remove(OTHERS) else preferences[OTHERS] = json.encodeToString(others)
    }

    /** 復号の結果. 失敗は, 読み直しても戻らない物 ([Permanent]) と一時の物 ([Temporary]) に分ける. */
    private sealed interface Decrypted {
        data class Token(val value: String) : Decrypted
        data object Permanent : Decrypted
        data object Temporary : Decrypted
    }

    /** 保存した形 [encoded] のトークンを復号する. 形が崩れていれば恒久の失敗とする. */
    private fun decrypt(encoded: String): Decrypted {
        val sealed = SealedToken.decode(encoded) ?: return Decrypted.Permanent
        return try {
            Decrypted.Token(cipher.decrypt(sealed))
        } catch (e: TokenCipherException) {
            if (e.permanent) Decrypted.Permanent else Decrypted.Temporary
        }
    }

    /**
     * 暗号にする前の形で覚えた [legacyToken] を, 暗号にして書き直す.
     *
     * 暗号にできなくても読む側は止めない (今回は平文のまま使い, 次に読んだときにまたやり直す). ただし平文のまま
     * 使い続けないよう, 続けて [MAX_MIGRATION_FAILURES] 回の別々の起動で暗号にできなければ覚えた物を消し,
     * QR コードの読み直しを案内する (失敗の回数は 1 回の起動で 1 つしか増やさない. [recordMigrationFailure]).
     * 書く前に, 覚えているトークンが読んだときのままか確かめる (その間に [save] で替わっていたら書き直さない).
     *
     * @return 今回の読みで [legacyToken] を使ってよければ true. 回数の上限で消したら false
     */
    private suspend fun migrate(legacyToken: String): Boolean {
        val encrypted = try {
            cipher.encrypt(legacyToken).encode()
        } catch (_: TokenCipherException) {
            return recordMigrationFailure(legacyToken)
        }
        dataStore.edit { preferences ->
            if (preferences[TOKEN] == legacyToken && preferences[ENCRYPTED_TOKEN] == null) {
                preferences[ENCRYPTED_TOKEN] = encrypted
                preferences.remove(TOKEN)
                preferences.remove(MIGRATION_FAILURES)
            }
        }
        return true
    }

    /**
     * 暗号にできなかった回数を 1 つ増やし, 上限に届いたら消す. 使ってよければ true.
     *
     * 回数を書くと [connection] がまた流れて [migrate] がまた呼ばれ, 読む側も複数あるので,
     * 起動直後の一時の失敗が数ミリ秒で上限に届いてしまう. そこでこのインスタンスで数えたのは 1 回だけにし,
     * 同じ起動の中の再試行では増やさない (数えたあとは, 消さずに平文のまま使う).
     */
    private suspend fun recordMigrationFailure(legacyToken: String): Boolean {
        if (!migrationFailureCounted.compareAndSet(false, true)) return true
        var usable = true
        editAndForget(forget = { !usable }) { preferences ->
            if (preferences[TOKEN] != legacyToken) return@editAndForget
            val failures = (preferences[MIGRATION_FAILURES] ?: 0) + 1
            if (failures >= MAX_MIGRATION_FAILURES) {
                preferences.remove(URL)
                preferences.remove(TOKEN)
                preferences.remove(NAME)
                preferences.remove(EVENTS_SINCE)
                preferences.remove(WARNINGS_NOTIFIED)
                preferences.remove(RESULTS_SEEN)
                preferences.remove(MIGRATION_FAILURES)
                preferences[DISCARDED] = true
                usable = false
            } else {
                preferences[MIGRATION_FAILURES] = failures
            }
        }
        return usable
    }

    /**
     * 復号できなかった [encrypted] のトークンと宛先と `since` を消し, 消したと印を残す.
     *
     * 鍵が無くなった (端末の設定を戻した, など) か暗号文が壊れているので, 読み直しても戻らない.
     * 読んでいる間に [save] で新しく覚え直されたかもしれないので, 覚えている物が読んだ物のときだけ消す.
     */
    private suspend fun discardUnreadable(encrypted: String) {
        var discarded = false
        editAndForget(forget = { discarded }) { preferences ->
            if (preferences[ENCRYPTED_TOKEN] == encrypted) {
                discarded = true
                preferences.remove(URL)
                preferences.remove(ENCRYPTED_TOKEN)
                preferences.remove(NAME)
                preferences.remove(EVENTS_SINCE)
                preferences.remove(WARNINGS_NOTIFIED)
                preferences.remove(RESULTS_SEEN)
                preferences[DISCARDED] = true
            }
        }
    }

    /**
     * つなぐ先を変える書き込み [transform] と, 続く [onForget] を 1 まとまりとして最後まで行う.
     *
     * 書き込みの後に呼び元 (ViewModel の `viewModelScope` など) が取り消されても [onForget] が抜けないよう,
     * `NonCancellable` (取り消されない) で包む. 抜けると, つなぐ先は替わったのに前の ML-Studio の
     * 写真の履歴と一覧の控えが残る. [forget] は書き込みの後に評価し, 真のときだけ [onForget] を呼ぶ.
     * [onForget] の中の失敗 (ファイルを消せないなど) は, 呼ぶ側で捕まえて続ける決まり ([io.github.victor_von_pooh.mlmobile.AppContainer]).
     */
    private suspend fun editAndForget(forget: () -> Boolean, transform: (MutablePreferences) -> Unit) {
        withContext(NonCancellable) {
            dataStore.edit { transform(it) }
            if (forget()) onForget()
        }
    }

    /** この起動で, 平文の移行の失敗をもう数えたか. */
    private val migrationFailureCounted = AtomicBoolean(false)

    companion object {
        /** 覚えられる ML-Studio の件数の上限 (今使う 1 件を含む). 家と研究室など, 使い分ける数に足りて, 一覧が長くならない数. */
        const val MAX_STUDIOS = 5

        /** 平文のトークンを暗号にできなくても使い続ける起動の回数の上限 (これに届いた起動で消す). */
        private const val MAX_MIGRATION_FAILURES = 3

        private val URL = stringPreferencesKey("url")

        /** 暗号にする前の形のトークン. 以前の版が書いた物を読むためだけに残す. 今の版は書かない. */
        private val TOKEN = stringPreferencesKey("token")

        /** 暗号にしたトークン (`<IV>:<暗号文>`. [SealedToken.encode]). */
        private val ENCRYPTED_TOKEN = stringPreferencesKey("token_encrypted")
        private val EVENTS_SINCE = stringPreferencesKey("events_since")

        /** 警告を通知したジョブ (ジョブの ID から警告の値への JSON). 接続先ごとの値で, `since` と同じ所で削除する. */
        private val WARNINGS_NOTIFIED = stringPreferencesKey("warnings_notified")
        private val RESULTS_SEEN = stringPreferencesKey("results_seen")

        /** 今使う ML-Studio の名前 (`GET /info`). 一覧に出すだけで, 無くても動く. */
        private val NAME = stringPreferencesKey("studio_name")

        /** 今使う件以外の件の並び ([StoredStudio] の JSON). トークンは暗号にした文字だけを置く. */
        private val OTHERS = stringPreferencesKey("other_studios")

        private val json = Json { ignoreUnknownKeys = true }

        /** 平文のトークンを暗号にできなかった起動の回数. */
        private val MIGRATION_FAILURES = intPreferencesKey("token_migration_failures")

        /** トークンを読めなくて消した印. */
        private val DISCARDED = booleanPreferencesKey("token_discarded")
    }
}

/** 一覧に出す, 覚えた ML-Studio の 1 件. トークンは持たない. [name] は ML-Studio の名前 (まだ読めていなければ null). */
data class SavedStudio(val url: String, val name: String?, val active: Boolean)

/** ほかの件として DataStore に置く形. [token] は [SealedToken.encode] の文字 (暗号にした物だけ). */
@Serializable
private data class StoredStudio(val url: String, val name: String? = null, val token: String)

/** 覚えられる件数を超えて足そうとした. */
class TooManyStudiosException : Exception("覚えられる ML-Studio は ${ConnectionStore.MAX_STUDIOS} 件までです")

/** [ConnectionStore.switchTo] の結果. */
enum class SwitchResult {
    /** 切り替えた (すでに今使っている宛先だったときも). */
    Switched,

    /** その宛先は覚えていない. */
    NotFound,

    /** トークンを読み直しても戻らない形で読めず, その件を消した. QR コードを読み直して足し直してもらう. */
    Unreadable,

    /** トークンを一時の不具合で今は読めない. 何も変えていない. */
    TemporarilyUnreadable,
}

/** [ConnectionStore.remove] の結果. */
sealed interface RemoveResult {
    /** 今使っていない件を消した (覚えていない宛先のときも). */
    data object Removed : RemoveResult

    /** 今使う件 [removed] を消し, ほかの件 [next] を今使う件にした. */
    data class SwitchedToOther(val removed: SavedStudio, val next: SavedStudio) : RemoveResult

    /** 今使う件 [removed] を消し, 使える件がほかに無い. */
    data class NoneLeft(val removed: SavedStudio) : RemoveResult
}
