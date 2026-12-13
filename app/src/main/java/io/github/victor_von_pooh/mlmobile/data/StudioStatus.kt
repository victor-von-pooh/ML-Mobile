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

    /** 接続先が無い, 形が合わない, トークンが合わない ([needsConnect]). QR コードを読み取り直すまで戻らない. */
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
 */
class StudioStatus {
    private val _connection = MutableStateFlow(ConnectionState.Unknown)

    /** 今の接続先との接続の状態. */
    val connection: StateFlow<ConnectionState> = _connection.asStateFlow()

    /** 問い合わせの結果 [result] を記録する. */
    fun record(result: ApiResult<*>) {
        _connection.value = ConnectionState.of(result)
    }

    /** 接続先を消したか替えたときに, まだ問い合わせていない状態に戻す (前の ML-Studio の状態を表示しないため). */
    fun reset() {
        _connection.value = ConnectionState.Unknown
    }
}
