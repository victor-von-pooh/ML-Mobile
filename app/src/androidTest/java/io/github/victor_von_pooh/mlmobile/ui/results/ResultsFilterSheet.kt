package io.github.victor_von_pooh.mlmobile.ui.results

import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.performClick

/** 絞り込みのシートが開いているか. シートは別のウィンドウに出るが, 画面のテストは全てのウィンドウから部品を探す. */
private fun ComposeTestRule.filterSheetOpen(): Boolean =
    onAllNodes(hasTestTag(FILTER_SHEET_TAG)).fetchSemanticsNodes().isNotEmpty()

/** 結果の一覧の帯の「絞り込み」をタップして, チップの並んだシートを開く. 開いていれば何もしない. */
fun ComposeTestRule.openResultsFilter() {
    if (filterSheetOpen()) return
    onNode(hasText("絞り込み") and hasClickAction()).performClick()
    waitUntil(5_000) { filterSheetOpen() }
}

/**
 * シートの「閉じる」をタップして, 絞り込みのシートを閉じる. 閉じていれば何もしない
 * (広い幅で右の詳細が一覧から隠れたときは, 一覧の画面が作り直されてシートも閉じるため).
 */
fun ComposeTestRule.closeResultsFilter() {
    waitForIdle()
    if (!filterSheetOpen()) return
    onNode(hasText("閉じる") and hasClickAction() and hasAnyAncestor(hasTestTag(FILTER_SHEET_TAG))).performClick()
    waitUntil(5_000) { !filterSheetOpen() }
}
