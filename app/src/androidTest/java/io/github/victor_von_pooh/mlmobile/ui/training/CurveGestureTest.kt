package io.github.victor_von_pooh.mlmobile.ui.training

import android.view.View
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.longClick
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
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 曲線の指の操作のテスト. ピンチ, ドラッグ, 縦に流す, ダブルタップ, タップで値を出す, 縁からのドラッグを確認する.
 *
 * 画面の大きさはエミュレータごとに違うので, 指の位置は曲線の幅と高さに対する割合で決める.
 * 期待する値は, 横の端にタップするなど, 画面の大きさに関わらず決まる物だけを固定の値で書く.
 */
@RunWith(AndroidJUnit4::class)
class CurveGestureTest {
    @get:Rule
    val composeRule = createComposeRule()

    /** エポック 1 から 21 まで. 学習の損失は 1 / エポック, 検証の損失は 1.2 / エポック. */
    private val curve = Curve(
        series = listOf(
            CurveSeries("train/loss", (1..21).map { listOf(it.toDouble(), 1.0 / it) }),
            CurveSeries("valid/loss", (1..21).map { listOf(it.toDouble(), 1.2 / it) }),
        ),
    )

    private fun chart() = composeRule.onNode(hasContentDescription("損失の曲線のグラフ", substring = true))

    private val windowRegex = Regex("エポック ([0-9.]+) から ([0-9.]+) を見ています")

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

        // 真ん中の少し左右に置いた二本の指を, 左右に大きく開く
        chart().performTouchInput {
            pinch(
                start0 = Offset(width * 0.45f, centerY), end0 = Offset(width * 0.2f, centerY),
                start1 = Offset(width * 0.55f, centerY), end1 = Offset(width * 0.8f, centerY),
            )
        }
        val (first, last) = window()
        // 幅 20 が 6 分の 1 ほどになる. 開いた位置は真ん中あたりなので, 範囲も真ん中あたりに残る
        assertTrue("範囲が狭まっていない: $first から $last", last - first <= 6.0)
        assertTrue("範囲が真ん中から外れた: $first から $last", first >= 5.0 && last <= 16.0)
        composeRule.onNodeWithText("全体を見る").assertExists()

        // 二本の指を閉じると, 範囲が広がる
        chart().performTouchInput {
            pinch(
                start0 = Offset(width * 0.2f, centerY), end0 = Offset(width * 0.45f, centerY),
                start1 = Offset(width * 0.8f, centerY), end1 = Offset(width * 0.55f, centerY),
            )
        }
        val (first2, last2) = window()
        assertTrue("範囲が広がっていない: $first2 から $last2", last2 - first2 > last - first)
    }

    @Test
    fun horizontalDragMovesWindowAndStopsAtEdges() {
        showChart()
        zoomOnce()

        // 左へ曲線の幅の 2 割ほど動かすと, 見ている範囲が後ろへ動く. 幅は 10 のまま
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
        // ドラッグでは値の表示は出ない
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
        assertEquals(0, scroll.value)

        // 曲線の上から縦に流す. 指は少しだけ横にもずれる
        chart().performTouchInput {
            swipe(
                start = Offset(width * 0.5f, height * 0.85f),
                end = Offset(width * 0.52f, height * 0.15f),
            )
        }
        composeRule.waitForIdle()

        assertTrue("縦に動いていない: ${scroll.value}", scroll.value > 0)
        assertEquals(6.0 to 16.0, window())
        composeRule.onAllNodesWithText("閉じる").assertCountEquals(0)

        // 下へ流すと戻る (どちらの向きでも曲線の範囲は変わらない)
        chart().performTouchInput { swipeDown() }
        composeRule.waitForIdle()
        assertEquals(6.0 to 16.0, window())
    }

    @Test
    fun doubleTapResetsToFullRange() {
        showChart()
        zoomOnce()

        chart().performTouchInput { doubleClick(center) }

        assertEquals(1.0 to 21.0, window())
        composeRule.onAllNodesWithText("全体を見る").assertCountEquals(0)
        // ダブルタップの 1 回目で, 値の表示が出たままにならない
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

        // 左の端を押すとエポック 1. 学習の損失は 1 / 1 = 1.00, 検証の損失は 1.2 / 1 = 1.20
        tapChart { Offset(2f, centerY) }
        composeRule.onNodeWithText("エポック 1").assertExistsNow()
        composeRule.onNodeWithText("学習の損失: 1.00").assertExistsNow()
        composeRule.onNodeWithText("検証の損失: 1.20").assertExistsNow()

        // 右の端を押すと, 値の表示がエポック 21 に替わる. 1 / 21 は 0.048, 1.2 / 21 は 0.057
        tapChart { Offset(width - 3f, centerY) }
        composeRule.onNodeWithText("エポック 21").assertExistsNow()
        composeRule.onNodeWithText("学習の損失: 0.048").assertExistsNow()
        composeRule.onNodeWithText("検証の損失: 0.057").assertExistsNow()
        composeRule.onAllNodesWithText("エポック 1").assertCountEquals(0)

        // 同じ位置をもう一度押すと閉じる
        tapChart { Offset(width - 3f, centerY) }
        composeRule.onAllNodesWithText("閉じる").assertCountEquals(0)

        // 長押しでも出る. 「閉じる」で消える
        chart().performTouchInput { longClick(Offset(2f, centerY)) }
        composeRule.onNodeWithText("学習の損失: 1.00").assertExistsNow()
        composeRule.onNodeWithText("閉じる").performClick()
        composeRule.onAllNodesWithText("学習の損失: ", substring = true).assertCountEquals(0)
    }

    @Test
    fun hiddenSeriesGetStrikethroughAndDisappearFromValueReadout() {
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
        assertEquals(false, struck("検証の損失"))

        composeRule.onNodeWithText("検証の損失").performClick()
        assertEquals(true, struck("検証の損失"))
        assertEquals(false, struck("学習の損失"))

        // 隠した系列は, 値の表示にも出ない
        tapChart { Offset(2f, centerY) }
        composeRule.onNodeWithText("学習の損失: 1.00").assertExistsNow()
        composeRule.onAllNodesWithText("検証の損失: ", substring = true).assertCountEquals(0)
    }

    @Test
    fun rightEdgeIsExcludedFromSystemBackGestureAndDragFromThereMovesCurve() {
        lateinit var host: View
        composeRule.setContent {
            host = LocalView.current
            MLMobileTheme { CurveChart(curve) }
        }
        composeRule.waitForIdle()

        // 曲線の枠が, 「戻る」の操作から除外する範囲として OS に渡されている.
        // 除外できる高さは 1 つの縁につき 200dp までなので, 曲線の高さより低い (真ん中の 200dp)
        val density = host.resources.displayMetrics.density
        val bounds = chart().fetchSemanticsNode().boundsInRoot
        val rects = host.systemGestureExclusionRects
        assertTrue("除外する範囲が渡されていない", rects.isNotEmpty())
        val rect = rects.first()
        assertEquals(bounds.width, rect.width().toFloat(), 2f)
        assertTrue("除外する高さが 200dp を超えている: ${rect.height() / density}", rect.height() <= 200 * density + 1f)
        assertTrue("除外する高さが無い", rect.height() > 0)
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
