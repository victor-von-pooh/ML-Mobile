package io.github.victor_von_pooh.mlmobile.ui.largefont

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.victor_von_pooh.mlmobile.data.ApiProblem
import io.github.victor_von_pooh.mlmobile.data.Curve
import io.github.victor_von_pooh.mlmobile.data.CurveSeries
import io.github.victor_von_pooh.mlmobile.data.EpochProgress
import io.github.victor_von_pooh.mlmobile.data.PhotoBundle
import io.github.victor_von_pooh.mlmobile.data.PhotoClass
import io.github.victor_von_pooh.mlmobile.data.PhotoPrediction
import io.github.victor_von_pooh.mlmobile.data.RunningJob
import io.github.victor_von_pooh.mlmobile.data.Snapshot
import io.github.victor_von_pooh.mlmobile.data.TrainingJob
import io.github.victor_von_pooh.mlmobile.ui.common.Loadable
import io.github.victor_von_pooh.mlmobile.ui.common.SnapshotBanner
import io.github.victor_von_pooh.mlmobile.ui.photo.BatchItem
import io.github.victor_von_pooh.mlmobile.ui.photo.BatchOutcome
import io.github.victor_von_pooh.mlmobile.ui.photo.PhotoBatch
import io.github.victor_von_pooh.mlmobile.ui.photo.PhotoContent
import io.github.victor_von_pooh.mlmobile.ui.photo.PhotoSend
import io.github.victor_von_pooh.mlmobile.ui.photo.PrepareFailure
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme
import io.github.victor_von_pooh.mlmobile.ui.training.CurveChart
import io.github.victor_von_pooh.mlmobile.ui.training.CurveCompare
import io.github.victor_von_pooh.mlmobile.ui.training.CurveView
import io.github.victor_von_pooh.mlmobile.ui.training.READOUT_OVERLAY_MAX_FONT_SCALE
import io.github.victor_von_pooh.mlmobile.ui.training.RunningJobsContent
import io.github.victor_von_pooh.mlmobile.ui.training.TICK_LABEL_GAP
import io.github.victor_von_pooh.mlmobile.ui.training.formatValue
import io.github.victor_von_pooh.mlmobile.ui.training.plotBottomFor
import io.github.victor_von_pooh.mlmobile.ui.training.plotLeftFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 文字を最大 (fontScale 2.0) にしたときの, loss の曲線の値の表示と拡大のボタン, 写真をまとめて送る画面, 前に読めた一覧の帯のテスト.
 * 値の表示の位置は, 倍率 1.0, 1.3, 1.31, 2.0 でも確認する.
 */
@RunWith(AndroidJUnit4::class)
class LargeFontCurveBatchBannerTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun showLarge(scale: Float = LARGE_FONT_SCALE, content: @Composable () -> Unit) {
        composeRule.setContent { LargeFont(scale) { MLMobileTheme { content() } } }
    }

    /** 画面の部品を, 実際の画面と同じくスクロールする列の中に置いて描く. */
    private fun showLargeInColumn(scale: Float = LARGE_FONT_SCALE, content: @Composable () -> Unit) = showLarge(scale) {
        Column(Modifier.verticalScroll(rememberScrollState())) { content() }
    }

    // ---- loss の曲線 ----

    private fun series(name: String, base: Double) =
        CurveSeries(name, (1..10).map { listOf(it.toDouble(), base / it) })

    private val fourSeries = Curve(
        series = listOf(
            series("train/loss", 2.0),
            series("valid/loss", 2.4),
            series("train/accuracy", 1.0),
            series("val/accuracy", 1.2),
        ),
    )

    private fun showCurve(
        curve: Curve,
        view: CurveView,
        compare: CurveCompare? = null,
        onViewChange: ((CurveView) -> CurveView) -> Unit = {},
        scale: Float = LARGE_FONT_SCALE,
    ) = showLargeInColumn(scale) {
        CurveChart(curve = curve, view = view, onViewChange = onViewChange, totalEpochs = 10.0, compare = compare)
    }

    @Test
    fun valueReadoutWithFourSeries() {
        var view = CurveView(selected = 5.0)
        showCurve(fourSeries, view, onViewChange = { change -> view = change(view) })

        composeRule.onNodeWithText("エポック 5").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("学習の loss: ", substring = true, useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("val/accuracy: ", substring = true, useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        composeRule.onNode(hasText("閉じる") and hasClickAction()).performScrollTo().assertIsDisplayed()
        composeRule.assertFitsLargeFont()
        composeRule.onNode(hasText("閉じる") and hasClickAction()).performClick()
        assertEquals(null, view.selected)
    }

    /** 値の表示 (文字 "エポック 5" を含む部品) と曲線の絵の, 画面の上からの位置 (px). */
    private class Placement(val readoutTop: Float, val chartTop: Float, val chartBottom: Float)

    private fun readoutPlacement(scale: Float): Placement {
        showCurve(fourSeries, CurveView(selected = 5.0), scale = scale)
        composeRule.waitForIdle()
        val readout = composeRule.onNodeWithText("エポック 5").fetchSemanticsNode()
        val chart = composeRule.onNode(hasContentDescription("loss の曲線のグラフ", substring = true)).fetchSemanticsNode()
        return Placement(readout.boundsInRoot.top, chart.boundsInRoot.top, chart.boundsInRoot.bottom)
    }

    private fun assertOverlaysChart(scale: Float) {
        val p = readoutPlacement(scale)
        assertTrue("倍率 $scale: 値の表示の上端が曲線の上端より下に入っていない", p.readoutTop > p.chartTop)
        assertTrue("倍率 $scale: 値の表示が曲線に重なっていない", p.readoutTop < p.chartBottom)
    }

    private fun assertBelowChart(scale: Float) {
        val p = readoutPlacement(scale)
        assertTrue("倍率 $scale: 値の表示の上端が曲線の下端より下にない", p.readoutTop >= p.chartBottom - 1f)
    }

    @Test
    fun valueReadoutOverlaysChartAtScale1() = assertOverlaysChart(1.0f)

    @Test
    fun valueReadoutOverlaysChartAtOverlayLimit() = assertOverlaysChart(READOUT_OVERLAY_MAX_FONT_SCALE)

    @Test
    fun valueReadoutMovesBelowChartJustOverLimit() = assertBelowChart(READOUT_OVERLAY_MAX_FONT_SCALE + 0.01f)

    @Test
    fun valueReadoutIsBelowChartAtMaxScale() = assertBelowChart(LARGE_FONT_SCALE)

    @Test
    fun valueReadoutWhileComparing() {
        val mine = Curve(series = listOf(series("train/loss", 2.0), series("valid/loss", 2.4)))
        val other = Curve(series = listOf(series("train/loss", 1.8), series("valid/loss", 2.2)))
        showCurve(
            mine,
            CurveView(selected = 5.0),
            compare = CurveCompare(label = "解約の引き止めの学習", otherLabel = "前の学習", other = other),
        )

        composeRule.onNodeWithText("エポック 5").performScrollTo().assertIsDisplayed()
        composeRule.onNode(hasText("閉じる") and hasClickAction()).performScrollTo().assertIsDisplayed()
        composeRule.assertFitsLargeFont()
    }

    @Test
    fun zoomButtonsWhenZoomedIn() {
        showCurve(fourSeries, CurveView(window = 3.0 to 6.0))

        composeRule.onNodeWithText("前のエポックへ").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("後のエポックへ").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("全体を見る").performScrollTo().assertIsDisplayed()
        composeRule.assertFitsLargeFont()
    }

    /**
     * 目盛りの文字はグラフの中に描くので, 実際の幅と高さを測って, 左と下の余白に収まるかを確認する.
     * 縦の目盛りは, 横線の左 [TICK_LABEL_GAP] の位置に右端をそろえて描く. 一番幅が広くなるのは, 指数表記の負の値 (-1.50e-04).
     */
    private fun assertTickLabelsFit(scale: Float) {
        val values = listOf(-1.5e-4, -123456.0, -12.34, 0.553, 0.0)
        assertEquals(listOf("-1.50e-04", "-123456", "-12.34", "0.553", "0"), values.map { formatValue(it) })
        var widestDp = 0f
        var heightDp = 0f
        showLarge(scale) {
            val measurer = rememberTextMeasurer()
            val style = MaterialTheme.typography.labelSmall
            val density = LocalDensity.current
            widestDp = values.maxOf { with(density) { measurer.measure(formatValue(it), style).size.width.toDp().value } }
            heightDp = with(density) { measurer.measure("100.5", style).size.height.toDp().value }
        }
        composeRule.waitForIdle()

        val availableWidth = (plotLeftFor(scale) - TICK_LABEL_GAP).value
        val availableHeight = (plotBottomFor(scale) - TICK_LABEL_GAP).value
        assertTrue(
            "倍率 $scale: 縦の目盛りの文字の幅 ${widestDp}dp が、左の余白から ${TICK_LABEL_GAP.value}dp を除いた幅 ${availableWidth}dp を超えている",
            widestDp <= availableWidth,
        )
        assertTrue(
            "倍率 $scale: 横の目盛りの文字の高さ ${heightDp}dp が、下の余白から ${TICK_LABEL_GAP.value}dp を除いた高さ ${availableHeight}dp を超えている",
            heightDp <= availableHeight,
        )
    }

    @Test
    fun tickLabelsFitInsideChartMargins() = assertTickLabelsFit(LARGE_FONT_SCALE)

    @Test
    fun tickLabelsFitInsideChartMarginsAtScale1() = assertTickLabelsFit(1f)

    // ---- 写真をまとめて送る画面 ----

    private val bundles = listOf(PhotoBundle("b1", "図形の分類", "image", kindName = "画像"))

    private fun done(number: Int, name: String, conclusion: String?) = BatchItem(
        number,
        BatchOutcome.Done(
            PhotoPrediction(id = "r$number", bundle = "図形の分類", classes = listOf(PhotoClass(name, 0.873)), conclusion = conclusion),
            finishedAtMillis = 1_764_549_000_000L,
        ),
        thumbnail = null,
    )

    private fun showBatch(batch: PhotoBatch) = showLarge {
        PhotoContent(
            bundles = Loadable(value = bundles),
            selectedBundle = "b1",
            send = PhotoSend.Batch(batch),
            problemName = "図形の仕分け",
            onRefresh = {}, onOpenConnect = {}, onSelectBundle = {},
            onTakePhoto = {}, onPickPhoto = {}, onResend = {},
        )
    }

    @Test
    fun batchWhileRunning() {
        showBatch(
            PhotoBatch(
                total = 5,
                items = listOf(
                    done(1, "丸のとても長い名前の種類", "丸の可能性が高いです。縁がなめらかで、角がありません"),
                    BatchItem(2, BatchOutcome.Rejected(PrepareFailure.Unreadable), null),
                ),
            ),
        )

        composeRule.onNodeWithText("5 枚中 3 枚目を推論しています…").performScrollTo().assertIsDisplayed()
        composeRule.onNode(hasText("やめる") and hasClickAction()).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("2 枚目: 推論できませんでした。").performScrollTo().assertIsDisplayed()
        composeRule.assertFitsLargeFont()
    }

    @Test
    fun batchWhileWaitingRetry() {
        showBatch(PhotoBatch(total = 5, items = listOf(done(1, "丸", null)), waitingRetry = true))

        composeRule.onNodeWithText("5 枚中 2 枚目: 少し待ってから送り直しています…").performScrollTo().assertIsDisplayed()
        composeRule.assertFitsLargeFont()
    }

    @Test
    fun batchFinishedWithFailures() {
        showBatch(
            PhotoBatch(
                total = 4,
                items = listOf(
                    done(1, "丸", "丸の可能性が高いです"),
                    BatchItem(2, BatchOutcome.Failed(ApiProblem.UnexpectedStatus(413)), null),
                    BatchItem(3, BatchOutcome.Rejected(PrepareFailure.Unreadable), null),
                    done(4, "四角", null),
                ),
                running = false,
            ),
        )

        composeRule.onNodeWithText("写真ごとの結果").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("4 枚目: 四角 87.3%").performScrollTo().assertIsDisplayed()
        composeRule.assertFitsLargeFont()
    }

    @Test
    fun batchStoppedWithUnsentRows() {
        showBatch(
            PhotoBatch(
                total = 5,
                items = listOf(done(1, "丸", null), BatchItem(2, BatchOutcome.Failed(ApiProblem.TooManyFailures), null)),
                running = false,
                stoppedBy = ApiProblem.TooManyFailures,
            ),
        )

        composeRule.onNodeWithText("5 枚目: 送っていません。").performScrollTo().assertIsDisplayed()
        composeRule.assertFitsLargeFont()
    }

    // ---- 前に読めた一覧の帯 ----

    @Test
    fun snapshotBannerAlone() {
        showLargeInColumn { SnapshotBanner(savedAt = "2026-11-30T21:05:00+09:00") }

        composeRule.onNodeWithText("ML-Studio に接続すると更新されます", substring = true).assertIsDisplayed()
        composeRule.assertFitsLargeFont()
    }

    @Test
    fun snapshotBannerWithoutTime() {
        showLargeInColumn { SnapshotBanner(savedAt = "", note = "接続するまで曲線は開けません。") }

        composeRule.onNodeWithText("前に読めた一覧です", substring = true).assertIsDisplayed()
        composeRule.assertFitsLargeFont()
    }

    @Test
    fun runningJobsWithSnapshotBannerAndNote() {
        val running = TrainingJob(
            job = "j1", state = "running", stateName = "実行中", startedAt = "2026-11-30T21:05:00",
            epoch = EpochProgress(3.0, 20.0), elapsedSec = 125.0, remainingSec = 700.0,
        )
        val jobs = listOf(
            RunningJob("p1", "解約の引き止めと顧客の離れ方の分析", running),
            RunningJob("p2", "図形の写真の仕分け", running.copy(job = "j3")),
        )
        showLargeInColumn {
            RunningJobsContent(
                state = Loadable(
                    problem = ApiProblem.Unreachable,
                    snapshot = Snapshot(jobs, "2026-11-30T21:05:00+09:00"),
                ),
                failed = 0,
                nowMs = 0L,
                onOpen = {},
                onRetry = {},
                onOpenConnect = {},
            )
        }

        composeRule.onNodeWithText("接続するまで曲線は開けません。").performScrollTo().assertIsDisplayed()
        // 時刻は端末の時差で変わる (保存した時刻に +09:00 が付いている) ので, 時刻を除いた部分で探す
        composeRule.onNodeWithText("ML-Studio に接続できません。", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("の時点の進捗です。", substring = true).assertIsDisplayed()
        composeRule.assertFitsLargeFont()
    }
}
