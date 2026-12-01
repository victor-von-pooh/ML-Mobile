package io.github.victor_von_pooh.mlmobile.data

import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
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
 * 置き場はアプリの内部の保存場所 ([root]. 他のアプリからは読めない) で, 控えの規則 (backup_rules,
 * data_extraction_rules) が `file` の領域を全て外しているので, クラウドにも新しい端末にも写らない.
 * つなぐ先ごとに分け (`<宛先の SHA-256>/<名前>.json`), 宛先そのものとトークンは書かない.
 * つなぐ先を消すか替えるときは [clearAll] で全て消す (別の ML-Studio の中身を出さないため).
 *
 * 1 つの控えの大きさは [MAX_BYTES] まで. ML-Studio の答えの本文の上限 ([StudioApi.MAX_BODY_BYTES]) と
 * 同じにして, 読めた答えなら入る大きさにする.
 *
 * @param root 控えを置く場所
 * @param now 今の時刻. 単体テストでは決めた時刻を渡す
 */
class SnapshotStore(
    private val root: File,
    private val now: () -> OffsetDateTime = { OffsetDateTime.now() },
) {
    private val json = Json { ignoreUnknownKeys = true }

    /** [url] のつなぐ先の, 名前 [name] の控えの出し入れ口. */
    fun <T> slot(url: String, name: String, serializer: KSerializer<List<T>>): SnapshotSlot<List<T>> =
        object : SnapshotSlot<List<T>> {
            private val file = File(File(root, keyOf(url)), "$name.json")

            override suspend fun save(value: List<T>) = write(file, value, serializer)

            override suspend fun restore(): Snapshot<List<T>>? = read(file, serializer)
        }

    /** 全ての控えを消す. つなぐ先を消したとき, 替えたとき, 読めなくて捨てたときに呼ぶ. */
    suspend fun clearAll() {
        withContext(Dispatchers.IO) { root.deleteRecursively() }
    }

    private suspend fun <V> write(file: File, value: V, serializer: KSerializer<V>) {
        withContext(Dispatchers.IO) {
            try {
                val text = json.encodeToString(Stored.serializer(), Stored(now().toString(), json.encodeToJsonElement(serializer, value)))
                if (text.toByteArray().size > MAX_BYTES) {
                    // 入らない一覧を控えず, 古い控えも消す (今の一覧と食い違う物を残さないため)
                    file.delete()
                    return@withContext
                }
                file.parentFile?.mkdirs()
                // 途中で止まっても半分の控えが残らないよう, 別の名前に書いてから置き換える
                val temp = File(file.parentFile, file.name + ".tmp")
                temp.writeText(text)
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

    private suspend fun <V> read(file: File, serializer: KSerializer<V>): Snapshot<V>? =
        withContext(Dispatchers.IO) {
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

    /** ファイルの中身. 一覧は JSON の木のまま持ち, 控えを読むときに型にする. */
    @Serializable
    private data class Stored(val savedAt: String, val value: JsonElement)

    companion object {
        /** 1 つの控えの大きさの上限 (64 KiB). 答えの本文の上限と同じ. */
        const val MAX_BYTES = StudioApi.MAX_BODY_BYTES.toInt()

        /** つなぐ先の宛先から控えの置き場の名前を作る. 宛先そのものはファイルの名前に残さない. */
        fun keyOf(url: String): String =
            MessageDigest.getInstance("SHA-256").digest(url.toByteArray()).joinToString("") { "%02x".format(it) }

        /** 問題の一覧の控えの名前. */
        const val PROBLEMS = "problems"

        /** 問題 [problem] のジョブの一覧の控えの名前. 識別子の形が合わなければ null (ファイルの名前に使わない). */
        fun training(problem: String): String? = if (isIdentifier(problem)) "training-$problem" else null

        /** 問題 [problem] の結果の一覧の控えの名前. 識別子の形が合わなければ null. */
        fun results(problem: String): String? = if (isIdentifier(problem)) "results-$problem" else null
    }
}
