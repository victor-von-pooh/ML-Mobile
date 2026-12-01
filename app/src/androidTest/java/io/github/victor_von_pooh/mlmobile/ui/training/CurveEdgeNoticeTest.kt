package io.github.victor_von_pooh.mlmobile.ui.training

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.victor_von_pooh.mlmobile.data.Curve
import io.github.victor_von_pooh.mlmobile.data.CurveSeries
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** 曲線の端の知らせ (見えない liveRegion のノード) のテスト. */
@RunWith(AndroidJUnit4::class)
class CurveEdgeNoticeTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val curve = Curve(
        series = listOf(CurveSeries("train/loss", (1..5).map { listOf(it.toDouble(), 1.0 / it) })),
    )

    private fun chart() = composeRule.onNode(hasContentDescription("損失の曲線のグラフ", substring = true))

    private fun act(label: String) {
        val action = chart().fetchSemanticsNode().config[SemanticsActions.CustomActions].first { it.label == label }
        composeRule.runOnUiThread { action.action() }
        composeRule.waitForIdle()
    }

    private fun notice(): String =
        composeRule.onNodeWithTag(EDGE_NOTICE_TAG).fetchSemanticsNode().config[SemanticsProperties.ContentDescription].joinToString("")

    @Test
    fun fillsNoticeAtEdgesAndClearsWhenLeaving() {
        composeRule.setContent { MLMobileTheme { CurveChart(curve) } }
        assertEquals("", notice())

        // 何も選んでいないときの「次」は最初のエポックへ動くだけで, 端の知らせは出ない
        act("次のエポックの値を読む")
        assertEquals("", notice())
        act("前のエポックの値を読む")
        assertEquals("最初のエポックです", notice())
        // 端から離れたら空になる
        act("次のエポックの値を読む")
        assertEquals("", notice())
        // 続けて同じ端に着いても, もう一度入る
        act("前のエポックの値を読む")
        assertEquals("", notice())
        act("前のエポックの値を読む")
        assertEquals("最初のエポックです", notice())
        act("前のエポックの値を読む")
        assertEquals("最初のエポックです", notice())
        repeat(4) { act("次のエポックの値を読む") }
        assertEquals("", notice())
        act("次のエポックの値を読む")
        assertEquals("最後のエポックです", notice())
    }
}
