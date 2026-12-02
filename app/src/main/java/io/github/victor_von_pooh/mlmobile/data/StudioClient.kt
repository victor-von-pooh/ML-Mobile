package io.github.victor_von_pooh.mlmobile.data

import kotlinx.coroutines.flow.first
import io.ktor.http.content.PartData
import kotlinx.serialization.DeserializationStrategy

/**
 * 覚えたつなぐ先の ML-Studio に問い合わせる層. つながった後の画面 (問題, 学習, 結果, 写真) はここを通して ML-Studio を読む.
 *
 * ML-Studio との接続の画面は, まだ覚えていないつなぐ先を試すので [StudioApi] を直に使う.
 * 他の画面は覚えた物を使うので, つなぐ先を読み出す手間をここにまとめ, 画面ごとに書かずに済むようにする.
 *
 * @param store つなぐ先の保存
 * @param api ML-Studio のスマホ用の API
 */
class StudioClient(
    private val store: ConnectionStore,
    private val api: StudioApi,
) {
    /**
     * 覚えたつなぐ先の ML-Studio の [path] を GET で読む. 覚えていなければ送らずに [ApiProblem.NoConnection] を返す.
     *
     * 引数の意味は [StudioApi.get] と同じ. 名前は Ktor の `client.get` と同じだが, ML-Studio のスマホ用の API に限った物.
     */
    suspend fun <T> get(
        path: String,
        deserializer: DeserializationStrategy<T>,
        query: Map<String, String> = emptyMap(),
    ): ApiResult<T> {
        // first は Flow の最初の値を 1 つだけ受け取って読むのをやめる
        val connection = store.connection.first() ?: return ApiResult.Failed(ApiProblem.NoConnection)
        return api.get(connection, path, deserializer, query)
    }

    /**
     * 保存した接続先の ML-Studio の [path] を, リクエストボディなしの POST で呼ぶ (学習を止める, やり直すなど). 保存していなければ送らずに
     * [ApiProblem.NoConnection] を返す. 引数の意味は [StudioApi.post] と同じ.
     */
    suspend fun <T> post(
        path: String,
        deserializer: DeserializationStrategy<T>,
        timeoutMillis: Long? = null,
    ): ApiResult<T> {
        val connection = store.connection.first() ?: return ApiResult.Failed(ApiProblem.NoConnection)
        return api.post(connection, path, deserializer, timeoutMillis)
    }

    /**
     * 覚えたつなぐ先の ML-Studio の [path] へ multipart の本文を POST で送る. 覚えていなければ送らずに
     * [ApiProblem.NoConnection] を返す. 引数の意味は [StudioApi.postForm] と同じ.
     */
    suspend fun <T> postForm(
        path: String,
        parts: List<PartData>,
        deserializer: DeserializationStrategy<T>,
        timeoutMillis: Long,
    ): ApiResult<T> {
        val connection = store.connection.first() ?: return ApiResult.Failed(ApiProblem.NoConnection)
        return api.postForm(connection, path, parts, deserializer, timeoutMillis)
    }

    /**
     * 覚えたつなぐ先を読み直さず, 渡した [connection] へ multipart の本文を POST で送る (写真の推論).
     * 送り始めるときにとった接続で最後まで送り, 縮めている間や待っている間につなぐ先が替わっても,
     * 別の ML-Studio へ写真が届かないようにするため.
     */
    suspend fun <T> postForm(
        connection: Connection,
        path: String,
        parts: List<PartData>,
        deserializer: DeserializationStrategy<T>,
        timeoutMillis: Long,
    ): ApiResult<T> = api.postForm(connection, path, parts, deserializer, timeoutMillis)
}
