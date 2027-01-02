package io.github.victor_von_pooh.mlmobile.ui.screenshot

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.victor_von_pooh.mlmobile.data.ApiProblem
import io.github.victor_von_pooh.mlmobile.data.Curve
import io.github.victor_von_pooh.mlmobile.data.CurveSeries
import io.github.victor_von_pooh.mlmobile.data.EpochProgress
import io.github.victor_von_pooh.mlmobile.data.ItemCount
import io.github.victor_von_pooh.mlmobile.data.RunningJob
import io.github.victor_von_pooh.mlmobile.data.Snapshot
import io.github.victor_von_pooh.mlmobile.data.TrainingJob
import io.github.victor_von_pooh.mlmobile.ui.common.Loadable
import io.github.victor_von_pooh.mlmobile.ui.notification.NotificationPrompt
import io.github.victor_von_pooh.mlmobile.ui.notification.NotificationPromptCard
import io.github.victor_von_pooh.mlmobile.ui.training.CurveChart
import io.github.victor_von_pooh.mlmobile.ui.training.RunningJobsContent
import io.github.victor_von_pooh.mlmobile.ui.training.StopState
import io.github.victor_von_pooh.mlmobile.ui.training.TrainingContent
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 学習のタブの画面を, 明るい表示と暗い表示で撮影するテスト. 次の 6 つを撮る.
 *
 * - 実行中, 終了処理中, 完了 (早期終了) のジョブのカード (DEVICE_CHECK から外した, カードの暗い表示の確認)
 * - 中断と失敗のジョブのカード (画面の高さに収めるため, 上と分けて撮る)
 * - 件数で数える学習 (グループ分けなど) の, 実行中と完了のジョブのカード
 * - 曲線の値の表示 (同じく外した, 値の表示の暗い表示の確認)
 * - 接続できないときの帯 (同じく外した, 帯の暗い表示の確認)
 * - 通知の案内の「許可する」(緑の次に押すボタン) と, 完了のジョブのカード (緑の状態のチップ) が並ぶ所. ボタンと状態の印が紛れないかの確認
 *
 * 経過時間は取得した時刻と今の時刻を同じ値 (0) に固定して, 一覧にある経過秒数のまま表示する.
 * 開始時刻はタイムゾーンを付けない文字列を渡す.
 * 撮影の設定と画像の置き場は `ProblemsScreenshotTest` と同じ. データは `TrainingScreenTest` と同じ形のダミーを渡す.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = Screenshots.QUALIFIERS)
class TrainingScreenshotTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val jobs = listOf(
        TrainingJob(
            job = "j4", state = "running", stateName = "実行中", startedAt = "2026-11-30T21:05:00",
            // 残りは 12 エポックに 725 秒の速さで 8 エポック分 (実際に近い値). 早期終了を使うので「長くて 8 分ほど」と出る
            epoch = EpochProgress(12.0, 20.0), elapsedSec = 725.0, remainingSec = 483.0,
            mayStopEarlyJson = JsonPrimitive(true),
            warning = "loss_stalled",
        ),
        // 5 エポックごとに検証する学習の, 最初の検証の前. 残り時間がいつ出るかの見え方を撮る
        TrainingJob(
            job = "j3", state = "running", stateName = "実行中", startedAt = "2026-11-30T20:40:00",
            epoch = EpochProgress(3.0, 20.0), elapsedSec = 190.0, remainingAfterJson = JsonPrimitive("valid"),
        ),
        // 早期終了で止まった学習. 状態の横の「早期終了」と短い文の見え方を撮る
        TrainingJob(
            job = "j2", state = "completed", stateName = "完了", startedAt = "2026-11-30T19:00:00", finishedAt = "2026-11-30T19:35:00",
            epoch = EpochProgress(25.0, 50.0), elapsedSec = 2100.0,
            earlyStopJson = Json.parseToJsonElement(
                """{"epoch": 25, "best_epoch": 15, "monitor": "valid/loss", "mode": "min"}""",
            ),
        ),
    )

    /** 終わり方が違う 2 つのジョブ. 上のカードと同じ画面には収まらないので, 別の画面で撮る. */
    private val ended = listOf(
        TrainingJob(
            job = "j1", state = "stopped", stateName = "中断", startedAt = "2026-11-30T18:00:00", finishedAt = "2026-11-30T18:12:00",
            epoch = EpochProgress(4.0, 10.0), elapsedSec = 720.0,
        ),
        TrainingJob(
            job = "j0", state = "failed", stateName = "失敗", startedAt = "2026-11-30T17:00:00", finishedAt = "2026-11-30T17:02:00",
            epoch = EpochProgress(1.0, 10.0), elapsedSec = 120.0,
        ),
    )

    /** 件数で数える学習. ML-Studio は 1 エポックの学習と同じ値 (`epoch`) も返すが, 画面には出さない. */
    private val items = listOf(
        TrainingJob(
            job = "j6", state = "running", stateName = "実行中", startedAt = "2026-11-30T21:05:00",
            epoch = EpochProgress(1.0, 1.0), progressUnit = "items", itemCount = ItemCount(300.0, 1200.0), elapsedSec = 125.0,
        ),
        TrainingJob(
            job = "j5", state = "completed", stateName = "完了", startedAt = "2026-11-30T20:00:00", finishedAt = "2026-11-30T20:09:00",
            epoch = EpochProgress(0.0, 1.0), progressUnit = "items", elapsedSec = 540.0,
        ),
    )

    /** エポック 1 から 20 まで. 学習用の loss は 1 / エポック, 検証用の loss は 1.2 / エポック. */
    private val curve = Curve(
        monitor = "valid/loss",
        series = listOf(
            CurveSeries("train/loss", (1..20).map { listOf(it.toDouble(), 1.0 / it) }),
            CurveSeries("valid/loss", (1..20).map { listOf(it.toDouble(), 1.2 / it) }),
        ),
    )

    private fun capture(
        name: String,
        darkTheme: Boolean,
        state: Loadable<List<TrainingJob>>,
        runningSection: (@Composable () -> Unit)? = null,
    ) {
        // 色のリソース (状態の色) は端末の明暗で選ばれるので, 暗い表示の写真では端末も暗い表示にする
        if (darkTheme) RuntimeEnvironment.setQualifiers("+night")
        Screenshots.capture(composeRule, name, darkTheme) {
            TrainingContent(
                state = state, problemName = "解約の引き止め", selectedJob = null,
                curve = Loadable(), stop = StopState(),
                onRefresh = {}, onRefreshCurve = {}, onSelect = {}, onStop = {},
                onDismissStopProblem = {}, onOpenConnect = {},
                nowMs = 0L,
                runningSection = runningSection,
            )
        }
    }

    private val live = Loadable(value = jobs, loadedAtMs = 0L)
    private val liveEnded = Loadable(value = ended, loadedAtMs = 0L)
    private val snapshot = Loadable(
        problem = ApiProblem.Unreachable,
        snapshot = Snapshot(jobs, "2026-11-30T21:05:00"),
    )

    /** 曲線の真ん中あたりをタップして値の表示を開き, 検証の系列を隠す (値の表示と, 枠だけになった隠したボタンを撮る). */
    private fun captureCurveReadout(name: String, darkTheme: Boolean) {
        // 色のリソース (状態の色) は端末の明暗で選ばれるので, 暗い表示の写真では端末も暗い表示にする
        if (darkTheme) RuntimeEnvironment.setQualifiers("+night")
        Screenshots.capture(
            composeRule, name, darkTheme,
            beforeCapture = {
                composeRule.onNode(hasContentDescription("loss の曲線のグラフ", substring = true))
                    .performTouchInput { click(Offset(width * 0.5f, centerY)) }
                // ダブルタップを待つ時間 (仮想の時計) を進めて, 1 回のタップとして扱わせる
                composeRule.mainClock.advanceTimeBy(1_000)
                composeRule.onNodeWithText("検証用の loss").performClick()
            },
        ) {
            Column(modifier = Modifier.padding(16.dp)) { CurveChart(curve) }
        }
    }

    @Test
    fun light() = capture("training_light", darkTheme = false, state = live)

    @Test
    fun dark() = capture("training_dark", darkTheme = true, state = live)

    /** 通知の案内と, 完了 (早期終了) と実行中のジョブのカード. */
    private fun captureNextButton(name: String, darkTheme: Boolean) = capture(
        name, darkTheme, state = Loadable(value = listOf(jobs[2], jobs[1]), loadedAtMs = 0L),
        runningSection = { NotificationPromptCard(NotificationPrompt.Ask, onAllow = {}, onLater = {}, onClose = {}) },
    )

    @Test
    fun nextButtonLight() = captureNextButton("training_next_button_light", darkTheme = false)

    @Test
    fun nextButtonDark() = captureNextButton("training_next_button_dark", darkTheme = true)

    /** 実行中の学習の欄と, 件数で数える学習のカード. */
    private fun captureItems(name: String, darkTheme: Boolean) = capture(
        name, darkTheme, state = Loadable(value = items, loadedAtMs = 0L),
        runningSection = {
            RunningJobsContent(
                state = Loadable(value = listOf(RunningJob("p1", "解約の引き止め", items[0])), loadedAtMs = 0L),
                failed = 0, nowMs = 0L, onOpen = {}, onRetry = {}, onOpenConnect = {},
            )
        },
    )

    @Test
    fun itemsLight() = captureItems("training_items_light", darkTheme = false)

    @Test
    fun itemsDark() = captureItems("training_items_dark", darkTheme = true)

    @Test
    fun endedLight() = capture("training_ended_light", darkTheme = false, state = liveEnded)

    @Test
    fun endedDark() = capture("training_ended_dark", darkTheme = true, state = liveEnded)

    @Test
    fun snapshotLight() = capture("training_snapshot_light", darkTheme = false, state = snapshot)

    @Test
    fun snapshotDark() = capture("training_snapshot_dark", darkTheme = true, state = snapshot)

    @Test
    fun curveReadoutLight() = captureCurveReadout("training_curve_readout_light", darkTheme = false)

    @Test
    fun curveReadoutDark() = captureCurveReadout("training_curve_readout_dark", darkTheme = true)
}
