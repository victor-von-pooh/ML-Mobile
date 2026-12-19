package io.github.victor_von_pooh.mlmobile.data

import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * 画面に出す名前の表. ML-Studio のスマホ用の API (`GET /names`) から受け取り, アプリには写しを持たない
 * (名前は値を決めているリポジトリが 1 か所だけで持つため. ML-Studio の画面とスマホで同じものを同じ名前で読めるようにする).
 *
 * 表の名前 ([STAGES] など) ごとに, キーから名前への表を持つ. 知らない表とキーはそのまま持ち, 使わない.
 *
 * @property tables 表の名前から, キーと名前の表への対応
 */
data class ScreenNames(val tables: Map<String, Map<String, String>> = emptyMap()) {
    /**
     * 表 [table] のキー [key] の名前. 表に無い (古い ML-Studio. 表が増える前の値) ときは [fallback] を返す.
     * [fallback] の既定はキーそのもの (ML-Studio の docs/DESIGN.md の `GET /names` の決まり).
     */
    fun name(table: String, key: String, fallback: String = key): String =
        tables[table]?.get(key)?.takeUnless { it.isBlank() } ?: fallback

    companion object {
        /** 何も受け取っていない表. 全ての名前がキーのまま出る. */
        val EMPTY = ScreenNames()

        /** 段階の名前 (problem, data, model, train, infer). */
        const val STAGES = "stages"

        /** 段階の状態の名前 (skip, blocked, running, stale, partial, done, none). */
        const val STATES = "states"

        /** 学習の評価の段階の短い名前 (good, unclear, bad, unknown). */
        const val LEVELS = "levels"

        /** 学習の評価の段階のバッジの語 (good, unclear, bad, unknown). 「この結果」のバッジの語も同じ. */
        const val LEVEL_BADGES = "level_badges"

        /**
         * 「この結果: 良い」などの判定のラベル (キーは判定のキー. reliable, unreliable, unknown).
         * v1 の前からある表で, unknown は黄と灰のどちらも指す. [LEVEL_VERDICTS] を返さない ML-Studio でだけ使う.
         */
        const val VERDICTS = "verdicts"

        /** 判定の言葉 (キーは判定のキー). 理由の文の頭に付く. [LEVEL_VERDICT_HEADS] を返さない ML-Studio でだけ使う. */
        const val VERDICT_HEADS = "verdict_heads"

        /** 理由の見出し (キーは判定のキー). [LEVEL_REASON_HEADINGS] を返さない ML-Studio でだけ使う. */
        const val REASON_HEADINGS = "reason_headings"

        /** 「この結果: 良い」などの判定のラベル (キーは判定の色. good, unclear, bad, unknown). */
        const val LEVEL_VERDICTS = "level_verdicts"

        /** 判定の言葉 (キーは判定の色. good, unclear, bad). 理由の文の頭に付く. 灰は頭を持たない. */
        const val LEVEL_VERDICT_HEADS = "level_verdict_heads"

        /** 理由の見出し (キーは判定の色. good, unclear, bad, unknown). */
        const val LEVEL_REASON_HEADINGS = "level_reason_headings"

        /** 学習の警告の文 (loss_not_finite, loss_stalled). */
        const val WARNINGS = "warnings"

        /** loss の曲線の系列名 (train, valid). */
        const val SERIES = "series"
    }
}

/** 名前の表の経路. */
const val NAMES_PATH = "/names"

/**
 * 名前の表の JSON [element] を読む. 崩れた値でも例外にせず, 読める表とキーだけを持つ.
 * オブジェクトでない表と, 文字でない名前は読み飛ばす (表とキーは後から足されるので, 知らない形で全体を捨てないため).
 */
fun parseScreenNames(element: JsonElement): ScreenNames {
    val root = element as? JsonObject ?: return ScreenNames.EMPTY
    val tables = root.mapNotNull { (table, value) ->
        val obj = value as? JsonObject ?: return@mapNotNull null
        val names = obj.mapNotNull { (key, name) ->
            (name as? JsonPrimitive)?.takeIf { it.isString }?.content?.let { key to it }
        }.toMap()
        table to names
    }.toMap()
    return ScreenNames(tables)
}

/** 名前の表 [names] を JSON にする (端末に保存するため). */
fun ScreenNames.toJson(): JsonElement =
    buildJsonObject {
        tables.forEach { (table, names) ->
            put(table, buildJsonObject { names.forEach { (key, name) -> put(key, name) } })
        }
    }

/**
 * 名前の表を読む. `GET /names` が無い古い ML-Studio (404) は, 空の表を読めたものとする (全ての名前をキーのまま出す).
 * 他の失敗はそのまま返す. 結果は接続の状態に記録しない (画面の裏で読むので, 接続の状態は画面が読んだ結果だけで決めるため).
 */
suspend fun StudioClient.fetchScreenNames(): ApiResult<ScreenNames> =
    when (val result = get(NAMES_PATH, JsonElement.serializer(), recordStatus = false)) {
        is ApiResult.Ok -> ApiResult.Ok(parseScreenNames(result.value))
        is ApiResult.Failed ->
            if (result.problem == ApiProblem.NotFound) ApiResult.Ok(ScreenNames.EMPTY) else result
    }

/**
 * 名前の表の置き場. 接続した後に 1 回読み, アプリの中で持つ. 読み直すのは接続し直したとき (宛先かトークンが替わったとき) だけ.
 *
 * 最後に読めた表は端末 ([file]. アプリの内部の保存場所) にも書く. ウィジェット, タイル, 通知は, アプリが止まった後に
 * 別に動くことがあるので, 通信せずに保存した表で名前を出す ([cached]).
 *
 * @param file 表を書くファイル
 * @param io ファイルを読み書きするスレッド. 既定は [Dispatchers.IO]. 単体テストはテストの時計で動くものを渡す
 */
class ScreenNamesStore(private val file: File, private val io: CoroutineDispatcher = Dispatchers.IO) {
    private val _names = MutableStateFlow(ScreenNames.EMPTY)

    /** 今の名前の表. 読む前は空 (キーのまま出る). */
    val names: StateFlow<ScreenNames> = _names.asStateFlow()

    private val mutex = Mutex()

    /** 端末の表を読んだか. */
    private var restored = false

    /** 表を読めた接続先のキー. まだ読めていなければ null. */
    private var loadedFor: Int? = null

    /** 最後に読み始めた接続先のキー. 消した後は null. 読み終えたときに, これと同じキーの表だけを書く. */
    private var requested: Int? = null

    /** 今の表. まだ持っていなければ, 端末に保存した表を読む (通信はしない). */
    suspend fun cached(): ScreenNames = mutex.withLock { restoreLocked() }

    /**
     * 接続先のキー [key] で表を読む. 同じキーで読めていれば読まない. 読めなければ, 前の表を残す
     * (次に ML-Studio に届いたときに読み直す. [watch]).
     */
    suspend fun load(key: Int, fetch: suspend () -> ApiResult<ScreenNames>) {
        val needed = mutex.withLock {
            restoreLocked()
            (loadedFor != key).also { if (it) requested = key }
        }
        if (!needed) return
        // 読む間は鍵を持たない (ウィジェットなどが保存した表を待たずに読めるようにするため)
        val result = fetch()
        if (result !is ApiResult.Ok) return
        mutex.withLock {
            // 読んでいる間に接続先を消したか替えたときは書かない (前の接続先の表を書き戻さないため)
            if (requested != key) return
            _names.value = result.value
            loadedFor = key
            write(result.value)
        }
    }

    /** 接続先を消したときに呼ぶ. 表と端末のファイルを消す (別の ML-Studio の名前を出さないため). */
    suspend fun clear() {
        mutex.withLock {
            _names.value = ScreenNames.EMPTY
            loadedFor = null
            requested = null
            restored = true
            withContext(io) { runCatching { file.delete() } }
        }
    }

    /**
     * 接続先 [keys] が替わるたびに表を読む. 読めなかったときは, ML-Studio に届いた ([ConnectionState.Connected]) ときに読み直す.
     *
     * @param keys 今の接続先のキー. 接続していなければ null
     * @param state 接続の状態
     * @param fetch 表を読む処理
     */
    fun watch(
        scope: CoroutineScope,
        keys: Flow<Int?>,
        state: Flow<ConnectionState>,
        fetch: suspend () -> ApiResult<ScreenNames>,
    ) {
        scope.launch {
            combine(keys.distinctUntilChanged(), state) { key, connection -> key to connection }
                // DataStore の読み出しの失敗でアプリを落とさない
                .catch { }
                .collect { (key, connection) ->
                    // 読んでいる途中で止めない (読んだ結果で接続の状態が替わり, もう一度ここに来るため)
                    if (key == null || connection == ConnectionState.NeedsConnect || connection == ConnectionState.Unreachable) {
                        return@collect
                    }
                    safely { load(key, fetch) }
                }
        }
    }

    private suspend fun restoreLocked(): ScreenNames {
        if (!restored) {
            restored = true
            read()?.let { saved -> if (_names.value == ScreenNames.EMPTY) _names.value = saved }
        }
        return _names.value
    }

    private suspend fun read(): ScreenNames? =
        withContext(io) {
            try {
                if (file.exists()) parseScreenNames(Json.parseToJsonElement(file.readText())) else null
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // 壊れていれば使わない. 次に読めたときに書き直す
                null
            }
        }

    private suspend fun write(names: ScreenNames) {
        withContext(io) {
            try {
                file.parentFile?.mkdirs()
                val temp = File(file.parentFile, "${file.name}.tmp")
                temp.writeText(names.toJson().toString())
                if (!temp.renameTo(file)) temp.delete()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // 書けなくても, アプリの中の表は使える
            }
        }
    }

    /** [block] を実行し, キャンセル以外の例外は捨てる (表を読めなくてもアプリを落とさないため). */
    private suspend fun safely(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // 次に ML-Studio に届いたときに読み直す
        }
    }
}
