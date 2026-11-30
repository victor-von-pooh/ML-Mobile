package io.github.victor_von_pooh.mlmobile.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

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
 * @param cipher トークンの暗号と復号. 本物は [KeystoreTokenCipher], 単体テストでは偽物を渡す
 */
class ConnectionStore(
    private val dataStore: DataStore<Preferences>,
    private val cipher: TokenCipher,
) {
    /**
     * 覚えたつなぐ先. 覚えていなければ null.
     *
     * 読むたびにトークンを復号する. 読み直しても戻らない失敗 (鍵が無い, 暗号文が壊れているなど) なら
     * ([discardUnreadable]) 覚えた物を消して null にする. 一時の失敗なら消さずに null を返し, 次に読むときにやり直す.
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
     * 覚えたトークンを読めなくて消したままか.
     *
     * 真なら, 接続の画面で QR コードを読み直す案内を出す. 次に [save] か [clear] を呼ぶまで真のまま
     * (知らせの確認が裏で先に消したときも, アプリを開いたときに案内を出せるように, 値を書いて残す).
     */
    suspend fun wasDiscarded(): Boolean = dataStore.data.first()[DISCARDED] == true

    /**
     * つなぐ先を覚える. 前に覚えた物は置き換える.
     *
     * 宛先が前と違えば, 別の ML-Studio につないだことになるので `since` を消す (知らせを初めからにする).
     * 同じ宛先で QR コードを読み直しただけ (トークンだけが替わる) なら `since` を残し,
     * つながらなかった間に終わった学習も知らせる.
     *
     * @throws TokenCipherException トークンを暗号にできなかったとき (何も書かない)
     */
    suspend fun save(connection: Connection) {
        // 暗号にするのは edit の外で先に行う (失敗したら何も書かずに投げ, edit の中を短く保つ)
        val encrypted = cipher.encrypt(connection.token).encode()
        // edit の中の書き換えはまとめて 1 度にファイルへ書かれる (途中で止まっても半分だけ書かれない)
        dataStore.edit { preferences ->
            if (preferences[URL] != connection.url) preferences.remove(EVENTS_SINCE)
            preferences[URL] = connection.url
            preferences[ENCRYPTED_TOKEN] = encrypted
            preferences.remove(TOKEN)
            preferences.remove(DISCARDED)
            preferences.remove(MIGRATION_FAILURES)
        }
    }

    /** 覚えたつなぐ先を消す. */
    suspend fun clear() {
        dataStore.edit { preferences ->
            preferences.remove(URL)
            preferences.remove(TOKEN)
            preferences.remove(ENCRYPTED_TOKEN)
            preferences.remove(EVENTS_SINCE)
            preferences.remove(DISCARDED)
            preferences.remove(MIGRATION_FAILURES)
        }
    }

    /** 学習の終わりを読んだ所までの時刻 (ML-Studio が返した `now`). まだ無ければ null. */
    suspend fun eventsSince(): String? = dataStore.data.first()[EVENTS_SINCE]

    /**
     * `since` を [since] に替える (null なら消して初めからにする). [connection] が今覚えているつなぐ先と同じときだけ書く.
     *
     * 知らせの確認は時間がかかるので, その間に別の ML-Studio につなぎ替えることがある.
     * そのとき古いつなぐ先の時刻で新しいつなぐ先の `since` を上書きしないよう, 確認と書き込みを 1 つの `edit` の中で行う.
     * 覚えたトークンは暗号なので, 比べるために復号する (復号できなければ同じとは言えないので書かない).
     *
     * @return 書いたら true. つなぐ先が替わっていて書かなかったら false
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

    /** 覚えているトークンを平文で返す (暗号なら復号する). 無いか読めなければ null. */
    private fun storedToken(preferences: Preferences): String? =
        preferences[ENCRYPTED_TOKEN]?.let { (decrypt(it) as? Decrypted.Token)?.value } ?: preferences[TOKEN]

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
     * 使い続けないよう, 続けて [MAX_MIGRATION_FAILURES] 回できなければ覚えた物を消し, QR コードの読み直しを案内する.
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

    /** 暗号にできなかった回数を 1 つ増やし, 上限に届いたら消す. 使ってよければ true. */
    private suspend fun recordMigrationFailure(legacyToken: String): Boolean {
        var usable = true
        dataStore.edit { preferences ->
            if (preferences[TOKEN] != legacyToken) return@edit
            val failures = (preferences[MIGRATION_FAILURES] ?: 0) + 1
            if (failures >= MAX_MIGRATION_FAILURES) {
                preferences.remove(URL)
                preferences.remove(TOKEN)
                preferences.remove(EVENTS_SINCE)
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
        dataStore.edit { preferences ->
            if (preferences[ENCRYPTED_TOKEN] == encrypted) {
                preferences.remove(URL)
                preferences.remove(ENCRYPTED_TOKEN)
                preferences.remove(EVENTS_SINCE)
                preferences[DISCARDED] = true
            }
        }
    }

    private companion object {
        /** 平文のトークンを暗号にできなくても使い続ける回数の上限 (これに届いた読みで消す). */
        const val MAX_MIGRATION_FAILURES = 3

        val URL = stringPreferencesKey("url")

        /** 暗号にする前の形のトークン. 以前の版が書いた物を読むためだけに残す. 今の版は書かない. */
        val TOKEN = stringPreferencesKey("token")

        /** 暗号にしたトークン (`<IV>:<暗号文>`. [SealedToken.encode]). */
        val ENCRYPTED_TOKEN = stringPreferencesKey("token_encrypted")
        val EVENTS_SINCE = stringPreferencesKey("events_since")

        /** 平文のトークンを暗号にできなかった回数. */
        val MIGRATION_FAILURES = intPreferencesKey("token_migration_failures")

        /** トークンを読めなくて消した印. */
        val DISCARDED = booleanPreferencesKey("token_discarded")
    }
}
