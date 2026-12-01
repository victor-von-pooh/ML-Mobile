package io.github.victor_von_pooh.mlmobile.ui.main

import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.performClick

/** 結果の札の「詳細を見る」を, 一覧が出るまで最大 5 秒待ってから押す. */
internal fun ComposeTestRule.clickDetail(title: String) {
    val button = hasContentDescription("詳細を見る: $title")
    waitUntil(5_000) { onAllNodes(button).fetchSemanticsNodes().isNotEmpty() }
    onNode(button).performClick()
}
