package io.github.victor_von_pooh.mlmobile

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.ComposeTestRule

/** 画面にある全てのテキスト. 待ちが時間切れになったときに, 失敗した理由が分かるようにするため. */
fun ComposeTestRule.screenTexts(): List<String> =
    onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text))
        .fetchSemanticsNodes()
        .flatMap { node -> node.config[SemanticsProperties.Text].map { it.text } }

/**
 * [condition] が true になるのを [timeoutMillis] まで待つ.
 * 時間切れのときは, [message] と画面のテキストを付けて失敗させる. 負荷で遅れたのか, 画面が想定と違うのかを区別できるようにするため.
 */
fun ComposeTestRule.waitUntilOrReport(message: String, timeoutMillis: Long = 30_000, condition: () -> Boolean) {
    try {
        waitUntil(timeoutMillis, condition)
    } catch (e: ComposeTimeoutException) {
        throw AssertionError("$message. 画面のテキスト: ${screenTexts()}", e)
    }
}
