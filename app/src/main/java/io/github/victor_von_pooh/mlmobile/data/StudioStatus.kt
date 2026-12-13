package io.github.victor_von_pooh.mlmobile.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 今の接続先の ML-Studio との接続の状態. 上の帯が全てのタブで表示する.
 *
 * 最後に ML-Studio へ問い合わせた結果から決める. 401 以外の応答 (404 や 500 など) は, ML-Studio までは届いているので
 * [Connected] にする (理由はタブの中のカードが伝え, 上の帯は届くかどうかだけを伝えるため).
 */
enum class ConnectionState {
    /** まだ問い合わせていない (アプリを開いた直後, 接続先を替えた直後). */
    Unknown,

    /** 最後の問い合わせが ML-Studio に届いた. */
    Connected,

    /** 最後の問い合わせが届かなかった ([isNetworkError]). 待てば戻ることが多い. */
    Unreachable,

    /** 接続先が無い, 形式が合わない, トークンが合わない ([needsConnect]). QR コードを読み取り直すまで戻らない. */
    NeedsConnect,
    ;

    companion object {
        /** 問い合わせの結果 [result] から決まる状態. */
        fun of(result: ApiResult<*>): ConnectionState =
            when (result) {
                is ApiResult.Ok -> Connected
                is ApiResult.Failed -> when {
                    result.problem.needsConnect -> NeedsConnect
                    result.problem.isNetworkError -> Unreachable
                    else -> Connected
                }
            }
    }
}

/**
 * アプリ全体で 1 つだけ持つ, ML-Studio の今の様子. 接続した後の画面の全てのタブが同じ値を読む.
 *
 * タブの画面の ViewModel はタブごとに作られるので, タブをまたいで出す値はここに置く.
 * 値は端末に保存しない (アプリを開き直したら問い合わせ直せば分かり, 古い値を表示しないため).
 * [AppContainer][io.github.victor_von_pooh.mlmobile.AppContainer] が 1 つ作り, [StudioClient] が問い合わせのたびに書く.
 *
 * 問い合わせは並んで走り, 終わる順は出した順と限らない (写真の推論は長く待つ). そこで, 問い合わせを始めるときに
 * [begin] で増え続ける番号を取り, 終わったら [record] にその番号を渡す. 今までに反映した番号より新しい結果だけを反映するので,
 * 最後に始めた問い合わせの結果が残る.
 * 遅れて返った古い結果 (時間切れや 401) で, 後から始めて成功した結果を上書きしないため.
 * [reset] は, それまでに配った番号を全て古いものにする (前の接続先への問い合わせの結果を, 後から反映しないため).
 *
 * 番号と値は複数のスレッド (コルーチンの Dispatcher) から触るので, `@Synchronized` で 1 つずつ扱う.
 */
class StudioStatus {
    private val _connection = MutableStateFlow(ConnectionState.Unknown)

    /** 今の接続先との接続の状態. */
    val connection: StateFlow<ConnectionState> = _connection.asStateFlow()

    /** 最後に配った番号. */
    private var issued = 0L

    /** 最後に反映した番号. [reset] では, その時点で配った番号まで進める. */
    private var applied = 0L

    /** 問い合わせを始めるときに呼び, その問い合わせの番号を返す. */
    @Synchronized
    fun begin(): Long = ++issued

    /** [ticket] の番号の問い合わせの結果 [result] を, 今までに反映したものより新しければ記録する. */
    @Synchronized
    fun record(ticket: Long, result: ApiResult<*>) {
        if (ticket <= applied) return
        applied = ticket
        _connection.value = ConnectionState.of(result)
    }

    /**
     * 接続先を消したか替えたか保存し直したときに, まだ問い合わせていない状態に戻す.
     * それまでに始めた問い合わせの結果は, 後から返っても反映しない (前の接続先やトークンの状態を表示しないため).
     */
    @Synchronized
    fun reset() {
        applied = issued
        _connection.value = ConnectionState.Unknown
    }
}
