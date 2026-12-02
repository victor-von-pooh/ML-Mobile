package io.github.victor_von_pooh.mlmobile.data

import java.io.File
import java.io.IOException
import java.io.FileOutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

/**
 * 最後に読めた一覧のキャッシュ 1 つ.
 *
 * @property value 読めた一覧
 * @property savedAt 読めた時刻 (時差付きの ISO 8601 の文字. 端末の時計で付ける)
 */
data class Snapshot<out T>(val value: T, val savedAt: String)

/**
 * 読み込みの 1 回が使うキャッシュのスロット. 接続先を決めて作る ([SnapshotStore.slot]).
 *
 * 読み込みの前に作って, 読めたら [save], 読めなかったら [restore] を呼ぶ. 読んでいる間に別の ML-Studio に
 * 接続を切り替えても, 古い接続先の応答を新しい接続先のキャッシュに書かないため.
 */
interface SnapshotSlot<T> {
    /** 読めた [value] をキャッシュに書く. 大きすぎるときは書かず, 前のキャッシュも消す. 書けなくても例外にしない. */
    suspend fun save(value: T)

    /** キャッシュを読む. 無いか, 読めない (壊れている) なら null. */
    suspend fun restore(): Snapshot<T>?
}

/**
 * 最後に読めた一覧 (問題, 学習のジョブ, 結果) のキャッシュの保存. ML-Studio に接続できないときに表示する.
 *
 * 置き場はアプリの内部の保存場所 ([root]. 他のアプリからは読めない) で, バックアップの規則 (backup_rules,
 * data_extraction_rules) が `file` の領域を全て外しているので, クラウドにも新しい端末にも写らない.
 * 接続先ごとに分け (`<塩つきの宛先の SHA-256>/<名前>.json`), 宛先そのものとトークンは書かない
 * (名前を宛先から作るのは, 接続先ごとに分けるため. 端末ごとの乱数の塩を混ぜるが, 宛先を隠すためのものではない).
 * 接続先を消すか替えるときは [clearAll] で全て消す (別の ML-Studio の中身を表示しないため).
 *
 * 書き込みは 1 つの [Mutex] で順に行い, 一時のファイルの名前に乱数を入れる (同時に書いても壊れないため).
 * [clearAll] は世代の番号を 1 つ上げ, スロットは作ったときの世代と同じ間だけ書く
 * (消した後に, 古い読み込みの [SnapshotSlot.save] が戻って置き場を作り直さないため).
 *
 * 1 つのキャッシュの大きさは [MAX_BYTES] まで. ML-Studio の応答の本文の上限 ([StudioApi.MAX_BODY_BYTES]) に
 * 枠 (時刻と外側の JSON) の分を追加した大きさにして, 読めた応答なら必ず入るようにする.
 *
 * @param root キャッシュを置く場所
 * @param now 今の時刻. 単体テストでは決めた時刻を渡す
 */
class SnapshotStore(
    private val root: File,
    private val now: () -> OffsetDateTime = { OffsetDateTime.now() },
) {
    private val json = Json { ignoreUnknownKeys = true }

    /** 書く, 消す, 塩を作るのを 1 つずつ順に行うロック. */
    private val lock = Mutex()

    /** [clearAll] を呼んだ回数. スロットは作ったときの値と同じ間だけ書く. 書き換えは [lock] の中で行う. */
    @Volatile
    private var generation = 0L

    /** この端末の塩. 初めて使うときに読むか作る. [lock] の中で読み書きする. */
    private var salt: String? = null

    /**
     * [url] の接続先の, 名前 [name] のキャッシュのスロット. 作った後に [clearAll] が呼ばれると,
     * 書かなくなり, 読んでも何も返さない.
     */
    fun <T> slot(url: String, name: String, serializer: KSerializer<List<T>>): SnapshotSlot<List<T>> =
        object : SnapshotSlot<List<T>> {
            private val born = generation

            override suspend fun save(value: List<T>) = write(url, name, born, value, serializer)

            override suspend fun restore(): Snapshot<List<T>>? = read(url, name, born, serializer)
        }

    /** 全てのキャッシュを消す. 接続先を消したとき, 替えたとき, 読めなくて捨てたときに呼ぶ. 塩は残す. */
    suspend fun clearAll() {
        lock.withLock {
            generation += 1
            withContext(Dispatchers.IO) {
                root.listFiles()?.filter { it.name != SALT_FILE }?.forEach { it.deleteRecursively() }
            }
        }
    }

    /** キャッシュの置き場の名前. 塩を混ぜた宛先の SHA-256. [lock] の中で呼ぶ. */
    private fun keyFor(url: String): String {
        val saltText = salt ?: loadSalt().also { salt = it }
        return keyOf(saltText + url)
    }

    private fun loadSalt(): String {
        val file = File(root, SALT_FILE)
        try {
            if (file.isFile) file.readText().trim().takeIf { it.length == SALT_HEX_LENGTH }?.let { return it }
            val bytes = ByteArray(SALT_HEX_LENGTH / 2).also { SecureRandom().nextBytes(it) }
            val text = bytes.joinToString("") { "%02x".format(it) }
            root.mkdirs()
            file.writeText(text)
            return text
        } catch (_: IOException) {
            // 塩を書けなくても動かす (今回の起動の間だけ使う乱数にする. 起動をまたぐとキャッシュは読めなくなるだけ)
            return UUID.randomUUID().toString().replace("-", "")
        }
    }

    private suspend fun <V> write(url: String, name: String, born: Long, value: V, serializer: KSerializer<V>) {
        lock.withLock {
            if (born != generation) return
            withContext(Dispatchers.IO) {
            val file = File(File(root, keyFor(url)), "$name.json")
            try {
                val text = json.encodeToString(Stored.serializer(), Stored(now().toString(), json.encodeToJsonElement(serializer, value)))
                if (text.toByteArray().size > MAX_BYTES) {
                    // 入らない一覧はキャッシュに書かず, 古いキャッシュも消す (今の一覧と食い違うものを残さないため)
                    file.delete()
                    return@withContext
                }
                file.parentFile?.mkdirs()
                // 途中で止まっても半分のキャッシュが残らないよう, 別の名前に書いて, ディスクに書き切ってから置き換える
                val temp = File(file.parentFile, file.name + "." + UUID.randomUUID() + ".tmp")
                FileOutputStream(temp).use { out ->
                    out.write(text.toByteArray())
                    out.fd.sync()
                }
                if (!temp.renameTo(file)) {
                    temp.delete()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: IOException) {
                // キャッシュに書けなくても, 読めた一覧を表示する流れは止めない
            } catch (_: SerializationException) {
            } catch (_: IllegalArgumentException) {
            }
            }
        }
    }

    private suspend fun <V> read(url: String, name: String, born: Long, serializer: KSerializer<V>): Snapshot<V>? =
        lock.withLock {
          if (born != generation) return@withLock null
          withContext(Dispatchers.IO) {
            val file = File(File(root, keyFor(url)), "$name.json")
            try {
                if (!file.isFile || file.length() > MAX_BYTES) return@withContext null
                val stored = json.decodeFromString(Stored.serializer(), file.readText())
                // 読めない時刻のキャッシュは, いつのものか示せないので表示しない
                OffsetDateTime.parse(stored.savedAt)
                Snapshot(json.decodeFromJsonElement(serializer, stored.value), stored.savedAt)
            } catch (e: CancellationException) {
                throw e
            } catch (_: IOException) {
                null
            } catch (_: DateTimeParseException) {
                null
            } catch (_: SerializationException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            }
          }
        }

    /** ファイルの中身. 一覧は JSON の木のまま持ち, キャッシュを読むときに型にする. */
    @Serializable
    private data class Stored(val savedAt: String, val value: JsonElement)

    companion object {
        /** 1 つのキャッシュの大きさの上限. 応答の本文の上限 (64 KiB) に, 時刻と外側の JSON の枠の分 (4 KiB) を追加した値. */
        const val MAX_BYTES = StudioApi.MAX_BODY_BYTES.toInt() + 4 * 1024

        private const val SALT_FILE = "salt"
        private const val SALT_HEX_LENGTH = 32

        /** 文字 [text] の SHA-256 を 16 進で返す. キャッシュの置き場の名前にする. */
        fun keyOf(text: String): String =
            MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

        /** 問題の一覧のキャッシュの名前. */
        const val PROBLEMS = "problems"

        /** 全ての問題の実行中の学習のキャッシュの名前. */
        const val RUNNING_JOBS = "running-jobs"

        /** 問題 [problem] のジョブの一覧のキャッシュの名前. 識別子の形が合わなければ null (ファイルの名前に使わない). */
        fun training(problem: String): String? = if (isIdentifier(problem)) "training-$problem" else null

        /** 問題 [problem] の結果の一覧のキャッシュの名前. 識別子の形が合わなければ null. */
        fun results(problem: String): String? = if (isIdentifier(problem)) "results-$problem" else null
    }
}

/**
 * [check] が真の間だけ書き読みするスロットにする. 読み込みの間に接続先が替わったとき,
 * 新しい ML-Studio の応答を古い置き場に書かず, 古い置き場を新しい接続の画面に表示しないために使う.
 */
fun <T> SnapshotSlot<T>.onlyWhile(check: suspend () -> Boolean): SnapshotSlot<T> {
    val inner = this
    return object : SnapshotSlot<T> {
        override suspend fun save(value: T) {
            if (check()) inner.save(value)
        }

        override suspend fun restore(): Snapshot<T>? = if (check()) inner.restore() else null
    }
}
