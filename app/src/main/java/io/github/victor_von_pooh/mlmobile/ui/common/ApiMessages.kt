package io.github.victor_von_pooh.mlmobile.ui.common

import androidx.annotation.StringRes
import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.data.ApiProblem

/**
 * 画面に表示する文の材料. [id] は strings.xml の文の番号, [args] は文の中の `%1$s` などに入れる値.
 *
 * 文そのものでなく番号を返すのは, 文を取得するには Android の Context が必要で,
 * この振り分けを JVM の単体テストで確認できるようにするため.
 */
data class Message(@param:StringRes val id: Int, val args: List<Any> = emptyList())

/**
 * ML-Studio が返す名前 [name] の文. 名前はアプリに書き写さず, ML-Studio から受け取って出す
 * (ML-Studio の画面や段階と同じものを同じ名前で読めるようにするため).
 * 名前を返さない古い ML-Studio には, 値 [value] をそのまま出す. どちらも無ければ [fallback] の文にする.
 */
fun studioName(name: String?, value: String?, @StringRes fallback: Int): Message {
    val text = name?.takeUnless { it.isBlank() } ?: value?.takeUnless { it.isBlank() }
    return if (text != null) Message(R.string.value_text, listOf(text)) else Message(fallback)
}

/** 文にする. 引数に [Message] があれば, それも文にしてから差し込む (「(ほか N 件)」を添えた文のため). ウィジェットとタイルが使う. */
fun Message.resolve(context: android.content.Context): String {
    val resolved = args.map { if (it is Message) it.resolve(context) else it }
    // 「(ほか N 件)」を添える文は, 文の「。」の前に括弧を置く
    if (id == R.string.widget_with_others) return context.formatWithNote(id, *resolved.toTypedArray())
    return context.getString(id, *resolved.toTypedArray())
}

/**
 * 先頭の引数が文のとき, その後ろに括弧を添える文 [id] を作る. 引数の末尾の「。」を外して差し込み,
 * あれば結果の末尾に戻す (「問題を選んでいません (古い)。」にし, 「。 (古い)」にしないため).
 */
fun android.content.Context.formatWithNote(id: Int, vararg args: Any): String {
    val first = args.first().toString()
    val rest = args.drop(1).toTypedArray()
    val text = getString(id, first.removeSuffix("。"), *rest)
    return if (first.endsWith("。")) "$text。" else text
}

/**
 * ML-Studio への問い合わせが失敗した理由 [problem] を, 画面に表示する文 (何が起きたか + 何をするか) に振り分ける.
 *
 * 接続後の全ての画面がこの 1 つを使う (同じ失敗を画面ごとに違う言い方で表示しないため).
 * ML-Studio との接続の画面と同じ失敗は, 同じ文を使う.
 */
fun apiProblemMessage(problem: ApiProblem): Message =
    when (problem) {
        ApiProblem.NoConnection -> Message(R.string.api_problem_no_connection)
        is ApiProblem.BadConnection -> Message(R.string.api_problem_bad_connection)
        ApiProblem.Unauthorized -> Message(R.string.api_problem_unauthorized)
        // 429 は ML-Studio との接続の画面と同じ文 (ML-Studio も 429 の文を 1 つにしている)
        ApiProblem.TooManyFailures -> Message(R.string.problem_too_many_failures)
        ApiProblem.Unreachable, ApiProblem.LostAfterSending, ApiProblem.TimedOut -> Message(R.string.problem_unreachable)
        ApiProblem.NotFound -> Message(R.string.api_problem_not_found)
        // 番号は画面に表示しない (一般のアプリは番号を表示しないため). 番号と文の対応は docs/DESIGN.md の表にある
        is ApiProblem.ServerError -> Message(R.string.api_problem_server_error)
        is ApiProblem.UnexpectedStatus -> Message(R.string.problem_unexpected_status)
        ApiProblem.UnreadableBody -> Message(R.string.problem_unreadable_body)
    }
