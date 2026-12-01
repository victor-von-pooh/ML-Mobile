package io.github.victor_von_pooh.mlmobile.ui.main

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.victor_von_pooh.mlmobile.data.ApiProblem
import io.github.victor_von_pooh.mlmobile.data.Brief
import io.github.victor_von_pooh.mlmobile.data.CheckInterval
import io.github.victor_von_pooh.mlmobile.data.Curve
import io.github.victor_von_pooh.mlmobile.data.CurveSeries
import io.github.victor_von_pooh.mlmobile.data.EpochProgress
import io.github.victor_von_pooh.mlmobile.data.InferenceResult
import io.github.victor_von_pooh.mlmobile.data.PhotoBundle
import io.github.victor_von_pooh.mlmobile.data.PhotoClass
import io.github.victor_von_pooh.mlmobile.data.PhotoPrediction
import io.github.victor_von_pooh.mlmobile.data.Problem
import io.github.victor_von_pooh.mlmobile.data.SavedStudio
import io.github.victor_von_pooh.mlmobile.data.StageProgress
import io.github.victor_von_pooh.mlmobile.data.TrainingJob
import io.github.victor_von_pooh.mlmobile.ui.common.Loadable
import io.github.victor_von_pooh.mlmobile.ui.largefont.talkBackOrderOfAll
import io.github.victor_von_pooh.mlmobile.ui.photo.BatchItem
import io.github.victor_von_pooh.mlmobile.ui.photo.BatchOutcome
import io.github.victor_von_pooh.mlmobile.ui.photo.PhotoBatch
import io.github.victor_von_pooh.mlmobile.ui.photo.PhotoContent
import io.github.victor_von_pooh.mlmobile.ui.photo.PhotoSend
import io.github.victor_von_pooh.mlmobile.ui.photo.PrepareFailure
import io.github.victor_von_pooh.mlmobile.ui.problems.ProblemsContent
import io.github.victor_von_pooh.mlmobile.ui.results.ResultsContent
import io.github.victor_von_pooh.mlmobile.ui.settings.SettingsContent
import io.github.victor_von_pooh.mlmobile.ui.settings.SettingsState
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme
import io.github.victor_von_pooh.mlmobile.ui.training.CurveChart
import io.github.victor_von_pooh.mlmobile.ui.training.CurveView
import io.github.victor_von_pooh.mlmobile.ui.training.StopState
import io.github.victor_von_pooh.mlmobile.ui.training.TrainingContent
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 主な画面を TalkBack が読み上げる順番のテスト.
 * 画面にある文を読み上げる順に並べ, 期待する並びと比べる.
 * 期待する並びは固定の文字列で書く. 本体と同じ関数で作ると, 本体が壊れても通ってしまうため.
 * 並べ方は [talkBackOrderOfAll] を参照. 実際の TalkBack での聞こえ方は, 実機で確認する.
 */
@RunWith(AndroidJUnit4::class)
class ReadingOrderTest {
    @get:Rule
    val composeRule = createComposeRule()

    private fun show(content: @Composable () -> Unit) {
        composeRule.setContent { MLMobileTheme { content() } }
    }

    private fun assertReadingOrder(expected: List<String>) {
        assertEquals(expected, composeRule.talkBackOrderOfAll())
    }

    // ---- 問題のタブ ----

    @Test
    fun problemsTab() {
        val problem = Problem(
            id = "a1b2c3d4e5f6",
            name = "解約の引き止めと顧客の離れ方の分析",
            progress = mapOf(
                "problem" to StageProgress("done", "学習のプロジェクトを書き出しました"),
                "data" to StageProgress("stale", "問題の答えが変わりました. データの分析をやり直してください"),
                "model" to StageProgress("blocked", "前の段階が終わっていません"),
                "train" to null,
                "infer" to StageProgress("paused"),
            ),
        )
        show {
            ProblemsContent(
                state = Loadable(value = listOf(problem)),
                selectedId = problem.id,
                onRefresh = {}, onSelect = {}, onOpenConnect = {},
            )
        }

        assertReadingOrder(emptyList())
    }

    // ---- 学習のタブ ----

    private val running = TrainingJob(
        job = "j2", state = "running", startedAt = "2026-11-30T21:05:00",
        epoch = EpochProgress(3.0, 20.0), elapsedSec = 125.0, remainingSec = 700.0,
    )
    private val completed = TrainingJob(
        job = "j1", state = "completed", finishedAt = "2026-11-30T21:35:00",
        epoch = EpochProgress(10.0, 10.0), elapsedSec = 600.0,
    )
    private val curve = Curve(
        monitor = "valid/loss",
        series = listOf(
            CurveSeries("train/loss", listOf(listOf(1.0, 0.9), listOf(2.0, 0.6), listOf(3.0, 0.45))),
            CurveSeries("valid/loss", listOf(listOf(1.0, 0.8), listOf(2.0, 0.7), listOf(3.0, 0.55))),
        ),
    )

    @Test
    fun trainingTab() {
        show {
            TrainingContent(
                state = Loadable(value = listOf(running, completed)),
                problemName = "解約の引き止め",
                selectedJob = "j2",
                curve = Loadable(value = curve),
                stop = StopState(),
                onRefresh = {}, onRefreshCurve = {}, onSelect = {}, onStop = {},
                onDismissStopProblem = {}, onOpenConnect = {},
            )
        }

        assertReadingOrder(emptyList())
    }

    // ---- 結果のタブ ----

    @Test
    fun resultsTab() {
        val green = InferenceResult(
            id = "r2", bundle = "解約の予測", kind = "image", createdAt = "2026-12-01T09:30:00",
            brief = Brief(decided = "解約しそうな顧客を見分けます", verdict = "reliable", reason = "当てになります", next = "新しい顧客で試してください"),
            experimentVerdictJson = buildJsonObject {
                put("level", "good")
                put("reason", "比べる相手を上回りました")
            },
        )
        val red = InferenceResult(
            id = "r3", bundle = "赤の一式", kind = "ready",
            brief = Brief(decided = "決めた赤", verdict = "unreliable", reason = "当てになりません", next = "次の赤"),
            experimentVerdictJson = buildJsonObject {
                put("level", "bad")
                put("reason", "比べる相手を明らかに下回りました")
            },
        )
        show {
            ResultsContent(
                state = Loadable(value = listOf(green, red)),
                problemName = "解約の引き止め",
                onRefresh = {}, onOpenConnect = {},
            )
        }

        assertReadingOrder(emptyList())
    }

    // ---- 写真のタブ ----

    private val bundles = listOf(PhotoBundle("b1", "図形の分類", "image"))

    @Test
    fun photoTab() {
        val prediction = PhotoPrediction(
            id = "r1", bundle = "図形の分類",
            classes = listOf(PhotoClass("丸", 0.873), PhotoClass("四角", 0.127)),
            conclusion = "丸の可能性が高いです",
        )
        show {
            PhotoContent(
                bundles = Loadable(value = bundles),
                selectedBundle = "b1",
                send = PhotoSend.Done(prediction),
                problemName = "図形の仕分け",
                onRefresh = {}, onOpenConnect = {}, onSelectBundle = {}, onTakePhoto = {}, onPickPhoto = {}, onResend = {},
            )
        }

        assertReadingOrder(emptyList())
    }

    // ---- 設定 ----

    @Test
    fun settings() {
        val home = SavedStudio("https://home.example.ts.net:8765", "家の Mac", active = true)
        val lab = SavedStudio("https://lab.example.ts.net:8765", "研究室の Mac", active = false)
        show {
            SettingsContent(
                state = SettingsState(
                    loaded = true,
                    studios = listOf(home, lab),
                    notificationsEnabled = true,
                    checkInterval = CheckInterval.Default,
                ),
                versionName = "0.1.0",
                onNotificationsChange = {}, onKindsChange = { _, _ -> }, onIntervalSelect = {},
                onSwitch = {}, onRemove = {}, onAddStudio = {},
            )
        }

        assertReadingOrder(emptyList())
    }

    // ---- 曲線の値の表示 ----

    @Test
    fun curveValueReadout() {
        val series = listOf(
            CurveSeries("train/loss", (1..10).map { listOf(it.toDouble(), 2.0 / it) }),
            CurveSeries("valid/loss", (1..10).map { listOf(it.toDouble(), 2.4 / it) }),
        )
        show {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                CurveChart(curve = Curve(series = series), view = CurveView(selected = 5.0), onViewChange = {}, totalEpochs = 10.0)
            }
        }

        assertReadingOrder(emptyList())
    }

    // ---- 写真の一括送信の一覧 ----

    @Test
    fun photoBatchList() {
        fun done(number: Int, name: String, conclusion: String?) = BatchItem(
            number,
            BatchOutcome.Done(
                PhotoPrediction(id = "r$number", bundle = "図形の分類", classes = listOf(PhotoClass(name, 0.873)), conclusion = conclusion),
                finishedAtMillis = 1_764_549_000_000L,
            ),
            thumbnail = null,
        )
        val batch = PhotoBatch(
            total = 3,
            items = listOf(
                done(1, "丸", "丸の可能性が高いです"),
                BatchItem(2, BatchOutcome.Failed(ApiProblem.UnexpectedStatus(413)), null),
                BatchItem(3, BatchOutcome.Rejected(PrepareFailure.Unreadable), null),
            ),
            running = false,
        )
        show {
            PhotoContent(
                bundles = Loadable(value = bundles),
                selectedBundle = "b1",
                send = PhotoSend.Batch(batch),
                problemName = "図形の仕分け",
                onRefresh = {}, onOpenConnect = {}, onSelectBundle = {}, onTakePhoto = {}, onPickPhoto = {}, onResend = {},
            )
        }

        assertReadingOrder(emptyList())
    }
}
