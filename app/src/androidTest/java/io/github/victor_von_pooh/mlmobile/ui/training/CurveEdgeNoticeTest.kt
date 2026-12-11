package io.github.victor_von_pooh.mlmobile.ui.training

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.victor_von_pooh.mlmobile.data.Curve
import io.github.victor_von_pooh.mlmobile.data.CurveSeries
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** 曲線の端のアナウンス (見えない liveRegion のノード) のテスト. 時間は仮想で進める. */
@RunWith(AndroidJUnit4::class)
class CurveEdgeNoticeTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val curve = Curve(
        series = listOf(CurveSeries("train/loss", (1..5).map { listOf(it.toDouble(), 1.0 / it) })),
    )

    private fun act(label: String) {
        val chart = composeRule.onNode(hasContentDescription("loss の曲線のグラフ", substring = true))
        val action = chart.fetchSemanticsNode().config[SemanticsActions.CustomActions].first { it.label == label }
        composeRule.runOnUiThread { action.action() }
        // 操作の直後の 1 フレームだけ進める. 空にする処理はここで走り, 文を入れ直すのは待ちの後になる
        composeRule.mainClock.advanceTimeByFrame()
    }

    /** ノードの文. 文が無い (空の) ときは null. */
    private fun notice(): String? =
        composeRule.onNodeWithTag(EDGE_NOTICE_TAG).fetchSemanticsNode().config
            .getOrNull(SemanticsProperties.ContentDescription)?.joinToString("")

    private fun waitForNotice() = composeRule.mainClock.advanceTimeBy(EDGE_NOTICE_GAP_MS + 50)

    @Test
    fun fillsNoticeAfterEmptyingAtEdgesAndClearsWhenLeaving() {
        composeRule.setContent { MLMobileTheme { CurveChart(curve) } }
        composeRule.mainClock.autoAdvance = false
        assertNull(notice())

        // 何も選んでいないときの「次」は最初のエポックへ動くだけで, 端のアナウンスは読まれない
        act("次のエポックの値を読む")
        waitForNotice()
        assertNull(notice())

        // 端に着いた直後は空で, 待った後に文が入る
        act("前のエポックの値を読む")
        assertNull(notice())
        waitForNotice()
        assertEquals("最初のエポックです。", notice())

        // 続けて同じ端に着いたときも, いったん空になってから入れ直される
        act("前のエポックの値を読む")
        assertNull(notice())
        waitForNotice()
        assertEquals("最初のエポックです。", notice())

        // 端から離れたら空になる
        act("次のエポックの値を読む")
        waitForNotice()
        assertNull(notice())
        // 離れた後に同じエポックへ戻っても, 古いアナウンスは入らない
        act("前のエポックの値を読む")
        waitForNotice()
        assertNull(notice())

        repeat(4) { act("次のエポックの値を読む") }
        waitForNotice()
        assertNull(notice())
        act("次のエポックの値を読む")
        assertNull(notice())
        waitForNotice()
        assertEquals("最後のエポックです。", notice())
    }
}
