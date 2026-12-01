package io.github.victor_von_pooh.mlmobile.ui.connect

import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.data.ConnectProblem
import io.github.victor_von_pooh.mlmobile.data.ConnectionStore
import io.github.victor_von_pooh.mlmobile.data.StudioApi
import io.github.victor_von_pooh.mlmobile.ui.common.Message

/**
 * つながらなかった理由 [problem] を, 画面に出す文 (何が起きたか + 何をするか) に振り分ける.
 *
 * `when` は [ConnectProblem] の仲間を全て書かないとコンパイルが通らないので,
 * 理由を足したときに文を書き忘れない.
 */
fun problemMessage(problem: ConnectProblem): Message =
    when (problem) {
        ConnectProblem.NotConnectLink -> Message(R.string.problem_not_connect_link)
        ConnectProblem.OldLink -> Message(R.string.problem_old_link)
        is ConnectProblem.UnsupportedLinkVersion ->
            Message(R.string.problem_unsupported_link_version, listOf(problem.version.ifEmpty { "-" }))
        ConnectProblem.BrokenLink -> Message(R.string.problem_broken_link)
        is ConnectProblem.NotTailscaleAddress ->
            Message(R.string.problem_not_tailscale_address, listOf(displayable(problem.url)))
        ConnectProblem.CodeRejected -> Message(R.string.problem_code_rejected)
        ConnectProblem.CodeTooLarge -> Message(R.string.problem_code_too_large)
        ConnectProblem.PairInterrupted -> Message(R.string.problem_pair_interrupted)
        ConnectProblem.Unauthorized -> Message(R.string.problem_unauthorized)
        ConnectProblem.TooManyFailures -> Message(R.string.problem_too_many_failures)
        ConnectProblem.Unreachable -> Message(R.string.problem_unreachable)
        ConnectProblem.NoMobileApi -> Message(R.string.problem_no_mobile_api)
        is ConnectProblem.UnsupportedApiVersion ->
            Message(
                R.string.problem_unsupported_api_version,
                listOf(
                    problem.versions.joinToString(", ").ifEmpty { "-" },
                    StudioApi.API_VERSION,
                ),
            )
        // 番号は画面に出さない (一般のアプリは番号を出さないため). 番号と文の対応は docs/DESIGN.md の表にある
        is ConnectProblem.UnexpectedStatus -> Message(R.string.problem_unexpected_status)
        ConnectProblem.UnreadableBody -> Message(R.string.problem_unreadable_body)
        ConnectProblem.SavedTokenUnreadable -> Message(R.string.problem_saved_token_unreadable)
        ConnectProblem.SavedTokenTemporarilyUnreadable -> Message(R.string.problem_saved_token_temporarily_unreadable)
        ConnectProblem.StudioLimit -> Message(R.string.problem_studio_limit, listOf(ConnectionStore.MAX_STUDIOS))
        ConnectProblem.CannotSaveToken -> Message(R.string.problem_cannot_save_token)
    }

/** 画面に出す断った宛先の長さの上限. */
const val MAX_SHOWN_URL_LENGTH = 80

/**
 * 断った宛先 [url] を画面に出せる形にする.
 *
 * QR コードの中身は誰でも作れるので, 制御文字 (改行や文字の向きを変える印など) を外し,
 * 長い物は切り詰めて末尾に「…」を付ける (画面を崩したり, 別の文に見せかけたりさせないため).
 */
fun displayable(url: String): String {
    // Cc は制御文字, Cf は見えない書式の文字 (文字の向きを変える印など)
    val visible = url.filterNot {
        Character.getType(it) == Character.CONTROL.toInt() || Character.getType(it) == Character.FORMAT.toInt()
    }
    return if (visible.length > MAX_SHOWN_URL_LENGTH) visible.take(MAX_SHOWN_URL_LENGTH) + "…" else visible
}

/**
 * 「もう一度つなぐ」を出すか.
 *
 * QR コードの中身が合わないとき, 接続コードが使えないとき, トークンが合わないときは,
 * 同じ物で試し直しても同じ結果になるので出さない (QR コードを出し直して読み直す).
 */
fun canRetry(problem: ConnectProblem): Boolean =
    when (problem) {
        ConnectProblem.NotConnectLink,
        ConnectProblem.OldLink,
        is ConnectProblem.UnsupportedLinkVersion,
        ConnectProblem.BrokenLink,
        is ConnectProblem.NotTailscaleAddress,
        ConnectProblem.CodeRejected,
        ConnectProblem.CodeTooLarge,
        ConnectProblem.PairInterrupted,
        // 件数が減るまで同じ結果になる. 設定で不要な ML-Studio を消してから読み直す
        ConnectProblem.StudioLimit,
        ConnectProblem.Unauthorized,
        // 覚えた物は消えたので, 試し直さず QR コードを読み直す
        ConnectProblem.SavedTokenUnreadable,
        // 覚えた物は残っている. アプリを開き直せば読めるので, ここで試し直しても変わらない
        ConnectProblem.SavedTokenTemporarilyUnreadable,
        -> false
        else -> true
    }
