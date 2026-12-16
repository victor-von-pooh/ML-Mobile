package io.github.victor_von_pooh.mlmobile.data

import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.first
import io.ktor.http.content.PartData
import kotlinx.serialization.DeserializationStrategy

/**
 * 保存した接続先の ML-Studio に問い合わせる層. 接続した後の画面 (問題, 学習, 結果, 写真) はここを通して ML-Studio を読む.
 *
 * ML-Studio との接続の画面は, まだ保存していない接続先を試すので [StudioApi] を直接使う.
 * 他の画面は保存したものを使うので, 接続先を読み出す手間をここにまとめ, 画面ごとに書かずに済むようにする.
 *
 * 問い合わせの結果は [status] に記録する (上の帯が全てのタブで接続の状態を表示するため). 問い合わせを始める前に
 * [StudioStatus.begin] で番号を取り, 終わる順が入れ替わっても新しく始めた方の結果が残るようにする.
 *
 * @param store 接続先の保存
 * @param api ML-Studio のスマホ用の API
 * @param status 接続の状態の記録先. 既定では, 他と共有しない新しい記録先を使う. 実行中の学習の読み込み ([fetchRunningJobs]) も
 *   ここに実行中の学習の有無を書く
 */
class StudioClient(
    private val store: ConnectionStore,
    private val api: StudioApi,
    internal val status: StudioStatus = StudioStatus(),
) {
    /**
     * 保存した接続先の ML-Studio の [path] を GET で読む. 保存していなければ送らずに [ApiProblem.NoConnection] を返す.
     *
     * 引数の意味は [StudioApi.get] と同じ. 名前は Ktor の `client.get` と同じだが, ML-Studio のスマホ用の API に限ったもの.
     *
     * @param recordStatus 結果を接続の状態 ([status]) に記録するか. 画面の裏で読むもの (名前の表) は記録しない.
     *   画面が読んでいない間の結果で, 上の帯や接続の画面に出す状態を書き換えないため
     */
    suspend fun <T> get(
        path: String,
        deserializer: DeserializationStrategy<T>,
        query: Map<String, String> = emptyMap(),
        recordStatus: Boolean = true,
    ): ApiResult<T> {
        if (!recordStatus) {
            val connection = store.connection.first() ?: return ApiResult.Failed(ApiProblem.NoConnection)
            return api.get(connection, path, deserializer, query)
        }
        val ticket = status.begin()
        // first は Flow の最初の値を 1 つだけ受け取って読むのをやめる
        val connection = store.connection.first() ?: return noConnection(ticket)
        return api.get(connection, path, deserializer, query).also { status.record(ticket, it) }
    }

    /**
     * 保存した接続先の ML-Studio の [path] を本文なしの POST で呼ぶ (学習を止めるなど). 保存していなければ送らずに
     * [ApiProblem.NoConnection] を返す. 引数の意味は [StudioApi.post] と同じ.
     */
    suspend fun <T> post(
        path: String,
        deserializer: DeserializationStrategy<T>,
        timeoutMillis: Long? = null,
    ): ApiResult<T> {
        val ticket = status.begin()
        val connection = store.connection.first() ?: return noConnection(ticket)
        return api.post(connection, path, deserializer, timeoutMillis).also { status.record(ticket, it) }
    }

    /**
     * 保存した接続先の ML-Studio の [path] へ multipart の本文を POST で送る. 保存していなければ送らずに
     * [ApiProblem.NoConnection] を返す. 引数の意味は [StudioApi.postForm] と同じ.
     */
    suspend fun <T> postForm(
        path: String,
        parts: List<PartData>,
        deserializer: DeserializationStrategy<T>,
        timeoutMillis: Long,
    ): ApiResult<T> {
        val ticket = status.begin()
        val connection = store.connection.first() ?: return noConnection(ticket)
        return api.postForm(connection, path, parts, deserializer, timeoutMillis).also { status.record(ticket, it) }
    }

    /**
     * 保存した接続先を再読み込みせず, 渡した [connection] へ multipart の本文を POST で送る (写真の推論).
     * 送り始めるときにとった接続で最後まで送り, 縮小している間や待っている間に接続先が替わっても,
     * 別の ML-Studio へ写真が届かないようにするため.
     *
     * [connection] が今の接続先でなくなっていたら, 結果を接続の状態に記録しない (前の ML-Studio の結果で,
     * 今の接続先の状態を書き換えないため). 番号を取った後に今の接続先を読むので, 読んだ後に替わったときは
     * [StudioStatus.reset] がこの番号を古いものにする.
     */
    suspend fun <T> postForm(
        connection: Connection,
        path: String,
        parts: List<PartData>,
        deserializer: DeserializationStrategy<T>,
        timeoutMillis: Long,
    ): ApiResult<T> {
        val ticket = status.begin()
        val current = try {
            store.activeUrl()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // 端末の保存を読めなければ記録しない. 記録は表示のためだけなので, 写真は送る
            null
        }
        return api.postForm(connection, path, parts, deserializer, timeoutMillis).also {
            if (current == connection.url) status.record(ticket, it)
        }
    }

    /** 接続先が無いことを [ticket] の番号で記録して, その失敗を返す. */
    private fun noConnection(ticket: Long): ApiResult<Nothing> =
        ApiResult.Failed(ApiProblem.NoConnection).also { status.record(ticket, it) }
}
