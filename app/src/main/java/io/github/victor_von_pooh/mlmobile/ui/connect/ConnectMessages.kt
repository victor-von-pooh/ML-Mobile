package io.github.victor_von_pooh.mlmobile.ui.connect

import androidx.annotation.StringRes
import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.data.ConnectProblem
import io.github.victor_von_pooh.mlmobile.data.StudioApi

/**
 * 画面に出す文の材料. [id] は strings.xml の文の番号, [args] は文の中の `%1$s` などに入れる値.
 *
 * 文そのものでなく番号を返すのは, 文を引くには Android の Context が要り,
 * この振り分けを JVM の単体テストで確かめられるようにするため.
 */
data class Message(@param:StringRes val id: Int, val args: List<Any> = emptyList())

/**
 * つながらなかった理由 [problem] を, 画面に出す文 (何が起きたか + 何をするか) に振り分ける.
 *
 * `when` は [ConnectProblem] の仲間を全て書かないとコンパイルが通らないので,
 * 理由を足したときに文を書き忘れない.
 */
fun problemMessage(problem: ConnectProblem): Message =
    when (problem) {
        ConnectProblem.NotConnectLink -> Message(R.string.problem_not_connect_link)
        is ConnectProblem.UnsupportedLinkVersion ->
            Message(R.string.problem_unsupported_link_version, listOf(problem.version.ifEmpty { "-" }))
        ConnectProblem.BrokenLink -> Message(R.string.problem_broken_link)
        is ConnectProblem.NotTailscaleAddress ->
            Message(R.string.problem_not_tailscale_address, listOf(problem.url))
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
        is ConnectProblem.UnexpectedStatus ->
            Message(R.string.problem_unexpected_status, listOf(problem.status))
        ConnectProblem.UnreadableBody -> Message(R.string.problem_unreadable_body)
    }

/**
 * 「もう一度つなぐ」を出すか.
 *
 * QR コードの中身が合わないときとトークンが合わないときは, 同じ物で試し直しても同じ結果になるので出さない.
 */
fun canRetry(problem: ConnectProblem): Boolean =
    when (problem) {
        ConnectProblem.NotConnectLink,
        is ConnectProblem.UnsupportedLinkVersion,
        ConnectProblem.BrokenLink,
        is ConnectProblem.NotTailscaleAddress,
        ConnectProblem.Unauthorized,
        -> false
        else -> true
    }
