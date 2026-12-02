package io.github.victor_von_pooh.mlmobile.ui.training

import io.github.victor_von_pooh.mlmobile.data.CurveSeries
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 曲線の見え方 (拡大の範囲, 系列の表示, 値を読むエポック) の計算の単体テスト. */
class CurveViewTest {
    private val full = 1.0 to 21.0
    private val names = listOf("train/loss", "valid/loss")

    private fun series(name: String, vararg values: Double) =
        CurveSeries(name, values.mapIndexed { i, v -> listOf(i + 1.0, v) })

    @Test
    fun cannotHideTheLastShownSeries() {
        val one = CurveView().toggled("train/loss", names)
        assertEquals(setOf("train/loss"), one.hidden)
        // 2 つ目を隠す操作は無視する
        assertEquals(one, one.toggled("valid/loss", names))
        // 隠した系列はもう一度タップすると戻る
        assertTrue(one.toggled("train/loss", names).hidden.isEmpty())
    }

    @Test
    fun visibleSeriesKeepsOrderAndFallsBackToAll() {
        val a = series("a", 1.0)
        val b = series("b", 2.0)
        assertEquals(listOf(b), visibleSeries(listOf(a, b), setOf("a")))
        assertEquals(listOf(a, b), visibleSeries(listOf(a, b), setOf("a", "b")))
    }

    @Test
    fun zoomKeepsFocusAndStaysInsideFull() {
        val view = CurveView().zoomed(2.0, focus = 11.0, full = full)
        assertEquals(6.0 to 16.0, view.window)
        assertFalse(view.follow)
        // 端でさらに拡大しても範囲の外へはみ出さない
        val edge = CurveView().zoomed(4.0, focus = 1.0, full = full)
        assertEquals(1.0 to 6.0, edge.window)
        // 右端を中心にすると右端に付く
        val right = CurveView().zoomed(4.0, focus = 21.0, full = full)
        assertEquals(16.0 to 21.0, right.window)
        assertTrue(right.follow)
    }

    @Test
    fun zoomHasMinimumSpanAndZoomOutReturnsToFull() {
        var view = CurveView()
        repeat(10) { view = view.zoomed(2.0, 11.0, full) }
        val window = view.effectiveWindow(full)
        assertEquals(2.0, window.second - window.first, 1e-9)
        assertFalse(view.canZoomIn(full))
        repeat(10) { view = view.zoomed(0.5, 11.0, full) }
        assertNull(view.window)
        assertFalse(view.follow)
    }

    @Test
    fun panIsClampedAndIgnoredWhenNotZoomed() {
        assertEquals(CurveView(), CurveView().panned(5.0, full))
        val zoomed = CurveView().zoomed(2.0, 11.0, full)
        assertEquals(1.0 to 11.0, zoomed.panned(-100.0, full).window)
        val right = zoomed.panned(100.0, full)
        assertEquals(11.0 to 21.0, right.window)
        assertTrue(right.follow)
        assertFalse(zoomed.panned(1.0, full).follow)
    }

    @Test
    fun windowFollowsRightEdgeWhenEpochsGrow() {
        val atEnd = CurveView(window = 11.0 to 21.0, follow = true)
        assertEquals(21.0 to 31.0, atEnd.effectiveWindow(1.0 to 31.0))
        // 途中を見ていれば動かない
        val middle = CurveView(window = 6.0 to 16.0, follow = false)
        assertEquals(6.0 to 16.0, middle.effectiveWindow(1.0 to 31.0))
        // 拡大していなければ全体
        assertEquals(1.0 to 31.0, CurveView().effectiveWindow(1.0 to 31.0))
    }

    @Test
    fun resetClearsWindowAndSelection() {
        val view = CurveView(hidden = setOf("a"), window = 3.0 to 8.0, follow = true, selected = 4.0).reset()
        assertEquals(CurveView(hidden = setOf("a")), view)
    }

    @Test
    fun valueRangeFollowsVisibleWindow() {
        val line = series("a", 10.0, 9.0, 8.0, 1.0, 0.5)
        // 全体では 0.5 から 10
        assertEquals(0.5 to 10.0, valueRange(listOf(line), 1.0 to 5.0))
        // 終わりの 4 から 5 だけなら 0.5 から 1
        assertEquals(0.5 to 1.0, valueRange(listOf(line), 4.0 to 5.0))
        // 点と点の間だけなら, 両端での線の高さから決まる
        val between = valueRange(listOf(line), 3.5 to 3.75)
        assertEquals(8.0 - 7.0 * 0.75, between.first, 1e-9)
        assertEquals(8.0 - 7.0 * 0.5, between.second, 1e-9)
    }

    @Test
    fun valueAtInterpolatesAndRejectsOutside() {
        val points = series("a", 0.0, 10.0).pairs
        assertEquals(5.0, valueAt(points, 1.5)!!, 1e-9)
        assertEquals(10.0, valueAt(points, 2.0)!!, 1e-9)
        assertNull(valueAt(points, 0.5))
        assertNull(valueAt(emptyList(), 1.0))
    }

    @Test
    fun readsNearestEpochOfShownSeries() {
        val a = series("a", 1.0, 2.0, 3.0)
        val b = CurveSeries("b", listOf(listOf(2.0, 5.0), listOf(3.0, 6.0)))
        val all = 0.0 to 10.0
        assertEquals(2.0, nearestEpoch(listOf(a, b), 2.2, all))
        assertEquals(1.0, nearestEpoch(listOf(a, b), -4.0, all))
        // 同じ近さなら小さい方
        assertEquals(1.0, nearestEpoch(listOf(a), 1.5, all))
        assertNull(nearestEpoch(emptyList(), 1.0, all))
        assertEquals(listOf("a" to 1.0, "b" to null), valuesAt(listOf(a, b), 1.0))
        assertEquals(listOf("a" to 2.0, "b" to 5.0), valuesAt(listOf(a, b), 2.0))
    }

    @Test
    fun nearestEpochIgnoresPointsOutsideWindow() {
        // 点のエポックは 1 から 4
        val a = series("a", 1.0, 2.0, 3.0, 8.0)
        // 範囲の外のエポック 4 は, 指に近くても選ばない
        assertEquals(3.0, nearestEpoch(listOf(a), 7.0, 2.5 to 3.5))
        // 範囲の中に点が無ければ null
        assertNull(nearestEpoch(listOf(a), 5.0, 4.5 to 7.0))
    }

    @Test
    fun detectsEdgeWhenCannotMove() {
        val a = series("a", 1.0, 2.0, 3.0)
        val window = 1.0 to 3.0
        assertTrue(isAtEdge(listOf(a), window, 1.0, -1))
        assertTrue(isAtEdge(listOf(a), window, 3.0, 1))
        assertFalse(isAtEdge(listOf(a), window, 2.0, -1))
        assertFalse(isAtEdge(listOf(a), window, 1.0, 1))
        // 何も選んでいないときは端ではない
        assertFalse(isAtEdge(listOf(a), window, null, -1))
    }

    @Test
    fun dashPhaseAlignsToAnchor() {
        assertEquals(0f, dashPhase(0f, 16f), 1e-6f)
        assertEquals(4f, dashPhase(20f, 16f), 1e-6f)
        // 始点が基準より左にあるときも, 基準で並びが 0 から始まる
        assertEquals(12f, dashPhase(-4f, 16f), 1e-6f)
        assertEquals(0f, dashPhase(5f, 0f), 1e-6f)
    }

    @Test
    fun normalizedShowsAllWhenEverySeriesIsHidden() {
        val view = CurveView(hidden = setOf("a", "b"))
        assertTrue(view.normalized(listOf("a", "b")).hidden.isEmpty())
        // 一部だけなら, そのまま
        assertEquals(setOf("a"), CurveView(hidden = setOf("a")).normalized(listOf("a", "b")).hidden)
    }

    @Test
    fun selectionOutsideWindowIsClosed() {
        val view = CurveView(selected = 3.0)
        assertEquals(3.0, view.selectedIn(1.0 to 5.0))
        assertNull(view.selectedIn(4.0 to 8.0))
    }

    @Test
    fun zoomOnlyWhenThereIsRoomToZoom() {
        assertFalse(canZoom(1.0 to 3.0))
        assertTrue(canZoom(1.0 to 4.0))
    }

    @Test
    fun adjacentEpochMovesWithinWindow() {
        val a = series("a", 1.0, 2.0, 3.0, 4.0, 5.0)
        val window = 2.0 to 4.0
        assertEquals(2.0, adjacentEpoch(listOf(a), window, null, 1))
        assertEquals(4.0, adjacentEpoch(listOf(a), window, null, -1))
        assertEquals(3.0, adjacentEpoch(listOf(a), window, 2.0, 1))
        assertEquals(3.0, adjacentEpoch(listOf(a), window, 4.0, -1))
        // 端を越えるときは端のまま
        assertEquals(4.0, adjacentEpoch(listOf(a), window, 4.0, 1))
        assertEquals(2.0, adjacentEpoch(listOf(a), window, 2.0, -1))
        assertNull(adjacentEpoch(emptyList(), window, null, 1))
    }

    @Test
    fun sliceKeepsOnlyPointsNearWindow() {
        val epochs = (1..10).map { it.toDouble() }
        assertEquals(listOf(3.0, 4.0, 5.0, 6.0, 7.0), sliceForWindow(epochs, 4.0 to 6.0) { it })
        // 端では範囲の外へはみ出さない
        assertEquals(listOf(1.0, 2.0, 3.0), sliceForWindow(epochs, 1.0 to 2.0) { it })
        // 範囲の中に点が無ければ, またぐ 2 点
        assertEquals(listOf(4.0, 5.0), sliceForWindow(epochs, 4.2 to 4.8) { it })
        // 全部が範囲の左か右にあるとき
        assertEquals(listOf(10.0), sliceForWindow(epochs, 20.0 to 30.0) { it })
        assertEquals(listOf(1.0), sliceForWindow(epochs, -5.0 to 0.0) { it })
    }
}
