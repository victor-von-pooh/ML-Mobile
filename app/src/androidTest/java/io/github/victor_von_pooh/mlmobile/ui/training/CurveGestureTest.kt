package io.github.victor_von_pooh.mlmobile.ui.training

import android.view.View
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.victor_von_pooh.mlmobile.data.Curve
import io.github.victor_von_pooh.mlmobile.data.CurveSeries
import io.github.victor_von_pooh.mlmobile.ui.common.SELECTED_CHIP_ICON_TAG
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 曲線のタッチ操作のテスト. ピンチ, ドラッグ, 縦のスワイプ, ダブルタップ, タップで値を表示する, 縁からのドラッグを確認する.
 *
 * 画面の大きさはエミュレータごとに違うので, タッチの位置は曲線の幅と高さに対する割合で決める.
 * 期待する値は, 横の端にタップするなど, 画面の大きさに関わらず決まるものだけを固定の値で書く.
 */
@RunWith(AndroidJUnit4::class)
class CurveGestureTest {
    @get:Rule
    val composeRule = createComposeRule()

    /** エポック 1 から 21 まで. 学習の loss は 1 / エポック, 検証の loss は 1.2 / エポック. */
    private val curve = Curve(
        series = listOf(
            CurveSeries("train/loss", (1..21).map { listOf(it.toDouble(), 1.0 / it) }),
            CurveSeries("valid/loss", (1..21).map { listOf(it.toDouble(), 1.2 / it) }),
        ),
    )

    private fun chart() = composeRule.onNode(hasContentDescription("loss の曲線のグラフ", substring = true))

    private val windowRegex = Regex("エポック ([0-9.]+) から ([0-9.]+) を見ています。")

    /** 曲線の下の「エポック 〜 から 〜 を見ています」の 2 つの数. */
    private fun window(): Pair<Double, Double> {
        val node = composeRule.onNode(
            SemanticsMatcher("範囲の文") { n ->
                n.config.getOrNull(SemanticsProperties.Text)?.any { windowRegex.matches(it.text) } == true
            },
        ).fetchSemanticsNode()
        val text = node.config[SemanticsProperties.Text].first { windowRegex.matches(it.text) }.text
        val (first, last) = windowRegex.matchEntire(text)!!.destructured
        return first.toDouble() to last.toDouble()
    }

    /** 1 回タップして, ダブルタップを待つ時間 (仮想の時計) を進める. 次のタップが 2 回目と見なされないようにもなる. */
    private fun tapChart(position: androidx.compose.ui.test.TouchInjectionScope.() -> Offset) {
        chart().performTouchInput { click(position()) }
        composeRule.mainClock.advanceTimeBy(1_000)
    }

    private fun showChart() {
        composeRule.setContent { MLMobileTheme { CurveChart(curve) } }
    }

    /** ボタンで 1 回拡大して, 「エポック 6 から 16」(幅 10) の範囲にする. */
    private fun zoomOnce() {
        composeRule.onNodeWithText("拡大する").performClick()
        assertEquals(6.0 to 16.0, window())
    }

    @Test
    fun pinchOutZoomsInAndPinchInZoomsBackOut() {
        showChart()
        assertEquals(1.0 to 21.0, window())
        composeRule.onAllNodesWithText("全体を見る").assertCountEquals(0)

        // 真ん中の少し左右に置いた 2 本の指を, 左右に大きく広げる (ピンチアウト)
        chart().performTouchInput {
            pinch(
                start0 = Offset(width * 0.45f, centerY), end0 = Offset(width * 0.2f, centerY),
                start1 = Offset(width * 0.55f, centerY), end1 = Offset(width * 0.8f, centerY),
            )
        }
        val (first, last) = window()
        // 幅 20 が 6 分の 1 ほど (約 3.3) になる. 広げた位置は真ん中あたりなので, 範囲も真ん中あたりに残る
        assertTrue("範囲が狭まっていない: $first から $last", last - first <= 4.0)
        assertTrue("範囲が真ん中から外れた: $first から $last", first in 7.0..10.0)
        composeRule.onNodeWithText("全体を見る").assertExists()

        // 2 本の指を大きく閉じる (ピンチイン) と, 全体に戻る
        chart().performTouchInput {
            pinch(
                start0 = Offset(width * 0.2f, centerY), end0 = Offset(width * 0.48f, centerY),
                start1 = Offset(width * 0.8f, centerY), end1 = Offset(width * 0.52f, centerY),
            )
        }
        assertEquals(1.0 to 21.0, window())
        composeRule.onAllNodesWithText("全体を見る").assertCountEquals(0)
    }

    @Test
    fun horizontalDragMovesWindowAndStopsAtEdges() {
        showChart()
        zoomOnce()

        // 左へ曲線の幅の 2 割ほど動かすと, 表示している範囲が後ろへ動く. 幅は 10 のまま
        chart().performTouchInput { swipeLeft(startX = width * 0.6f, endX = width * 0.4f) }
        val (first, last) = window()
        assertTrue("後ろへ動いていない: $first", first > 6.0 && first < 11.0)
        assertEquals(10.0, last - first, 0.001)

        // 左へ大きく動かすと, 一番後ろ (エポック 11 から 21) で止まる
        chart().performTouchInput { swipeLeft(startX = width * 0.95f, endX = width * 0.05f) }
        assertEquals(11.0 to 21.0, window())

        // 右へ大きく動かすと, 一番前 (エポック 1 から 11) で止まる
        chart().performTouchInput { swipeRight(startX = width * 0.05f, endX = width * 0.95f) }
        assertEquals(1.0 to 11.0, window())
        // ドラッグでは値の表示は現れない
        composeRule.onAllNodesWithText("閉じる").assertCountEquals(0)
    }

    @Test
    fun verticalSwipeScrollsParentWithoutChangingWindow() {
        val scroll = ScrollState(0)
        composeRule.setContent {
            MLMobileTheme {
                Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
                    CurveChart(curve)
                    // 親が縦に動けるように, 下を十分に長くする
                    Spacer(Modifier.height(3000.dp))
                }
            }
        }
        composeRule.onNodeWithText("拡大する").performScrollTo().performClick()
        assertEquals(6.0 to 16.0, window())
        runBlocking { scroll.scrollTo(0) }
        composeRule.waitForIdle()

        // 曲線の上から縦にスワイプする. 指は少しだけ横にもずれる
        chart().performTouchInput {
            swipe(
                start = Offset(width * 0.5f, height * 0.85f),
                end = Offset(width * 0.52f, height * 0.15f),
            )
        }
        composeRule.waitForIdle()

        val scrolledDown = scroll.value
        assertTrue("縦にスクロールしていない: $scrolledDown", scrolledDown > 0)
        assertEquals(6.0 to 16.0, window())
        composeRule.onAllNodesWithText("閉じる").assertCountEquals(0)

        // 下へスワイプすると上へ戻る (どちらの向きでも曲線の範囲は変わらない).
        // 曲線が画面に残る位置 (少しだけスクロールした位置) に戻してからスワイプする
        val small = scrolledDown / 8
        runBlocking { scroll.scrollTo(small) }
        composeRule.waitForIdle()
        chart().performTouchInput { swipeDown() }
        composeRule.waitForIdle()
        assertTrue("上へ戻っていない: ${scroll.value} (前は $small)", scroll.value < small)
        assertEquals(6.0 to 16.0, window())
    }

    @Test
    fun doubleTapResetsToFullRange() {
        showChart()
        zoomOnce()

        chart().performTouchInput { doubleClick(center) }

        assertEquals(1.0 to 21.0, window())
        composeRule.onAllNodesWithText("全体を見る").assertCountEquals(0)
        // ダブルタップの 1 回目で, 値の表示が開いたままにならない
        composeRule.onAllNodesWithText("閉じる").assertCountEquals(0)
    }

    @Test
    fun zoomButtonsKeepTheirPositionWhileTheRangeChanges() {
        showChart()
        val zoomIn = composeRule.onNodeWithText("拡大する").getBoundsInRoot()
        val zoomOut = composeRule.onNodeWithText("縮小する").getBoundsInRoot()

        composeRule.onNodeWithText("拡大する").performClick()
        assertEquals(6.0 to 16.0, window())
        assertEquals(zoomIn, composeRule.onNodeWithText("拡大する").getBoundsInRoot())
        assertEquals(zoomOut, composeRule.onNodeWithText("縮小する").getBoundsInRoot())

        composeRule.onNodeWithText("後のエポックへ").performClick()
        assertEquals(11.0 to 21.0, window())
        assertEquals(zoomIn, composeRule.onNodeWithText("拡大する").getBoundsInRoot())
        assertEquals(zoomOut, composeRule.onNodeWithText("縮小する").getBoundsInRoot())

        composeRule.onNodeWithText("縮小する").performClick()
        assertEquals(1.0 to 21.0, window())
        assertEquals(zoomIn, composeRule.onNodeWithText("拡大する").getBoundsInRoot())
        assertEquals(zoomOut, composeRule.onNodeWithText("縮小する").getBoundsInRoot())
    }

    @Test
    fun tapShowsValuesOfThatEpochAndTappingAgainOrCloseButtonHidesThem() {
        showChart()

        // 左の端をタップするとエポック 1. 学習の loss は 1 / 1 = 1.00, 検証の loss は 1.2 / 1 = 1.20
        tapChart { Offset(2f, centerY) }
        composeRule.onNodeWithText("エポック 1").assertExistsNow()
        composeRule.onNodeWithText("学習の loss: 1.00").assertExistsNow()
        composeRule.onNodeWithText("検証の loss: 1.20").assertExistsNow()

        // 右の端をタップすると, 値の表示がエポック 21 に切り替わる. 1 / 21 は 0.048, 1.2 / 21 は 0.057
        tapChart { Offset(width - 3f, centerY) }
        composeRule.onNodeWithText("エポック 21").assertExistsNow()
        composeRule.onNodeWithText("学習の loss: 0.048").assertExistsNow()
        composeRule.onNodeWithText("検証の loss: 0.057").assertExistsNow()
        composeRule.onAllNodesWithText("エポック 1").assertCountEquals(0)

        // 横の真ん中をタップすると, エポック 11 の値が表示される. 1 / 11 は 0.091, 1.2 / 11 は 0.109.
        // 横の真ん中は, 目盛りの文字の分を除いた曲線の幅の真ん中
        tapChart {
            val left = plotLeftFor(1f).toPx()
            Offset(left + (width - left - PLOT_RIGHT.toPx()) / 2, centerY)
        }
        composeRule.onNodeWithText("エポック 11").assertExistsNow()
        composeRule.onNodeWithText("学習の loss: 0.091").assertExistsNow()
        composeRule.onNodeWithText("検証の loss: 0.109").assertExistsNow()
        // 値の表示は曲線の右上に現れる
        val chartBounds = chart().fetchSemanticsNode().boundsInRoot
        val closeBounds = composeRule.onNodeWithText("閉じる").fetchSemanticsNode().boundsInRoot
        assertTrue("右上に無い: $closeBounds", closeBounds.right <= chartBounds.right && closeBounds.right > chartBounds.center.x)
        assertTrue("右上に無い: $closeBounds", closeBounds.top >= chartBounds.top && closeBounds.top < chartBounds.center.y)
        chart().performTouchInput { click(Offset(width - 3f, centerY)) }
        composeRule.mainClock.advanceTimeBy(1_000)

        // 同じ位置をもう一度タップすると閉じる
        tapChart { Offset(width - 3f, centerY) }
        composeRule.onAllNodesWithText("閉じる").assertCountEquals(0)

        // 長押しでも表示される. 「閉じる」で消える
        chart().performTouchInput { longClick(Offset(2f, centerY)) }
        composeRule.onNodeWithText("学習の loss: 1.00").assertExistsNow()
        composeRule.onNodeWithText("閉じる").performClick()
        composeRule.onAllNodesWithText("学習の loss: ", substring = true).assertCountEquals(0)
    }

    @Test
    fun hiddenSeriesLoseCheckWithoutStrikethroughAndDisappearFromValueReadout() {
        showChart()
        fun struck(name: String): Boolean {
            // 凡例のボタンの文字の見た目 (取り消し線) は, 文字の描き方の情報から読む
            val node = composeRule.onNode(
                hasTextExactlyForLegend(name),
                useUnmergedTree = true,
            ).fetchSemanticsNode()
            val results = mutableListOf<TextLayoutResult>()
            composeRule.runOnUiThread { node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(results) }
            return results.single().layoutInput.style.textDecoration == TextDecoration.LineThrough
        }
        fun checks() = composeRule.onAllNodes(hasTestTag(SELECTED_CHIP_ICON_TAG), useUnmergedTree = true)
        // 表示中の 2 つのボタンは, どちらもチェックの印を持つ
        checks().assertCountEquals(2)

        // 隠したボタンはチェックの印が消えて枠だけになる. 名前に取り消し線は付けない
        composeRule.onNodeWithText("検証の loss").performClick()
        checks().assertCountEquals(1)
        assertEquals(false, struck("検証の loss"))
        assertEquals(false, struck("学習の loss"))

        // 隠した系列は, 値の表示にも含まれない
        tapChart { Offset(2f, centerY) }
        composeRule.onNodeWithText("学習の loss: 1.00").assertExistsNow()
        composeRule.onAllNodesWithText("検証の loss: ", substring = true).assertCountEquals(0)
    }

    @Test
    fun seriesButtonsSitAboveChart() {
        showChart()
        val chartTop = chart().getBoundsInRoot().top
        for (name in listOf("学習の loss", "検証の loss")) {
            val button = composeRule.onNodeWithText(name).getBoundsInRoot()
            assertTrue("$name のボタンが曲線の上に無い: ${button.bottom} > $chartTop", button.bottom <= chartTop)
        }
    }

    @Test
    fun touchHintFitsOneLineOnPhoneWidth() {
        // Pixel 8 の縦向き (幅 411dp) から, 学習のタブの左右の余白 16dp ずつを引いた幅
        composeRule.setContent { MLMobileTheme { CurveChart(curve, modifier = Modifier.width(379.dp)) } }
        val hint = "ピンチで拡大、ドラッグで移動、タップで値を表示します。"
        val node = composeRule.onNode(hasTextExactlyForLegend(hint), useUnmergedTree = true).fetchSemanticsNode()
        val results = mutableListOf<TextLayoutResult>()
        composeRule.runOnUiThread { node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(results) }
        assertEquals(1, results.single().lineCount)
    }

    @Test
    fun rightEdgeIsExcludedFromSystemBackGestureAndDragFromThereMovesCurve() {
        lateinit var host: View
        composeRule.setContent {
            host = LocalView.current
            MLMobileTheme { CurveChart(curve) }
        }
        composeRule.waitForIdle()

        // 曲線の枠が, 戻るジェスチャーの除外領域として OS に渡されている.
        // 除外できる高さは 1 つの縁につき 200dp までなので, 曲線の高さより低い (真ん中の 200dp)
        val density = host.resources.displayMetrics.density
        val bounds = chart().fetchSemanticsNode().boundsInRoot
        val rects = host.systemGestureExclusionRects
        assertTrue("除外する範囲が渡されていない", rects.isNotEmpty())
        val rect = rects.first()
        assertEquals(bounds.width, rect.width().toFloat(), 2f)
        // 高さは「曲線の高さ」と 200dp の小さい方
        assertEquals(minOf(bounds.height, 200 * density), rect.height().toFloat(), 2f)
        assertEquals(bounds.center.y, (rect.top + rect.bottom) / 2f, 2f)

        // 右の縁から始めた横のドラッグが, 曲線を動かす
        zoomOnce()
        chart().performTouchInput { swipeLeft(startX = width - 1f, endX = width * 0.3f) }
        val (first, last) = window()
        assertTrue("曲線が動いていない: $first", first > 6.0)
        assertEquals(10.0, last - first, 0.001)
    }

    private fun hasTextExactlyForLegend(text: String) = SemanticsMatcher("凡例の文字: $text") { node ->
        node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == text } == true &&
            node.config.getOrNull(SemanticsActions.GetTextLayoutResult) != null
    }

    private fun androidx.compose.ui.test.SemanticsNodeInteraction.assertExistsNow() = also { assertExists() }
}
