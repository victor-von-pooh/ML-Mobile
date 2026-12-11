package io.github.victor_von_pooh.mlmobile.data

import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.timeout
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.forms.MultiPartFormDataContent
import io.ktor.client.request.prepareRequest
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.content.PartData
import io.ktor.http.content.TextContent
import io.ktor.http.contentLength
import io.ktor.utils.io.readRemaining
import kotlinx.io.readByteArray
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * ML-Studio の `GET /api/mobile/v1/info` の応答.
 *
 * `@Serializable` を付けると, kotlinx.serialization のコンパイラのプラグインが JSON との読み書きの
 * コードを作る. JSON の名前は snake_case なので, Kotlin の名前と違うものは `@SerialName` で結ぶ.
 * ML-Studio は分からない値を null にしてよい決まりなので, 名前の他は null を受け付ける.
 */
@Serializable
data class StudioInfo(
    /** ML-Studio の名前. */
    val name: String,
    /** ML-Studio のバージョン. */
    val version: String? = null,
    /** この応答を返した API のバージョン. */
    @SerialName("api_version") val apiVersion: Int? = null,
    /** ML-Studio が持つ API のバージョンの並び. */
    val versions: List<Int> = emptyList(),
    /** ML-Studio が動く Mac の名前. */
    val machine: String? = null,
    /** ML-Studio の今の時刻 (時差付きの ISO 8601). */
    val now: String? = null,
)

/**
 * ML-Studio の一覧の応答の形 `{"items": [...]}`.
 *
 * ML-Studio は一覧を並びのまま返さず, この形に包む (並びの外に項目を足せるようにするため).
 * 型の引数 `T` は 1 件の項目の型. 1 件の型が `Item` なら `ItemList.serializer(Item.serializer())` のように
 * 1 件の型の読み方を渡して一覧の読み方を作る.
 */
@Serializable
data class ItemList<T>(val items: List<T>)

/** `GET /info` の結果. 読めたら [Ok], 読めなければ ML-Studio との接続の画面の理由付きの [Failed]. */
sealed interface InfoResult {
    data class Ok(val info: StudioInfo) : InfoResult
    data class Failed(val problem: ConnectProblem) : InfoResult
}

/**
 * `POST /pair` に送る本文 `{"code": "<接続コード>", "name": "<スマホの名前>"}`.
 *
 * `name` は任意. null (既定の値) なら本文に書き出さない.
 */
@Serializable
private data class PairRequest(val code: String, val name: String? = null)

/** `POST /pair` の応答 `{"token": "<スマホ用のトークン>"}`. */
@Serializable
private data class PairResponse(val token: String)

/** `POST /pair` の結果. 交換できたら, トークンを入れた接続先の [Ok]. できなければ理由付きの [Failed]. */
sealed interface PairResult {
    data class Ok(val connection: Connection) : PairResult
    data class Failed(val problem: ConnectProblem) : PairResult
}

/**
 * ML-Studio のスマホ用の API を呼ぶ層.
 *
 * ネットワークと通信する下の層 [engine] を引数で受け取る. アプリでは OkHttp を, 単体テストでは Ktor の MockEngine
 * (ネットワークに出ずに決めた応答を返すもの) を渡す. DI のライブラリを使わず, 依存は引数で渡す決まり.
 */
class StudioApi(engine: HttpClientEngine) {
    private val client = HttpClient(engine) {
        // 誤りの番号 (401 など) でも例外にせず応答を返させ, 番号を見て自分で振り分ける
        expectSuccess = false
        // 転送 (3xx) の応答に付いて行かない. 付いて行くと, トークンのヘッダーを付けたまま
        // ts.net の外の宛先に送ってしまうことがあるため. 3xx は想定外の応答として返す
        followRedirects = false
        install(HttpTimeout) {
            // Tailscale の経路が切れているときに長く待たせない
            connectTimeoutMillis = CONNECT_TIMEOUT_MILLIS
            requestTimeoutMillis = REQUEST_TIMEOUT_MILLIS
        }
    }

    /** ML-Studio の応答の JSON を読む決まり. ML-Studio が項目を追加しても読めるように, 知らない項目は読み飛ばす. */
    private val json = Json {
        ignoreUnknownKeys = true
        // NaN と無限大の値 (loss が発散した曲線など) が来ても応答の全体を読めなくしない. 描くときに点ごと除く
        allowSpecialFloatingPointValues = true
    }

    /**
     * ML-Studio の名前とバージョンを読み, このアプリが使う API のバージョンを ML-Studio が持つかを確認する.
     *
     * `suspend` の関数は, 応答を待つ間に呼んだ側のスレッド (画面を描くスレッドなど) を止めずに休める.
     * 呼ぶのはコルーチンの中 (ViewModel の viewModelScope.launch など) から.
     */
    suspend fun fetchInfo(connection: Connection): InfoResult =
        when (val result = get(connection, "/info", StudioInfo.serializer())) {
            is ApiResult.Ok ->
                if (API_VERSION in result.value.versions) {
                    InfoResult.Ok(result.value)
                } else {
                    InfoResult.Failed(ConnectProblem.UnsupportedApiVersion(result.value.versions))
                }
            is ApiResult.Failed -> InfoResult.Failed(result.problem.toConnectProblem())
        }

    /**
     * QR コードから読んだ接続コード [link] を, ML-Studio の `POST /pair` でスマホ用のトークンと交換する.
     *
     * スマホ用の API の中で, トークン無しで呼ぶ唯一の経路. まだトークンを持っていないので,
     * ヘッダー `x-studio-token` は付けない. 交換できたら, 受け取ったトークンを入れた [Connection] を返す
     * (保存するのは呼ぶ側. 接続できたと分かってから保存する).
     *
     * [deviceName] は, ML-Studio の「つないでいるスマホ」に表示するスマホの名前 (任意). 整えた結果が空なら本文に入れない.
     *
     * 接続コードは 1 回使うと消えるので, 同じ [link] で交換し直しても, 一度交換できた後は 401 になる.
     */
    suspend fun pair(link: PairingLink, deviceName: String? = null): PairResult {
        // 送る前に宛先と接続コードの形をもう一度調べる (ts.net の外に送らないため)
        ConnectLink.problemOf(link)?.let { return PairResult.Failed(it) }

        // encodeToString は, 型の値を JSON の文字に書き出す
        val body = json.encodeToString(PairRequest.serializer(), PairRequest(link.code, DeviceName.tidy(deviceName)))
        val result = try {
            sendOrThrow(link.url, PAIR_PATH, PairResponse.serializer()) {
                method = HttpMethod.Post
                // TextContent は, 文字の本文とその種類 (Content-Type) を組にしたもの
                setBody(TextContent(body, ContentType.Application.Json))
            }
        } catch (e: IOException) {
            // 送る前に失敗したなら接続コードはまだ使われていないので, 同じ接続コードで試し直せる.
            // 送った後に切れたなら ML-Studio が交換を済ませたかもしれない (接続コードは 1 回で消える) ので,
            // 試し直さずに QR コードを表示し直してもらう
            val problem = if (failedBeforeSending(e)) ConnectProblem.Unreachable else ConnectProblem.PairInterrupted
            return PairResult.Failed(problem)
        }
        return when (result) {
            is ApiResult.Ok -> {
                val connection = Connection(url = link.url, token = result.value.token)
                // 受け取ったトークンがヘッダーに入れられない形か長すぎるなら, 応答が読めないとして使わない
                if (ConnectLink.problemOf(connection) == null) {
                    PairResult.Ok(connection)
                } else {
                    PairResult.Failed(ConnectProblem.UnreadableBody)
                }
            }
            is ApiResult.Failed -> PairResult.Failed(pairProblem(result.problem))
        }
    }

    /**
     * `POST /pair` の失敗の理由を, ML-Studio との接続の画面の理由に読み替える.
     *
     * この経路の 401 はトークンでなく接続コードが使えないこと (期限切れか使用済み) を表す.
     * 413 は共通の振り分けでは「他の番号」になるので, ここで接続コードの本文が大きすぎることに読み替える.
     */
    private fun pairProblem(problem: ApiProblem): ConnectProblem =
        when (problem) {
            ApiProblem.Unauthorized -> ConnectProblem.CodeRejected
            is ApiProblem.UnexpectedStatus ->
                if (problem.status == 413) ConnectProblem.CodeTooLarge else problem.toConnectProblem()
            else -> problem.toConnectProblem()
        }

    /**
     * ML-Studio のスマホ用の API の読む経路 [path] (`/problems` など. 頭の `/api/mobile/v1` は付けない) を GET で呼び,
     * 応答の JSON を [deserializer] で読む. 読む経路はこの 1 つの関数を通す
     * (宛先の確認, トークン, 時間切れ, 大きさの上限, 応答の状態コードの振り分けを 1 か所にまとめるため).
     *
     * 名前は Ktor の `client.get` と同じだが, こちらは ML-Studio のスマホ用の API に限ったもので, 結果を [ApiResult] で返す.
     *
     * @param connection 接続先
     * @param path 経路. `/` で区切った各区切りは英数字と `-` と `_` だけの 1 字から 128 字まで
     * @param deserializer 応答の JSON の読み方. `@Serializable` の型の `serializer()` を渡す
     * @param query 経路の後ろに付ける値 (`?since=...` など). 値は URL の形に符号化して送る
     */
    suspend fun <T> get(
        connection: Connection,
        path: String,
        deserializer: DeserializationStrategy<T>,
        query: Map<String, String> = emptyMap(),
    ): ApiResult<T> =
        request(connection, path, deserializer) {
            method = HttpMethod.Get
            // parameter は値を URL の形に符号化して `?名前=値` に追加する
            query.forEach { (name, value) -> parameter(name, value) }
        }

    /**
     * ML-Studio のスマホ用の API の経路 [path] (学習を止める `/jobs/{job}/stop` など) を, 本文を付けずに POST で呼び,
     * 応答の JSON を [deserializer] で読む. [get] と同じく, 宛先の確認, トークン, 時間切れ, 大きさの上限,
     * 応答の状態コードの振り分けは [request] と [send] の 1 か所にまとめてある.
     *
     * 引数の意味は [get] と同じ.
     *
     * @param timeoutMillis 応答を待つ時間 (ミリ秒). null なら他の経路と同じ 10 秒. 学習のやり直しは, ML-Studio が開始の前に
     *   config を確認するので長く待つ. 延ばす 2 つの時間の意味は [postForm] と同じ
     */
    suspend fun <T> post(
        connection: Connection,
        path: String,
        deserializer: DeserializationStrategy<T>,
        timeoutMillis: Long? = null,
    ): ApiResult<T> =
        request(connection, path, deserializer) {
            method = HttpMethod.Post
            if (timeoutMillis != null) {
                timeout {
                    requestTimeoutMillis = timeoutMillis
                    socketTimeoutMillis = timeoutMillis
                }
            }
        }

    /**
     * ML-Studio のスマホ用の API の経路 [path] (写真を送る `/bundles/{bundle}/photo` など) へ, multipart/form-data の本文を付けて
     * POST し, 応答の JSON を [deserializer] で読む. 宛先の確認, トークン, 転送に付いて行かないこと, 本文の上限,
     * 応答の状態コードの振り分けは [get] と同じ 1 か所 ([request] と [send]) を通る.
     *
     * 他の経路と違うのは待つ時間だけ. 写真の推論は ML-Studio が数十秒かけることがあるので,
     * この呼び出しだけ [timeoutMillis] まで待つ (他は 10 秒). 待つ時間は 2 つ伸ばす必要がある.
     * - `requestTimeoutMillis`: 要求を始めてから応答が全て返るまでの全体
     * - `socketTimeoutMillis`: 応答の途中で何も届かない間の長さ. 決めないと下の層 (OkHttp) の既定の 10 秒が効き,
     *   推論の間に切れてしまう
     *
     * @param parts 送る部分の並び. 写真は [photoParts] で作る
     * @param timeoutMillis 応答を待つ長さ (ミリ秒)
     */
    suspend fun <T> postForm(
        connection: Connection,
        path: String,
        parts: List<PartData>,
        deserializer: DeserializationStrategy<T>,
        timeoutMillis: Long,
    ): ApiResult<T> =
        request(connection, path, deserializer) {
            method = HttpMethod.Post
            // MultiPartFormDataContent は, 部分の並びを multipart/form-data の 1 つの本文にまとめる
            // (区切りの文字は自動で決まり, Content-Type にも入る)
            setBody(MultiPartFormDataContent(parts))
            // この要求だけ待つ時間を変える (HttpTimeout の設定を要求ごとに上書きする書き方)
            timeout {
                requestTimeoutMillis = timeoutMillis
                socketTimeoutMillis = timeoutMillis
            }
        }

    /**
     * トークンを付ける要求 ([get], [post], [postForm]) の共通の入口. 送る前に宛先と経路を調べ, 問題が無ければ [send] に渡す.
     *
     * @param configure メソッドと, 要求ごとに追加する値 (問い合わせの値など) を決める. トークンのヘッダーはここで付ける.
     *   名前を `build` にしないのは, 受け手の `HttpRequestBuilder` が同じ名前の関数を持ち, 呼び間違えるため
     */
    private suspend fun <T> request(
        connection: Connection,
        path: String,
        deserializer: DeserializationStrategy<T>,
        configure: HttpRequestBuilder.() -> Unit,
    ): ApiResult<T> {
        // 送る前に宛先とトークンの形をもう一度確認する (ts.net の外にトークンを送らないため)
        ConnectLink.problemOf(connection)?.let { return ApiResult.Failed(ApiProblem.BadConnection(it)) }
        // 経路の形が合わなければ送らない. ML-Studio も合わない識別子は段階を呼ばずに 404 にするので, 同じ 404 として返す
        // (識別子は ML-Studio の応答から来るので, `/`, `..`, `?`, `%` などで別の経路を呼ばせないため)
        if (!PATH.matches(path)) return ApiResult.Failed(ApiProblem.NotFound)

        return send(connection.url, path, deserializer) {
            configure()
            header(TOKEN_HEADER, connection.token)
        }
    }

    /**
     * [url] の ML-Studio の [path] に要求を送り, 応答を [deserializer] で読む. GET と POST (本文なしと multipart) の全てがここを通る.
     *
     * 宛先と経路の形は, 呼ぶ側 ([get], [pair]) が送る前に調べておく.
     * 転送に付いて行かないこと, 時間切れ, 本文の上限は, ここで作る client と [read] で扱う.
     *
     * @param build 要求の中身 (メソッド, ヘッダー, 本文) を決める. `HttpRequestBuilder.() -> Unit` は
     *   「HttpRequestBuilder を this として中を動かす関数」の型で, 中では `method = ...` のように直接書ける
     */
    private suspend fun <T> send(
        url: String,
        path: String,
        deserializer: DeserializationStrategy<T>,
        build: HttpRequestBuilder.() -> Unit,
    ): ApiResult<T> =
        try {
            sendOrThrow(url, path, deserializer, build)
        } catch (e: IOException) {
            // 名前を解決できない, 接続できない, 時間切れ, 本文の途中で切れた (Ktor の時間切れの例外も IOException の仲間).
            // 送った後の時間切れと送った後の切断は, ML-Studio に届いていることがあるので, 送る前の失敗と別の理由にする
            ApiResult.Failed(
                when {
                    timedOutAfterSending(e) -> ApiProblem.TimedOut
                    failedBeforeSending(e) -> ApiProblem.Unreachable
                    else -> ApiProblem.LostAfterSending
                },
            )
        }

    /**
     * [send] と同じだが, ネットワークの誤り (IOException) を受け止めずに呼んだ側へ投げる.
     * [pair] は, 送る前の失敗か送った後の失敗かを例外の種類で分けるので, こちらを使う.
     */
    private suspend fun <T> sendOrThrow(
        url: String,
        path: String,
        deserializer: DeserializationStrategy<T>,
        build: HttpRequestBuilder.() -> Unit,
    ): ApiResult<T> =
        // prepareRequest(...).execute { } は, 本文を読む前に応答を渡す形. client.get(...) などは本文を全て読んでから
        // 返すので, 大きな本文でも記憶に溜めてしまう. execute の中で上限の 1 つ先までだけを読み,
        // 抜けたら残りを読まずに捨てる (想定外の大きな応答で端末のメモリを食い潰さないため)
        client.prepareRequest("$url$BASE_PATH$path", build).execute { response -> read(response, deserializer) }

    /**
     * ネットワークの誤り [e] が, 要求を送る前 (ML-Studio に接続する前) に起きたものか.
     *
     * 名前を解決できない, 接続できない, 接続するまでに時間切れ, の 3 つは何も送っていない.
     * 他 (応答を待つ間の時間切れ, 途中で切れた) は, 送った後かもしれないので偽を返す.
     * `is` は「この型 (かその仲間) か」を調べる書き方.
     */
    private fun failedBeforeSending(e: IOException): Boolean =
        e is UnknownHostException || e is ConnectException || e is NoRouteToHostException ||
            e is ConnectTimeoutException

    /**
     * ネットワークの誤り [e] が, 要求を送った後の時間切れ (応答を待つ時間切れか, 応答の途中で何も届かない時間切れ) か.
     * 接続するまでの時間切れ ([ConnectTimeoutException]) は含めない (何も送っていないため).
     */
    private fun timedOutAfterSending(e: IOException): Boolean =
        e !is ConnectTimeoutException && (e is HttpRequestTimeoutException || e is SocketTimeoutException)

    /**
     * 409 の応答の本文 (`{"detail": "..."}`) から, 同時に動かせる学習の上限の文だけを取り出す.
     * 文が [LIMIT_DETAIL_PREFIX] で始まる, 改行の無い [LIMIT_DETAIL_MAX_LENGTH] 字以内の 1 行でなければ null (本文を読めないときも null).
     */
    private suspend fun readLimitDetail(response: HttpResponse): String? =
        try {
            val bytes = response.bodyAsChannel().readRemaining(LIMIT_DETAIL_MAX_BYTES + 1).readByteArray()
            val detail = if (bytes.size > LIMIT_DETAIL_MAX_BYTES) {
                null
            } else {
                (json.parseToJsonElement(bytes.decodeToString()) as? JsonObject)
                    ?.get("detail")?.let { it as? JsonPrimitive }?.takeIf { it.isString }?.content
            }
            detail?.takeIf {
                it.startsWith(LIMIT_DETAIL_PREFIX) && it.length <= LIMIT_DETAIL_MAX_LENGTH && '\n' !in it
            }
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: IOException) {
            null
        }

    /** 応答 [response] の番号を振り分け, 本文を上限まで読んで [deserializer] で読む. */
    private suspend fun <T> read(response: HttpResponse, deserializer: DeserializationStrategy<T>): ApiResult<T> {
        val problem = when (val status = response.status.value) {
            // 成功のステータスコードは, 読む経路と学習を止める経路が 200, 写真の推論と学習のやり直しが 201 (新しく作成するため)
            200, 201 -> null
            401 -> ApiProblem.Unauthorized
            429 -> ApiProblem.TooManyFailures
            404 -> ApiProblem.NotFound
            in 500..599 -> ApiProblem.ServerError(status)
            409 -> ApiProblem.UnexpectedStatus(status, readLimitDetail(response))
            else -> ApiProblem.UnexpectedStatus(status)
        }
        if (problem != null) return ApiResult.Failed(problem)

        // 宣言された大きさ (Content-Length) が上限を超えれば読まず, 宣言が無くても上限の 1 つ先までしか読まない
        val declared = response.contentLength()
        if (declared != null && declared > MAX_BODY_BYTES) {
            return ApiResult.Failed(ApiProblem.UnreadableBody)
        }
        val bytes = response.bodyAsChannel().readRemaining(MAX_BODY_BYTES + 1).readByteArray()
        if (bytes.size > MAX_BODY_BYTES) {
            return ApiResult.Failed(ApiProblem.UnreadableBody)
        }

        return try {
            ApiResult.Ok(json.decodeFromString(deserializer, bytes.decodeToString()))
        } catch (_: SerializationException) {
            ApiResult.Failed(ApiProblem.UnreadableBody)
        } catch (_: IllegalArgumentException) {
            // JSON の形は合うが, 型の決まり (名前が無いなど) に合わない
            ApiResult.Failed(ApiProblem.UnreadableBody)
        }
    }

    // `companion object` はこの型に 1 つだけあるものを置く所 (Java の static に当たる)
    companion object {
        /** このアプリが使う API のバージョン. */
        const val API_VERSION = 1

        /** スマホ用の API の頭. */
        const val BASE_PATH = "/api/mobile/v$API_VERSION"

        /** 接続コードをトークンと交換する経路. */
        const val PAIR_PATH = "/pair"

        /** スマホ用のトークンを入れるヘッダー. */
        const val TOKEN_HEADER = "x-studio-token"

        /** 応答の本文の大きさの上限 (64 KiB). `GET /info` の応答は 1 KiB にも満たない. */
        const val MAX_BODY_BYTES = 64L * 1024

        /** 同時に動かせる学習の上限の文 (学習のやり直しの 409) の頭. ML-Studio がこの形の文だけを返す. */
        const val LIMIT_DETAIL_PREFIX = "同時に動かせる学習は"

        /** 上限の文として読む長さの上限 (文字数). */
        const val LIMIT_DETAIL_MAX_LENGTH = 200

        /** 409 の応答の本文を読む大きさの上限 (バイト). 上限の文は 200 字 (UTF-8 で 600 バイト) まで. */
        const val LIMIT_DETAIL_MAX_BYTES = 2048L

        /**
         * 経路の形. `/` で始まる区切りを 1 つ以上並べ, 各区切りは英数字と `-` と `_` だけの 1 字から 128 字まで
         * (ML-Studio が `{problem}` などの識別子に受け付ける形と同じ).
         */
        private val PATH = Regex("""^(/[A-Za-z0-9_-]{1,128})+$""")

        private const val CONNECT_TIMEOUT_MILLIS = 5_000L
        private const val REQUEST_TIMEOUT_MILLIS = 10_000L
    }
}

/** 識別子 (`{problem}`, `{job}`, `{bundle}`) の形. 英数字と `-` と `_` だけの 1 字から 128 字まで (ML-Studio が受け付ける形). */
private val IDENTIFIER = Regex("^[A-Za-z0-9_-]{1,128}$")

/**
 * 識別子 [id] が経路に入れてよい形か. 識別子は ML-Studio の応答から来るので, 経路を作る所
 * ([trainingPath] など) で必ず調べ, `/`, `..`, `?`, `%` などで別の経路を呼ばせない.
 */
fun isIdentifier(id: String): Boolean = IDENTIFIER.matches(id)

/** 識別子 [id] が合えば経路 [path] (`"/problems/$id/results"` のように組んだもの) を, 合わなければ null (送らない) を返す. */
internal inline fun identifiedPath(id: String, path: () -> String): String? = if (isIdentifier(id)) path() else null
