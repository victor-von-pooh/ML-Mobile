package io.github.victor_von_pooh.mlmobile.data

import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.IOException

/**
 * 殻の `GET /api/mobile/v1/info` の答え.
 *
 * `@Serializable` を付けると, kotlinx.serialization のコンパイラのプラグインが JSON との読み書きの
 * コードを作る. JSON の名前は snake_case なので, Kotlin の名前と違う物は `@SerialName` で結ぶ.
 * 殻は分からない値を null にしてよい決まりなので, 名前の他は null を受け付ける.
 */
@Serializable
data class StudioInfo(
    /** 殻の名前. */
    val name: String,
    /** 殻の版. */
    val version: String? = null,
    /** この答えを返した API の版. */
    @SerialName("api_version") val apiVersion: Int? = null,
    /** 殻が持つ API の版の並び. */
    val versions: List<Int> = emptyList(),
    /** 殻が動く Mac の名前. */
    val machine: String? = null,
    /** 殻の今の時刻 (時差付きの ISO 8601). */
    val now: String? = null,
)

/** 殻に問い合わせた結果. 読めたら [Ok], 読めなければ理由付きの [Failed]. */
sealed interface InfoResult {
    data class Ok(val info: StudioInfo) : InfoResult
    data class Failed(val problem: ConnectProblem) : InfoResult
}

/**
 * 殻のスマホ用の API を呼ぶ層.
 *
 * 網に出す下の層 [engine] を引数で受け取る. アプリでは OkHttp を, 単体テストでは Ktor の MockEngine
 * (網に出ずに決めた答えを返す物) を渡す. DI のライブラリを使わず, 依存は引数で渡す決まり.
 */
class StudioApi(engine: HttpClientEngine) {
    private val client = HttpClient(engine) {
        // 誤りの番号 (401 など) でも例外にせず答えを返させ, 番号を見て自分で振り分ける
        expectSuccess = false
        install(HttpTimeout) {
            // Tailscale の道が切れているときに長く待たせない
            connectTimeoutMillis = CONNECT_TIMEOUT_MILLIS
            requestTimeoutMillis = REQUEST_TIMEOUT_MILLIS
        }
    }

    /** 殻の答えの JSON を読む決まり. 殻が項目を足しても読めるように, 知らない項目は読み飛ばす. */
    private val json = Json { ignoreUnknownKeys = true }

    /**
     * 殻の名前と版を読み, このアプリが使う API の版を殻が持つかを確かめる.
     *
     * `suspend` の関数は, 答えを待つ間に呼んだ側の糸 (画面を描く糸など) を止めずに休める.
     * 呼ぶのはコルーチンの中 (ViewModel の viewModelScope.launch など) から.
     */
    suspend fun fetchInfo(connection: Connection): InfoResult {
        val response = try {
            client.get("${connection.url}$BASE_PATH/info") {
                header(TOKEN_HEADER, connection.token)
            }
        } catch (_: IOException) {
            // 名前が引けない, つながらない, 時間切れ (Ktor の時間切れの例外も IOException の仲間)
            return InfoResult.Failed(ConnectProblem.Unreachable)
        }

        val problem = when (response.status) {
            HttpStatusCode.OK -> null
            HttpStatusCode.Unauthorized -> ConnectProblem.Unauthorized
            HttpStatusCode.TooManyRequests -> ConnectProblem.TooManyFailures
            HttpStatusCode.NotFound -> ConnectProblem.NoMobileApi
            else -> ConnectProblem.UnexpectedStatus(response.status.value)
        }
        if (problem != null) return InfoResult.Failed(problem)

        val info = try {
            json.decodeFromString<StudioInfo>(response.bodyAsText())
        } catch (_: SerializationException) {
            return InfoResult.Failed(ConnectProblem.UnreadableBody)
        } catch (_: IllegalArgumentException) {
            // JSON の形は合うが, 型の決まり (名前が無いなど) に合わない
            return InfoResult.Failed(ConnectProblem.UnreadableBody)
        }

        if (API_VERSION !in info.versions) {
            return InfoResult.Failed(ConnectProblem.UnsupportedApiVersion(info.versions))
        }
        return InfoResult.Ok(info)
    }

    // `companion object` はこの型に 1 つだけある物を置く所 (Java の static に当たる)
    companion object {
        /** このアプリが使う API の版. */
        const val API_VERSION = 1

        /** スマホ用の API の頭. */
        const val BASE_PATH = "/api/mobile/v$API_VERSION"

        /** スマホ用のトークンを入れるヘッダー. */
        const val TOKEN_HEADER = "x-studio-token"

        private const val CONNECT_TIMEOUT_MILLIS = 5_000L
        private const val REQUEST_TIMEOUT_MILLIS = 10_000L
    }
}
