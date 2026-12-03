package io.github.victor_von_pooh.mlmobile.data

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID

/**
 * 写真で推論した結果の履歴 1 件. 端末の中だけに残す.
 *
 * @property id 履歴の識別子 (端末で付ける. 縮小画像のファイル名にもなる)
 * @property problemId 問題の識別子. 履歴は問題ごとに分けて表示する
 * @property problemName 推論したときの問題の名前
 * @property bundleId 推論に使ったパッケージの識別子
 * @property bundleName パッケージの名前. 無ければ null
 * @property savedAtMillis 残した時刻 (端末の時計. 1970 年からのミリ秒)
 * @property classes 確からしさの高い種類 (ML-Studio が返した大きい順. 最大 5 つ)
 * @property conclusion 結論の文. 無ければ null
 * @property heldVerdict 赤の判定 (結論を出していない結果). 赤でなければ null (以前の履歴も null)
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
    val heldVerdict: PhotoHeldVerdict? = null,
)

/** 履歴の索引ファイルの中身. 形を変えるときに読み分けられるようバージョンを持つ. */
@Serializable
private data class PhotoHistoryIndex(val version: Int = 1, val entries: List<PhotoHistoryEntry> = emptyList())

/**
 * 写真の推論の履歴の保存先. アプリの内部の保存場所 ([directory]. 実機では `filesDir` の下) に, 次の形で置く.
 *
 * - `index.json`: 全ての履歴の結果 (時刻, 問題, パッケージ, 種類と確からしさ, 結論)
 * - `<識別子>.jpg`: 履歴 1 件の縮小画像 (EXIF を持たない JPEG)
 *
 * 保存場所を Room や DataStore でなくファイルにした理由は, DESIGN.md の「写真の履歴」に書いてある.
 * 内部の保存場所は他のアプリから読めず, バックアップ (backup) の規則でもコピーしない.
 *
 * 件数は問題ごとに新しい [limitPerProblem] 件までで, 超えたら古いものから消す.
 * 全ての書き込みは [Mutex] で 1 つずつ順に行い, 索引は一時のファイルに書いてから置き換える
 * (途中で止まっても索引が半分だけ書かれた形にならないため).
 * 読み込みは最初に使うときに 1 度だけ行い, 以降は記憶の中の一覧に反映する.
 *
 * @param directory 履歴を置く場所. 無ければ作る
 * @param limitPerProblem 問題 1 つあたりに残す件数の上限
 * @param newId 履歴の識別子の作り方 (単体テストで決めた値にするため)
 * @param ioDispatcher ファイルの読み書きを動かすスレッド (単体テストで呼んだスレッドのまま動かすため)
 */
class PhotoHistoryStore(
    private val directory: File,
    val limitPerProblem: Int = DEFAULT_LIMIT,
    private val newId: () -> String = { UUID.randomUUID().toString() },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val mutex = Mutex()

    /** 全ての問題の履歴. 読み込む前は null. 並びは追加した順. 同じ時刻なら後に追加したものを新しいとする. */
    private val all = MutableStateFlow<List<PhotoHistoryEntry>?>(null)

    /** 問題 [problemId] の履歴を新しい順に流す. 最初に使うとき, 保存場所から読み込む. */
    fun observe(problemId: String): Flow<List<PhotoHistoryEntry>> =
        all.onStart { load() }
            // 読み込みに失敗した (一時の入出力の失敗) ときは, 待ち続けずに空の履歴として返す. 読めたら続きを流す
            .map { it ?: emptyList() }
            .map { list -> list.filter { it.problemId == problemId }.reversed().sortedByDescending { it.savedAtMillis } }

    /**
     * 履歴を 1 件追加する. [thumbnail] は縮小画像の JPEG の中身 (無ければ画像無しで残す).
     * 上限を超えた問題の古い履歴は, 縮小画像とともに消す.
     *
     * @return 残した履歴. 書けなければ [IOException]
     */
    suspend fun add(entry: PhotoHistoryEntry, thumbnail: ByteArray?): PhotoHistoryEntry =
        addIf(entry, thumbnail) { true }!!

    /**
     * [allow] が真のときだけ履歴を追加する. [allow] は書き込みの順番待ちの中 (他の書き込みと同時に動かない所) で呼ぶ.
     * 接続先が替わったかを調べるのに使う. 接続先を替えると履歴は全て消される ([clearAll]) が,
     * その消す書き込みも同じ順番待ちを通るので, 消した後に前の結果が書かれることがない.
     *
     * @return 残した履歴. [allow] が偽で足さなかったら null
     */
    suspend fun addIf(entry: PhotoHistoryEntry, thumbnail: ByteArray?, allow: suspend () -> Boolean): PhotoHistoryEntry? =
        write {
            if (!allow()) return@write null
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

    /** 全ての問題の履歴を消す. 接続先を消したときと替えたときに呼ぶ (別の ML-Studio の履歴を残さないため). */
    suspend fun clearAll() =
        withContext(ioDispatcher) {
            mutex.withLock {
                // 索引を読めていなくても消す (読めないときこそ, 古い履歴を残さないため)
                Scope(all.value ?: emptyList()).clearEverything()
            }
        }

    // 以下の write のブロックの中でだけ使う. mutex を取った後の状態を扱う

    private inner class Scope(val current: List<PhotoHistoryEntry>) {
        /** 問題ごとに新しい [limitPerProblem] 件だけ残した一覧 (並びは元のまま. 外すものは識別子で比べる). */
        fun trimmed(list: List<PhotoHistoryEntry>): List<PhotoHistoryEntry> {
            val drop = list.groupBy { it.problemId }.values.flatMap { group ->
                group.reversed().sortedByDescending { it.savedAtMillis }.drop(limitPerProblem).map { it.id }
            }.toSet()
            return list.filterNot { it.id in drop }
        }

        /**
         * 全ての履歴を消す. 先に「消す途中」を示すフラグのファイルを置き, 縮小画像を全て消し, 最後に空の索引を書いてフラグを外す.
         * 索引を書けないなど途中で失敗してもフラグが残り, 次の読み込みで続きを行う
         * (古い ML-Studio の履歴を残さないため). 記憶の中の一覧は失敗しても空にする.
         */
        fun clearEverything() {
            directory.mkdirs()
            try {
                writeDurably(File(directory, CLEAR_MARKER), "")
            } catch (_: IOException) {
                // フラグを置けなくても, 消せるところまで消す
            }
            try {
                finishClear()
            } finally {
                all.value = emptyList()
            }
        }

        /** 索引を書き, 一覧から外れた履歴 (今までのものと, 今追加した [also]) の縮小画像を消し, 記憶の中の一覧を替える. */
        fun commit(next: List<PhotoHistoryEntry>, also: List<PhotoHistoryEntry> = emptyList()) {
            writeIndex(next)
            val keep = next.map { it.id }.toSet()
            (current + also).filter { it.id !in keep }.forEach { thumbnailFile(it.id).delete() }
            all.value = next
        }
    }

    private suspend fun <T> write(block: suspend Scope.() -> T): T =
        withContext(ioDispatcher) {
            mutex.withLock {
                // 読めなかった (一時の失敗) ときは, 索引を上書きしないよう書き込みも断る
                val list = all.value ?: readFromDisk()?.also { all.value = it } ?: throw IOException("履歴の索引を読めません")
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
     *
     * - 「全て消す」の途中を示すフラグがあれば, 続きを行って空から始める ([finishClear])
     * - 一時の失敗 ([IOException]) のときは null を返し, 片付けも索引の上書きもしない (読めなかっただけの履歴を失わないため)
     * - 索引の形が壊れている (JSON として読めない) ときは, 別名 (`index.json.broken`) に退避してから空で始める
     */
    private fun readFromDisk(): List<PhotoHistoryEntry>? {
        directory.mkdirs()
        if (File(directory, CLEAR_MARKER).exists()) {
            return try {
                finishClear()
                emptyList()
            } catch (_: IOException) {
                null
            }
        }
        val file = indexFile()
        val entries = try {
            if (file.isFile) {
                json.decodeFromString<PhotoHistoryIndex>(file.readText()).entries.filter { isValidId(it.id) }
            } else {
                emptyList()
            }
        } catch (_: IOException) {
            return null
        } catch (_: SerializationException) {
            quarantine(file)
            emptyList()
        } catch (_: IllegalArgumentException) {
            // 形の読み違いは SerializationException の他に, この例外が発生することもある
            quarantine(file)
            emptyList()
        }
        val keep = entries.map { "${it.id}.jpg" }.toSet() + INDEX_NAME + BROKEN_NAME
        directory.listFiles()?.filter { it.name !in keep }?.forEach { it.delete() }
        return entries
    }

    /** 壊れた索引を別名に退避する (原因を調べられるよう残す. 前の退避は上書きする). */
    private fun quarantine(file: File) {
        val target = File(directory, BROKEN_NAME)
        target.delete()
        if (!file.renameTo(target)) file.delete()
    }

    /** 縮小画像と一時のファイルを全て消し, 空の索引を書き, 「消す途中」のフラグを外す. 失敗すれば [IOException] (フラグは残る). */
    private fun finishClear() {
        val files = directory.listFiles().orEmpty()
        // 縮小画像を先に消す (一時のファイルが消せなくても, 画像は消えているように)
        // 壊れて退避した索引 (古い ML-Studio の問題名や結論を含みうる) も消す
        (files.filter { it.name.endsWith(".jpg") } + files.filter { it.name.endsWith(".tmp") || it.name == BROKEN_NAME }).forEach {
            if (!it.delete() && it.exists()) throw IOException("履歴のファイルを消せません")
        }
        writeIndex(emptyList())
        File(directory, CLEAR_MARKER).delete()
    }

    private fun writeIndex(entries: List<PhotoHistoryEntry>) {
        directory.mkdirs()
        val temp = File(directory, "$INDEX_NAME.tmp")
        val text = json.encodeToString(PhotoHistoryIndex.serializer(), PhotoHistoryIndex(entries = entries))
        // 置き換える前に中身を端末の記憶に確実に書き込む (電源が落ちても空や半端な索引にならないため)
        writeDurably(temp, text)
        if (!temp.renameTo(indexFile())) {
            temp.delete()
            throw IOException("履歴の索引を書けません")
        }
    }

    /** [text] を [file] に書き, 端末の記憶に確実に書き込んでから戻る. */
    private fun writeDurably(file: File, text: String) {
        FileOutputStream(file).use { out ->
            out.write(text.toByteArray())
            out.fd.sync()
        }
    }

    private fun indexFile() = File(directory, INDEX_NAME)

    /** 縮小画像のファイル. 識別子は [isValidId] の確認に成功したものだけを渡す (ファイル名に使うため). */
    private fun thumbnailFile(id: String) = File(directory, "$id.jpg")

    /** 識別子が端末で作る形 (英数字とハイフン) か. 索引が書き換わっていても, 場所の外のファイルを触らないため. */
    private fun isValidId(id: String): Boolean = id.isNotEmpty() && id.length <= 64 && id.all { it.isLetterOrDigit() || it == '-' }

    companion object {
        /** 問題 1 つあたりに残す件数の上限の既定値. */
        const val DEFAULT_LIMIT = 50

        private const val INDEX_NAME = "index.json"

        /** 壊れた索引の退避先の名前. */
        private const val BROKEN_NAME = "index.json.broken"

        /** 「全て消す」の途中を示すフラグのファイル名. */
        private const val CLEAR_MARKER = "clear.pending"

        private val json = Json { ignoreUnknownKeys = true }
    }
}
