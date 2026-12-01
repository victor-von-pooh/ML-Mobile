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
 * 最後に読めた一覧の控え 1 つ.
 *
 * @property value 読めた一覧
 * @property savedAt 読めた時刻 (時差付きの ISO 8601 の文字. 端末の時計で付ける)
 */
data class Snapshot<out T>(val value: T, val savedAt: String)

/**
 * 読み込みの 1 回が使う控えの出し入れ口. つなぐ先を決めて作る ([SnapshotStore.slot]).
 *
 * 読み込みの前に作って, 読めたら [save], 読めなかったら [restore] を呼ぶ. 読んでいる間に別の ML-Studio に
 * つなぎ替えても, 古いつなぐ先の答えを新しいつなぐ先の控えに書かないため.
 */
interface SnapshotSlot<T> {
    /** 読めた [value] を控える. 大きすぎるときは控えず, 前の控えも消す. 書けなくても例外にしない. */
    suspend fun save(value: T)

    /** 控えを読む. 無いか, 読めない (壊れている) なら null. */
    suspend fun restore(): Snapshot<T>?
}

/**
 * 最後に読めた一覧 (問題, 学習のジョブ, 結果) の控えの保存. ML-Studio につながらないときに出す.
 *
 * 置き場はアプリの内部の保存場所 ([root]. 他のアプリからは読めない) で, バックアップの規則 (backup_rules,
 * data_extraction_rules) が `file` の領域を全て外しているので, クラウドにも新しい端末にも写らない.
 * つなぐ先ごとに分け (`<塩つきの宛先の SHA-256>/<名前>.json`), 宛先そのものとトークンは書かない
 * (名前を宛先から作るのは, つなぐ先ごとに分けるため. 端末ごとの乱数の塩を混ぜるが, 宛先を隠すための物ではない).
 * つなぐ先を消すか替えるときは [clearAll] で全て消す (別の ML-Studio の中身を出さないため).
 *
 * 書き込みは 1 つの [Mutex] で順に行い, 一時のファイルの名前に乱数を入れる (同時に書いても壊れないため).
 * [clearAll] は世代の番号を 1 つ上げ, 出し入れ口は作ったときの世代と同じ間だけ書く
 * (消した後に, 古い読み込みの [SnapshotSlot.save] が戻って置き場を作り直さないため).
 *
 * 1 つの控えの大きさは [MAX_BYTES] まで. ML-Studio の答えの本文の上限 ([StudioApi.MAX_BODY_BYTES]) に
 * 枠 (時刻と入れ物) の分を足した大きさにして, 読めた答えなら必ず入るようにする.
 *
 * @param root 控えを置く場所
 * @param now 今の時刻. 単体テストでは決めた時刻を渡す
 */
class SnapshotStore(
    private val root: File,
    private val now: () -> OffsetDateTime = { OffsetDateTime.now() },
) {
    private val json = Json { ignoreUnknownKeys = true }

    /** 書く, 消す, 塩を作るのを 1 つずつ順に行う鍵. */
    private val lock = Mutex()

    /** [clearAll] を呼んだ回数. 出し入れ口は作ったときの値と同じ間だけ書く. 書き換えは [lock] の中で行う. */
    @Volatile
    private var generation = 0L

    /** この端末の塩. 初めて使うときに読むか作る. [lock] の中で読み書きする. */
    private var salt: String? = null

    /**
     * [url] のつなぐ先の, 名前 [name] の控えの出し入れ口. 作った後に [clearAll] が呼ばれると,
     * 書かなくなり, 読んでも何も返さない.
     */
    fun <T> slot(url: String, name: String, serializer: KSerializer<List<T>>): SnapshotSlot<List<T>> =
        object : SnapshotSlot<List<T>> {
            private val born = generation

            override suspend fun save(value: List<T>) = write(url, name, born, value, serializer)

            override suspend fun restore(): Snapshot<List<T>>? = read(url, name, born, serializer)
        }

    /** 全ての控えを消す. つなぐ先を消したとき, 替えたとき, 読めなくて捨てたときに呼ぶ. 塩は残す. */
    suspend fun clearAll() {
        lock.withLock {
            generation += 1
            withContext(Dispatchers.IO) {
                root.listFiles()?.filter { it.name != SALT_FILE }?.forEach { it.deleteRecursively() }
            }
        }
    }

    /** 控えの置き場の名前. 塩を混ぜた宛先の SHA-256. [lock] の中で呼ぶ. */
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
            // 塩を書けなくても動かす (今回の起動の間だけ使う乱数にする. 起動をまたぐと控えは読めなくなるだけ)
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
                    // 入らない一覧を控えず, 古い控えも消す (今の一覧と食い違う物を残さないため)
                    file.delete()
                    return@withContext
                }
                file.parentFile?.mkdirs()
                // 途中で止まっても半分の控えが残らないよう, 別の名前に書いて, ディスクに書き切ってから置き換える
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
                // 控えられなくても, 読めた一覧を出す流れは止めない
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
                // 読めない時刻の控えは, いつの物か示せないので出さない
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

    /** ファイルの中身. 一覧は JSON の木のまま持ち, 控えを読むときに型にする. */
    @Serializable
    private data class Stored(val savedAt: String, val value: JsonElement)

    companion object {
        /** 1 つの控えの大きさの上限. 答えの本文の上限 (64 KiB) に, 時刻と入れ物の枠の分 (4 KiB) を足した値. */
        const val MAX_BYTES = StudioApi.MAX_BODY_BYTES.toInt() + 4 * 1024

        private const val SALT_FILE = "salt"
        private const val SALT_HEX_LENGTH = 32

        /** 文字 [text] の SHA-256 を 16 進で返す. 控えの置き場の名前にする. */
        fun keyOf(text: String): String =
            MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

        /** 問題の一覧の控えの名前. */
        const val PROBLEMS = "problems"

        /** 全ての問題の実行中の学習の控えの名前. */
        const val RUNNING_JOBS = "running-jobs"

        /** 問題 [problem] のジョブの一覧の控えの名前. 識別子の形が合わなければ null (ファイルの名前に使わない). */
        fun training(problem: String): String? = if (isIdentifier(problem)) "training-$problem" else null

        /** 問題 [problem] の結果の一覧の控えの名前. 識別子の形が合わなければ null. */
        fun results(problem: String): String? = if (isIdentifier(problem)) "results-$problem" else null
    }
}

/**
 * [check] が真の間だけ書き読みする出し入れ口にする. 読み込みの間につなぐ先が替わったとき,
 * 新しい ML-Studio の答えを古い置き場に書かず, 古い置き場を新しい接続の画面に出さないために使う.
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
