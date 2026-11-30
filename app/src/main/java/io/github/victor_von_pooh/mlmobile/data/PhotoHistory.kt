package io.github.victor_von_pooh.mlmobile.data

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.util.UUID

/**
 * 写真で推論した結果の履歴 1 件. 端末の中だけに残す.
 *
 * @property id 履歴の識別子 (端末で付ける. 縮小画像のファイル名にもなる)
 * @property problemId 問題の識別子. 履歴は問題ごとに分けて出す
 * @property problemName 推論したときの問題の名前
 * @property bundleId 推論に使った一式の識別子
 * @property bundleName 一式の名前. 無ければ null
 * @property savedAtMillis 残した時刻 (端末の時計. 1970 年からのミリ秒)
 * @property classes 確からしさの高い種類 (ML-Studio が返した大きい順. 最大 5 つ)
 * @property conclusion 結論の文. 無ければ null
 */
@Serializable
data class PhotoHistoryEntry(
    val id: String,
    val problemId: String,
    val problemName: String,
    val bundleId: String,
    val bundleName: String? = null,
    val savedAtMillis: Long,
    val classes: List<PhotoClass> = emptyList(),
    val conclusion: String? = null,
)

/** 履歴の索引ファイルの中身. 形を変えるときに読み分けられるよう版を持つ. */
@Serializable
private data class PhotoHistoryIndex(val version: Int = 1, val entries: List<PhotoHistoryEntry> = emptyList())

/**
 * 写真の推論の履歴の保存先. アプリの内部の保存場所 ([directory]. 実機では `filesDir` の下) に, 次の形で置く.
 *
 * - `index.json`: 全ての履歴の結果 (時刻, 問題, 一式, 種類と確からしさ, 結論)
 * - `<識別子>.jpg`: 履歴 1 件の縮小画像 (EXIF を持たない JPEG)
 *
 * 保存場所を Room や DataStore でなくファイルにした理由は, DESIGN.md の「写真の履歴」に書いてある.
 * 内部の保存場所は他のアプリから読めず, 控え (backup) の規則でも写さない.
 *
 * 件数は問題ごとに新しい [limitPerProblem] 件までで, 超えたら古い物から消す.
 * 全ての書き込みは [Mutex] で 1 つずつ順に行い, 索引は一時のファイルに書いてから置き換える
 * (途中で止まっても索引が半分だけ書かれた形にならないため).
 * 読み込みは最初に使うときに 1 度だけ行い, 以降は記憶の中の一覧に反映する.
 *
 * @param directory 履歴を置く場所. 無ければ作る
 * @param limitPerProblem 問題 1 つあたりに残す件数の上限
 * @param newId 履歴の識別子の作り方 (単体テストで決めた値にするため)
 * @param ioDispatcher ファイルの読み書きを動かす糸 (単体テストで呼んだ糸のまま動かすため)
 */
class PhotoHistoryStore(
    private val directory: File,
    val limitPerProblem: Int = DEFAULT_LIMIT,
    private val newId: () -> String = { UUID.randomUUID().toString() },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val mutex = Mutex()

    /** 全ての問題の履歴. 読み込む前は null. 並びは追加した順. 同じ時刻なら後に足した物を新しいとする. */
    private val all = MutableStateFlow<List<PhotoHistoryEntry>?>(null)

    /** 問題 [problemId] の履歴を新しい順に流す. 最初に使うとき, 保存場所から読み込む. */
    fun observe(problemId: String): Flow<List<PhotoHistoryEntry>> =
        all.onStart { load() }
            .filterNotNull()
            .map { list -> list.filter { it.problemId == problemId }.reversed().sortedByDescending { it.savedAtMillis } }

    /**
     * 履歴を 1 件足す. [thumbnail] は縮小画像の JPEG の中身 (無ければ画像無しで残す).
     * 上限を超えた問題の古い履歴は, 縮小画像とともに消す.
     *
     * @return 残した履歴. 書けなければ [IOException]
     */
    suspend fun add(entry: PhotoHistoryEntry, thumbnail: ByteArray?): PhotoHistoryEntry =
        write {
            val saved = entry.copy(id = newId())
            if (thumbnail != null) thumbnailFile(saved.id).writeBytes(thumbnail)
            val next = current + saved
            val kept = trimmed(next)
            commit(kept, also = listOf(saved))
            saved
        }

    /** 履歴 [id] の縮小画像の中身. 履歴が無いか画像が無ければ null. */
    suspend fun thumbnail(id: String): ByteArray? =
        withContext(ioDispatcher) {
            if (!isValidId(id)) return@withContext null
            val file = thumbnailFile(id)
            try {
                if (file.isFile) file.readBytes() else null
            } catch (_: IOException) {
                null
            }
        }

    /** 履歴 [id] を縮小画像とともに消す. 無ければ何もしない. */
    suspend fun remove(id: String) = write { commit(current.filterNot { it.id == id }) }

    /** 問題 [problemId] の履歴を全て消す. */
    suspend fun clearProblem(problemId: String) = write { commit(current.filterNot { it.problemId == problemId }) }

    /** 全ての問題の履歴を消す. つなぐ先を消したときと替えたときに呼ぶ (別の ML-Studio の履歴を残さないため). */
    suspend fun clearAll() = write { commit(emptyList()) }

    // 以下の write のブロックの中でだけ使う. mutex を取った後の状態を扱う

    private inner class Scope(val current: List<PhotoHistoryEntry>) {
        /** 問題ごとに新しい [limitPerProblem] 件だけ残した一覧 (並びは元のまま). */
        fun trimmed(list: List<PhotoHistoryEntry>): List<PhotoHistoryEntry> {
            val drop = list.groupBy { it.problemId }.values.flatMap { group ->
                group.reversed().sortedByDescending { it.savedAtMillis }.drop(limitPerProblem)
            }.toSet()
            return list.filterNot { it in drop }
        }

        /** 索引を書き, 一覧から外れた履歴 (今までの物と, 今足した [also]) の縮小画像を消し, 記憶の中の一覧を替える. */
        fun commit(next: List<PhotoHistoryEntry>, also: List<PhotoHistoryEntry> = emptyList()) {
            writeIndex(next)
            val keep = next.map { it.id }.toSet()
            (current + also).filter { it.id !in keep }.forEach { thumbnailFile(it.id).delete() }
            all.value = next
        }
    }

    private suspend fun <T> write(block: Scope.() -> T): T =
        withContext(ioDispatcher) {
            mutex.withLock {
                val list = all.value ?: readFromDisk().also { all.value = it }
                Scope(list).block()
            }
        }

    private suspend fun load() {
        if (all.value != null) return
        withContext(ioDispatcher) {
            mutex.withLock {
                if (all.value == null) all.value = readFromDisk()
            }
        }
    }

    /**
     * 索引を読み, 索引に無い縮小画像と書きかけの一時のファイルを消す.
     * 索引が無いか壊れていれば空から始める (履歴は捨てても困らない控えなので, 読めない物を無理に直さない).
     */
    private fun readFromDisk(): List<PhotoHistoryEntry> {
        directory.mkdirs()
        val entries = try {
            val file = indexFile()
            if (file.isFile) {
                json.decodeFromString<PhotoHistoryIndex>(file.readText()).entries.filter { isValidId(it.id) }
            } else {
                emptyList()
            }
        } catch (_: Exception) {
            emptyList()
        }
        val keep = entries.map { "${it.id}.jpg" }.toSet() + INDEX_NAME
        directory.listFiles()?.filter { it.name !in keep }?.forEach { it.delete() }
        return entries
    }

    private fun writeIndex(entries: List<PhotoHistoryEntry>) {
        directory.mkdirs()
        val temp = File(directory, "$INDEX_NAME.tmp")
        temp.writeText(json.encodeToString(PhotoHistoryIndex.serializer(), PhotoHistoryIndex(entries = entries)))
        if (!temp.renameTo(indexFile())) {
            temp.delete()
            throw IOException("履歴の索引を書けません")
        }
    }

    private fun indexFile() = File(directory, INDEX_NAME)

    /** 縮小画像のファイル. 識別子は [isValidId] を通った物だけを渡す (ファイル名に使うため). */
    private fun thumbnailFile(id: String) = File(directory, "$id.jpg")

    /** 識別子が端末で作る形 (英数字とハイフン) か. 索引が書き換わっていても, 場所の外のファイルを触らないため. */
    private fun isValidId(id: String): Boolean = id.isNotEmpty() && id.length <= 64 && id.all { it.isLetterOrDigit() || it == '-' }

    companion object {
        /** 問題 1 つあたりに残す件数の上限の既定値. */
        const val DEFAULT_LIMIT = 50

        private const val INDEX_NAME = "index.json"

        private val json = Json { ignoreUnknownKeys = true }
    }
}
