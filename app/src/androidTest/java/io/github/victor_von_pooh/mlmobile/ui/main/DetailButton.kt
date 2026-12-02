package io.github.victor_von_pooh.mlmobile.ui.main

import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.performClick

/** 非同期で表示されるカードが count 個になるまで, 最大 5 秒待つ. */
internal fun ComposeTestRule.waitUntilCount(matcher: SemanticsMatcher, count: Int = 1) {
    waitUntil(5_000) { onAllNodes(matcher).fetchSemanticsNodes().size == count }
}

/** 結果のカードの「詳細を見る」を, 一覧が表示されるまで最大 5 秒待ってからタップする. */
internal fun ComposeTestRule.clickDetail(title: String) {
    val button = hasContentDescription("詳細を見る: $title")
    waitUntilCount(button)
    onNode(button).performClick()
}
