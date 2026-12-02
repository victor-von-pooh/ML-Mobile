package io.github.victor_von_pooh.mlmobile.ui.connect

import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.data.ConnectProblem
import io.github.victor_von_pooh.mlmobile.data.ConnectionStore
import io.github.victor_von_pooh.mlmobile.data.StudioApi
import io.github.victor_von_pooh.mlmobile.ui.common.Message

/**
 * 接続できなかった理由 [problem] を, 画面に表示する文 (何が起きたか + 何をするか) に振り分ける.
 *
 * `when` は [ConnectProblem] のサブクラスを全て書かないとコンパイルできないので,
 * 理由を追加したときに文を書き忘れない.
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
        // 番号は画面に表示しない (一般のアプリは番号を表示しないため). 番号と文の対応は docs/DESIGN.md の表にある
        is ConnectProblem.UnexpectedStatus -> Message(R.string.problem_unexpected_status)
        ConnectProblem.UnreadableBody -> Message(R.string.problem_unreadable_body)
        ConnectProblem.SavedTokenUnreadable -> Message(R.string.problem_saved_token_unreadable)
        ConnectProblem.SavedTokenTemporarilyUnreadable -> Message(R.string.problem_saved_token_temporarily_unreadable)
        ConnectProblem.StudioLimit -> Message(R.string.problem_studio_limit, listOf(ConnectionStore.MAX_STUDIOS))
        ConnectProblem.CannotSaveToken -> Message(R.string.problem_cannot_save_token)
    }

/** 画面に表示する, 断った宛先の長さの上限. */
const val MAX_SHOWN_URL_LENGTH = 80

/**
 * 断った宛先 [url] を画面に表示できる形にする.
 *
 * QR コードの中身は誰でも作れるので, 制御文字 (改行や文字の向きを変えるマークなど) を外し,
 * 長いものは切り詰めて末尾に「…」を付ける (画面を崩したり, 別の文に見せかけたりさせないため).
 */
fun displayable(url: String): String {
    // Cc は制御文字, Cf は見えない書式の文字 (文字の向きを変えるマークなど)
    val visible = url.filterNot {
        Character.getType(it) == Character.CONTROL.toInt() || Character.getType(it) == Character.FORMAT.toInt()
    }
    return if (visible.length > MAX_SHOWN_URL_LENGTH) visible.take(MAX_SHOWN_URL_LENGTH) + "…" else visible
}

/**
 * 「もう一度接続する」を表示するか.
 *
 * QR コードの中身が合わないとき, 接続コードが使えないとき, トークンが合わないときは,
 * 同じデータで試し直しても同じ結果になるので表示しない (QR コードを表示し直して, もう一度読み取る).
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
        // 件数が減るまで同じ結果になる. 設定で不要な ML-Studio を消してから再読み込みする
        ConnectProblem.StudioLimit,
        ConnectProblem.Unauthorized,
        // 保存したデータは消えたので, 試し直さず QR コードをもう一度読み取る
        ConnectProblem.SavedTokenUnreadable,
        // 保存したデータは残っている. アプリを開き直せば読めるので, ここで試し直しても変わらない
        ConnectProblem.SavedTokenTemporarilyUnreadable,
        -> false
        else -> true
    }
