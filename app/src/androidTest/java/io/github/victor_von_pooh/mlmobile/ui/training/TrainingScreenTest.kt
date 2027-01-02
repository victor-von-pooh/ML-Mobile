package io.github.victor_von_pooh.mlmobile.ui.training

import io.github.victor_von_pooh.mlmobile.ui.common.DANGER_BUTTON_TAG
import androidx.compose.ui.test.hasTestTag
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.victor_von_pooh.mlmobile.data.ApiProblem
import io.github.victor_von_pooh.mlmobile.data.ApiResult
import io.github.victor_von_pooh.mlmobile.data.Curve
import io.github.victor_von_pooh.mlmobile.data.CurveSeries
import io.github.victor_von_pooh.mlmobile.data.EpochProgress
import io.github.victor_von_pooh.mlmobile.data.ItemCount
import io.github.victor_von_pooh.mlmobile.data.Snapshot
import io.github.victor_von_pooh.mlmobile.data.TrainingJob
import io.github.victor_von_pooh.mlmobile.ui.common.Loadable
import io.github.victor_von_pooh.mlmobile.ui.common.LocalShowingSnapshot
import io.github.victor_von_pooh.mlmobile.ui.main.waitUntilCount
import io.github.victor_von_pooh.mlmobile.NamedTheme
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private fun hasStateDescription(text: String): SemanticsMatcher =
    SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, text)

/** 学習の進捗の画面のテスト. 通信はせず, 決まった一覧と曲線を渡す. */
@RunWith(AndroidJUnit4::class)
class TrainingScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val running = TrainingJob(
        job = "j2", state = "running", stateName = "実行中", startedAt = "2026-11-30T21:05:00",
        epoch = EpochProgress(3.0, 20.0), elapsedSec = 125.0, remainingSec = null,
        remainingAfterJson = JsonPrimitive("epoch"),
    )
    private val completed = TrainingJob(
        job = "j1", state = "completed", stateName = "完了", finishedAt = "2026-11-30T21:35:00",
        epoch = EpochProgress(10.0, 10.0), elapsedSec = 600.0,
    )
    private val curve = Curve(
        monitor = "valid/loss",
        series = listOf(
            CurveSeries("train/loss", listOf(listOf(1.0, 0.9), listOf(2.0, 0.6))),
            CurveSeries("valid/loss", listOf(listOf(1.0, 0.8), listOf(2.0, 0.7))),
        ),
    )

    private val stopped = mutableListOf<String>()
    private val reran = mutableListOf<String>()

    private fun showContent(
        jobs: List<TrainingJob> = listOf(running, completed),
        stop: StopState = StopState(),
        selectedJob: String? = null,
        rerun: RerunState = RerunState(),
    ) {
        composeRule.setContent {
            NamedTheme {
                TrainingContent(
                    state = Loadable(value = jobs),
                    problemName = "解約の引き止め",
                    selectedJob = selectedJob,
                    curve = Loadable(value = curve),
                    stop = stop,
                    onRefresh = {}, onRefreshCurve = {}, onSelect = {}, onStop = { stopped += it },
                    onDismissStopProblem = {}, onOpenConnect = {},
                    rerun = rerun, onRerun = { reran += it },
                )
            }
        }
    }

    @Test
    fun tellsWhenJobOpenedFromResultIsNotInList() {
        var resultJob by mutableStateOf<String?>("a1b2c3d4e5f6")
        composeRule.setContent {
            NamedTheme {
                TrainingContent(
                    state = Loadable(value = listOf(running, completed)),
                    problemName = "解約の引き止め",
                    selectedJob = resultJob,
                    curve = Loadable(),
                    stop = StopState(),
                    onRefresh = {}, onRefreshCurve = {}, onSelect = {}, onStop = {},
                    onDismissStopProblem = {}, onOpenConnect = {},
                    resultJob = resultJob,
                )
            }
        }

        // 結果の元になった学習が一覧に無ければ, 理由を表示する
        val missing = "この結果の元になった学習はこの問題の学習の一覧にありません。" +
            "ジョブを消したか、別の Mac で学習したか、別の問題で学習した可能性があります。"
        composeRule.onNodeWithText(missing).assertIsDisplayed()

        // 一覧にあるジョブなら表示しない
        resultJob = "j2"
        composeRule.onNodeWithText(missing).assertDoesNotExist()
    }

    @Test
    fun hidesMissingJobNoticeWhileShowingSnapshotOrReloading() {
        var snapshot by mutableStateOf(true)
        var loading by mutableStateOf(false)
        composeRule.setContent {
            NamedTheme {
                androidx.compose.runtime.CompositionLocalProvider(LocalShowingSnapshot provides snapshot) {
                    TrainingContent(
                        state = Loadable(value = listOf(running, completed), loading = loading),
                        problemName = "解約の引き止め",
                        selectedJob = "a1b2c3d4e5f6",
                        curve = Loadable(),
                        stop = StopState(),
                        onRefresh = {}, onRefreshCurve = {}, onSelect = {}, onStop = {},
                        onDismissStopProblem = {}, onOpenConnect = {},
                        resultJob = "a1b2c3d4e5f6",
                    )
                }
            }
        }

        val missing = "この結果の元になった学習はこの問題の学習の一覧にありません。" +
            "ジョブを消したか、別の Mac で学習したか、別の問題で学習した可能性があります。"
        // 最後に読めた一覧を表示している間は, 一覧に無いと判断しない
        composeRule.onNodeWithText(missing).assertDoesNotExist()

        // 再読み込みている間も, 古い一覧では判断しない. 読み終わって初めて表示する
        snapshot = false
        loading = true
        composeRule.onNodeWithText(missing).assertDoesNotExist()
        loading = false
        composeRule.onNodeWithText(missing).assertIsDisplayed()
    }

    @Test
    fun sideBySidePutsCurveToTheRightOfJobs() {
        composeRule.setContent {
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(1f),
            ) {
                NamedTheme {
                    TrainingContent(
                        state = Loadable(value = listOf(running, completed)),
                        problemName = "解約の引き止め",
                        selectedJob = "j2",
                        curve = Loadable(value = curve),
                        stop = StopState(),
                        onRefresh = {}, onRefreshCurve = {}, onSelect = {}, onStop = {},
                        onDismissStopProblem = {}, onOpenConnect = {},
                        sideBySide = true,
                    )
                }
            }
        }

        composeRule.onNodeWithText("loss の曲線").assertIsDisplayed()
        val jobs = composeRule.onNodeWithText("3 / 20").getUnclippedBoundsInRoot()
        val curveTitle = composeRule.onNodeWithText("loss の曲線").getUnclippedBoundsInRoot()
        assertTrue("曲線がカードの右にあること", curveTitle.left > jobs.right)
    }

    @Test
    fun sideBySideKeepsJobsInLeftHalfBeforeSelecting() {
        composeRule.setContent {
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(1f),
            ) {
                NamedTheme {
                    TrainingContent(
                        state = Loadable(value = listOf(running, completed)),
                        problemName = "解約の引き止め",
                        selectedJob = null,
                        curve = Loadable(),
                        stop = StopState(),
                        onRefresh = {}, onRefreshCurve = {}, onSelect = {}, onStop = {},
                        onDismissStopProblem = {}, onOpenConnect = {},
                        sideBySide = true,
                    )
                }
            }
        }

        composeRule.onNodeWithText("ジョブのカードを選ぶと、右の欄に loss の曲線を表示します。").assertIsDisplayed()
        val jobs = composeRule.onNodeWithText("3 / 20").getUnclippedBoundsInRoot()
        val hint = composeRule.onNodeWithText("ジョブのカードを選ぶと、右の欄に loss の曲線を表示します。").getUnclippedBoundsInRoot()
        assertTrue("カードが左の欄にあること", hint.left > jobs.right)
    }

    @Test
    fun stacksCurveBelowJobsByDefault() {
        showContent(selectedJob = "j2")

        val jobs = composeRule.onNodeWithText("10 / 10").getUnclippedBoundsInRoot()
        val curveTitle = composeRule.onNodeWithText("loss の曲線").getUnclippedBoundsInRoot()
        assertTrue("曲線がカードの下にあること", curveTitle.top > jobs.bottom)
    }

    @Test
    fun showsJobsWithStateEpochAndTimes() {
        showContent()

        composeRule.onNodeWithText("問題: 解約の引き止め").assertIsDisplayed()
        composeRule.onNodeWithText("実行中").assertIsDisplayed()
        composeRule.onNodeWithText("完了").assertIsDisplayed()
        composeRule.onNodeWithText("3 / 20").assertIsDisplayed()
        // 経過時間も所要時間も分の単位. 経過時間と開始時刻は小さな補足の文で出す
        composeRule.onNodeWithText("経過時間 2 分").assertIsDisplayed()
        composeRule.onNodeWithText("10 分").assertIsDisplayed()
        composeRule.onNodeWithText("開始 11/30 21:05").assertIsDisplayed()
        // 値の無い欄 (完了の開始) は「-」
        composeRule.onNodeWithText("開始 -").assertIsDisplayed()
        // 最初のエポックの間の残り時間は「-」でなく, いつ出るかを書く
        composeRule.onNodeWithText("最初のエポックが終わると出ます").assertIsDisplayed()
    }

    @Test
    fun showsFinishedTimeTakenAndProgressBar() {
        showContent()

        // 終わったジョブは終わった時刻と所要時間を表示し, 動いているジョブは経過時間を表示する
        composeRule.onNodeWithText("終了時刻 11/30 21:35").assertIsDisplayed()
        // 項目の名前は値と 1 つに連結して読むので, 読み上げの文で確認する
        composeRule.onAllNodes(hasContentDescription("所要時間 10 分")).assertCountEquals(1)
        composeRule.onAllNodes(hasContentDescription("経過時間 2 分")).assertCountEquals(1)
        composeRule.onAllNodes(hasContentDescription("終了時刻 11/30 21:35")).assertCountEquals(1)
        // 進捗バーはカードごとに 1 つで, 読み上げは割合だけ
        composeRule.onAllNodes(hasStateDescription("15%")).assertCountEquals(1)
        composeRule.onAllNodes(hasStateDescription("100%")).assertCountEquals(1)
    }

    @Test
    fun advancesRunningElapsedFromLoadedTime() {
        composeRule.setContent {
            NamedTheme {
                TrainingContent(
                    // 読み込んだのは 1 秒目, 今は 121 秒目. 読み込んだ時点の経過 125 秒に 2 分が加算される
                    state = Loadable(value = listOf(running), loadedAtMs = 1_000L),
                    nowMs = 121_000L,
                    problemName = "解約の引き止め",
                    selectedJob = null,
                    curve = Loadable(value = curve),
                    stop = StopState(),
                    onRefresh = {}, onRefreshCurve = {}, onSelect = {}, onStop = {},
                    onDismissStopProblem = {}, onOpenConnect = {},
                )
            }
        }

        composeRule.onAllNodes(hasContentDescription("経過時間 4 分")).assertCountEquals(1)
    }

    @Test
    fun eachJobCardIsOneSelectableThatIncludesStateName() {
        showContent()

        // カードごとにタップできる欄が 1 つで, 状態の名前を中に含む
        composeRule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected)).assertCountEquals(2)
        composeRule.onAllNodes(
            SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected) and hasText("実行中") and hasText("3 / 20"),
        ).assertCountEquals(1)
        composeRule.onAllNodes(
            SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected) and hasText("完了") and hasText("10 / 10"),
        ).assertCountEquals(1)
        // 欄には liveRegion を付けない
        composeRule.onAllNodes(
            SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected) and SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion),
        ).assertCountEquals(0)
    }

    @Test
    fun omitsProgressBarWithoutTotalEpochs() {
        showContent(jobs = listOf(running.copy(epoch = EpochProgress(3.0, null))))

        composeRule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.StateDescription)).assertCountEquals(0)
        composeRule.onNodeWithText("3").assertIsDisplayed()
    }

    @Test
    fun showsDashForMissingTimes() {
        showContent(jobs = listOf(TrainingJob(job = "j3", state = "failed", stateName = "失敗")))

        composeRule.onNodeWithText("失敗").assertIsDisplayed()
        // 開始, 終了, 所要時間は「-」, 読み上げでは「なし」
        composeRule.onNodeWithContentDescription("開始時刻 なし").assertExists()
        composeRule.onNodeWithContentDescription("終了時刻 なし").assertExists()
        composeRule.onNodeWithContentDescription("所要時間 なし").assertExists()
    }

    @Test
    fun showsEmptyMessage() {
        showContent(jobs = emptyList())

        composeRule.onNodeWithText("この問題の学習はまだありません。", substring = true).assertIsDisplayed()
    }

    @Test
    fun offersStopOnlyForRunningJob() {
        showContent()

        composeRule.onAllNodesWithText("学習を止める").assertCountEquals(1)
    }

    @Test
    fun stopsOnlyAfterConfirmation() {
        showContent()

        composeRule.onNodeWithText("学習を止める").performClick()
        composeRule.onNodeWithText("この学習を止めますか").assertIsDisplayed()
        composeRule.onNodeWithText("エポックの区切りで止まります。").assertIsDisplayed()
        // 「やめる」では止めない
        composeRule.onNodeWithText("やめる").performClick()
        assertEquals(emptyList<String>(), stopped)

        // 止めるのは取り消せないので, 画面のボタンもダイアログの実行のボタンも赤のボタン
        composeRule.onNode(hasText("学習を止める") and hasTestTag(DANGER_BUTTON_TAG)).performClick()
        composeRule.onNode(hasText("学習を止める") and hasAnyAncestor(isDialog()))
            .assert(hasTestTag(DANGER_BUTTON_TAG))
            .performClick()
        assertEquals(listOf("j2"), stopped)
    }

    /** 件数で数える学習. ML-Studio は 1 エポックの学習と同じ値 (1 / 1) も返す. */
    private val items = TrainingJob(
        job = "j3", state = "running", stateName = "実行中", startedAt = "2026-11-30T21:05:00",
        epoch = EpochProgress(1.0, 1.0), progressUnit = "items", itemCount = ItemCount(300.0, 1200.0),
        elapsedSec = 125.0, remainingSec = 700.0,
    )

    @Test
    fun itemsJobShowsCountWithoutEpochRemainingOrCurve() {
        // 通知などから開いて選んだ状態でも, 曲線の区画を出さない
        showContent(jobs = listOf(items), selectedJob = "j3")

        composeRule.onNodeWithText("300 / 1,200 件").assertIsDisplayed()
        composeRule.onAllNodes(hasContentDescription("終えた件数 300 / 1,200 件")).assertCountEquals(1)
        composeRule.onAllNodes(hasStateDescription("25%")).assertCountEquals(1)
        composeRule.onNodeWithText("経過時間 2 分").assertIsDisplayed()
        listOf("エポック", "残り時間", "loss の曲線").forEach {
            composeRule.onAllNodesWithText(it, substring = true).assertCountEquals(0)
            composeRule.onAllNodes(hasContentDescription(it, substring = true)).assertCountEquals(0)
        }
    }

    @Test
    fun itemsJobStopsAfterTheItemsInProgress() {
        showContent(jobs = listOf(items))

        composeRule.onNodeWithText("学習を止める").performClick()
        composeRule.onNodeWithText("今処理している分を終えたところで止まります。").assertIsDisplayed()
        composeRule.onAllNodesWithText("エポック", substring = true).assertCountEquals(0)
        composeRule.onNode(hasText("学習を止める") and hasAnyAncestor(isDialog())).performClick()
        assertEquals(listOf("j3"), stopped)
    }

    @Test
    fun itemsJobTellsWhereItStopsAfterRequest() {
        showContent(jobs = listOf(items), stop = StopState(requestedJob = "j3"))

        composeRule.onNodeWithText("止めるよう要求しました。今処理している分を終えたところで止まります。").assertIsDisplayed()
    }

    @Test
    fun finishedItemsJobShowsOnlyTimeTaken() {
        // 終わった後の件数は残らない. 「エポック 0 / 1」を出さない
        showContent(jobs = listOf(items.copy(state = "completed", stateName = "完了", epoch = EpochProgress(0.0, 1.0), itemCount = null)))

        composeRule.onAllNodes(hasContentDescription("所要時間 2 分")).assertCountEquals(1)
        composeRule.onAllNodesWithText("終えた件数").assertCountEquals(0)
        composeRule.onAllNodesWithText("エポック").assertCountEquals(0)
        composeRule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)).assertCountEquals(0)
        composeRule.onNodeWithText("同じ設定でやり直す").assertIsDisplayed()
    }

    @Test
    fun itemsJobIsNotOfferedAsCurvePartner() {
        showContent(jobs = listOf(running, items), selectedJob = "j2")

        // 曲線のある学習が選んだ 1 つだけなので, 比べる操作を出さない
        composeRule.onNodeWithText("loss の曲線").assertExists()
        composeRule.onAllNodesWithText("ほかの学習と比べる").assertCountEquals(0)
    }

    @Test
    fun disablesStopWhileStopping() {
        showContent(stop = StopState(stopping = "j2"))

        composeRule.onNodeWithText("止めています…").assertIsNotEnabled()
    }

    @Test
    fun disablesStopAfterRequestAndShowsNotice() {
        showContent(stop = StopState(requestedJob = "j2"))

        composeRule.onNodeWithText("止めるよう要求しました", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("学習を止める").assertIsNotEnabled()
    }

    @Test
    fun offersRerunOnlyForEndedJobs() {
        showContent(
            jobs = listOf(
                running,
                TrainingJob(job = "j5", state = "finishing", stateName = "終了処理中"),
                TrainingJob(job = "j6", state = "unknown", stateName = "未完了", finishedAt = "2026-11-30T21:35:00"),
                completed,
                TrainingJob(job = "j3", state = "stopped", stateName = "中断"),
                TrainingJob(job = "j4", state = "failed", stateName = "失敗"),
            ),
        )

        // 完了, 中断, 失敗の 3 つだけ. 状態が分からないジョブには, 終わった時刻があっても表示しない
        composeRule.onAllNodesWithText("同じ設定でやり直す").assertCountEquals(3)
    }

    @Test
    fun rerunsOnlyAfterConfirmation() {
        showContent()

        composeRule.onNodeWithText("同じ設定でやり直す").performScrollTo().performClick()
        composeRule.onNodeWithText("同じ設定で学習をやり直しますか").assertIsDisplayed()
        composeRule.onNodeWithText("config ファイルを使う学習では", substring = true).assertIsDisplayed()
        // 「やめる」では開始しない
        composeRule.onNodeWithText("やめる").performClick()
        assertEquals(emptyList<String>(), reran)

        composeRule.onNodeWithText("同じ設定でやり直す").performScrollTo().performClick()
        composeRule.onNodeWithText("やり直す").performClick()
        assertEquals(listOf("j1"), reran)
    }

    @Test
    fun disablesEveryRerunWhileRerunning() {
        showContent(
            jobs = listOf(completed, TrainingJob(job = "j3", state = "stopped", stateName = "中断")),
            rerun = RerunState(rerunning = "j1"),
        )

        // 送っているジョブは「開始しています…」になり, 他のジョブのボタンもタップできない
        composeRule.onNodeWithText("開始しています…").assertIsNotEnabled()
        composeRule.onNodeWithText("同じ設定でやり直す").assertIsNotEnabled()
    }

    @Test
    fun rerunsAndShowsStartedOnOriginalCard() {
        showContent(rerun = RerunState(startedFrom = "j1"))

        composeRule.onNodeWithText("新しい学習を開始しました。").performScrollTo().assertIsDisplayed()
        // 開始できた後も, 同じジョブから続けてやり直せる
        composeRule.onNodeWithText("同じ設定でやり直す").assertIsEnabled()
    }

    @Test
    fun rerunConfirmationSurvivesRestoration() {
        val tester = StateRestorationTester(composeRule)
        tester.setContent {
            NamedTheme {
                TrainingContent(
                    state = Loadable(value = listOf(running, completed)),
                    problemName = "解約の引き止め",
                    selectedJob = null,
                    curve = Loadable(value = curve),
                    stop = StopState(),
                    onRefresh = {}, onRefreshCurve = {}, onSelect = {}, onStop = {},
                    onDismissStopProblem = {}, onOpenConnect = {},
                    onRerun = { reran += it },
                )
            }
        }
        composeRule.onNodeWithText("同じ設定でやり直す").performScrollTo().performClick()
        composeRule.onNodeWithText("同じ設定で学習をやり直しますか").assertIsDisplayed()

        tester.emulateSavedInstanceStateRestore()

        // 画面を作り直しても, 確認ダイアログは残り, 「やり直す」で送れる
        composeRule.onNodeWithText("同じ設定で学習をやり直しますか").assertIsDisplayed()
        composeRule.onNodeWithText("やり直す").performClick()
        assertEquals(listOf("j1"), reran)
    }

    @Test
    fun closesConfirmationsWhenSnapshotIsShown() {
        val state = mutableStateOf(Loadable(value = listOf(running, completed)))
        composeRule.setContent {
            NamedTheme {
                TrainingContent(
                    state = state.value,
                    problemName = "解約の引き止め",
                    selectedJob = null,
                    curve = Loadable(value = curve),
                    stop = StopState(),
                    onRefresh = {}, onRefreshCurve = {}, onSelect = {}, onStop = { stopped += it },
                    onDismissStopProblem = {}, onOpenConnect = {},
                    onRerun = { reran += it },
                )
            }
        }
        val snapshot = Loadable(
            problem = ApiProblem.Unreachable,
            snapshot = Snapshot(listOf(running, completed), "2026-11-30T21:05:00"),
        )

        // やり直しの確認ダイアログを開いたまま, 最後に読めた一覧に替わると, ダイアログを閉じて, 要求を送らない
        composeRule.onNodeWithText("同じ設定でやり直す").performScrollTo().performClick()
        composeRule.onNodeWithText("同じ設定で学習をやり直しますか").assertIsDisplayed()
        state.value = snapshot
        composeRule.waitForIdle()
        composeRule.onNodeWithText("同じ設定で学習をやり直しますか").assertDoesNotExist()

        // 止める確認ダイアログも同じ
        state.value = Loadable(value = listOf(running, completed))
        composeRule.waitForIdle()
        composeRule.onNodeWithText("学習を止める").performScrollTo().performClick()
        composeRule.onNodeWithText("この学習を止めますか").assertIsDisplayed()
        state.value = snapshot
        composeRule.waitForIdle()
        composeRule.onNodeWithText("この学習を止めますか").assertDoesNotExist()
        assertEquals(emptyList<String>(), reran)
        assertEquals(emptyList<String>(), stopped)
    }

    @Test
    fun showsRerunProblemsWithoutStatusCode() {
        showContent(rerun = RerunState(problem = ApiProblem.UnexpectedStatus(409)))
        composeRule.onNodeWithText("学習を開始できませんでした", substring = true).assertIsDisplayed()
        composeRule.onAllNodesWithText("409", substring = true).assertCountEquals(0)
    }

    @Test
    fun showsRerunLimitDetailFromStudio() {
        val limit = "同時に動かせる学習は 2 本までです。動いている学習が終わるのを待つか、学習を止めてから始めてください。"
        showContent(rerun = RerunState(problem = ApiProblem.UnexpectedStatus(409, limit)))
        composeRule.onNodeWithText(limit).assertIsDisplayed()
        composeRule.onAllNodesWithText("409", substring = true).assertCountEquals(0)
        composeRule.onAllNodesWithText("学習の環境を準備している途中か", substring = true).assertCountEquals(0)
    }

    @Test
    fun showsRerunMightHaveStartedOnServerError() {
        showContent(rerun = RerunState(problem = ApiProblem.ServerError(502)))
        composeRule.onNodeWithText("学習を開始できたか分かりませんでした", substring = true).assertIsDisplayed()
    }

    @Test
    fun offersStopForUnfinishedJobAndNamesItUnfinished() {
        showContent(jobs = listOf(TrainingJob(job = "j3", state = "unknown", stateName = "未完了")))

        composeRule.onNodeWithText("未完了").assertIsDisplayed()
        composeRule.onNodeWithText("学習を止める").assertIsDisplayed()
    }

    @Test
    fun readsEmptyValueAsNone() {
        showContent(jobs = listOf(TrainingJob(job = "j3", state = "unknown", stateName = "未完了", epoch = EpochProgress(3.0, 20.0))))

        // 残り時間が無い, 状態の分からないカードの値は画面では「-」, 読み上げでは「なし」
        composeRule.onAllNodes(hasContentDescription("残り時間 なし")).assertCountEquals(1)
        composeRule.onNode(hasContentDescription("エポック 3 / 20")).assertExists()
    }

    @Test
    fun showsRemainingByState() {
        val early = running.copy(job = "j4", remainingSec = 700.0, mayStopEarlyJson = JsonPrimitive(true))
        val finishing = running.copy(job = "j5", state = "finishing", stateName = "終了処理中", remainingSec = 30.0)
        showContent(jobs = listOf(running, early, finishing))

        // 最初のエポックの間は, いつ出るかを読む
        composeRule.onAllNodes(hasContentDescription("残り時間 最初のエポックが終わると出ます")).assertCountEquals(1)
        // 早期終了を使う学習は上限として出す
        composeRule.onAllNodes(hasContentDescription("残り時間 長くて 12 分ほど")).assertCountEquals(1)
        // 終了処理中のカードには残り時間の欄が無い (3 枚のうち 2 枚だけ)
        composeRule.onAllNodes(hasContentDescription("残り時間", substring = true)).assertCountEquals(2)
    }

    @Test
    fun showsConflictWithoutNumber() {
        showContent(stop = StopState(problem = ApiProblem.UnexpectedStatus(409)))

        composeRule.onNodeWithText("学習を止められませんでした", substring = true).assertIsDisplayed()
        composeRule.onAllNodesWithText("409", substring = true).assertCountEquals(0)
    }

    @Test
    fun showsCurveWithLegendAndDescription() {
        showContent(selectedJob = "j2")

        // 終わったジョブのカードにやり直しのボタンがある分, 曲線が画面の外にはみ出すことがあるので, スクロールしてから見る
        composeRule.onNodeWithText("loss の曲線").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("学習用の loss").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("検証用の loss").performScrollTo().assertIsDisplayed()
        // グラフの絵には読み上げの説明が付く
        composeRule.onNode(hasContentDescription("最初は 0.900", substring = true)).assertExists()
        // 最新の値は学習全体のエポックの数と一緒に読む (ジョブのエポックは 3 / 20)
        composeRule.onNode(hasContentDescription("学習用の loss: 最新 0.600 (エポック 2 / 20)", substring = true)).assertExists()
        composeRule.onNodeWithText("選択中").assertIsDisplayed()
    }

    @Test
    fun showsEmptyCurveMessage() {
        composeRule.setContent {
            NamedTheme { CurveChart(Curve(series = listOf(CurveSeries("train/loss")))) }
        }

        composeRule.onNodeWithText("曲線はまだありません", substring = true).assertIsDisplayed()
    }

    private val longCurve = Curve(
        series = listOf(
            CurveSeries("train/loss", (1..21).map { listOf(it.toDouble(), 1.0 / it) }),
            CurveSeries("valid/loss", (1..21).map { listOf(it.toDouble(), 1.2 / it) }),
        ),
    )

    private fun hasDescription(text: String) = hasContentDescription(text, substring = true)

    @Test
    fun togglesSeriesButLastOneCannotBeHidden() {
        composeRule.setContent { NamedTheme { CurveChart(longCurve) } }

        composeRule.onNode(hasDescription("検証用の loss: 最新")).assertExists()
        // 隠すと読み上げの要約から消え, ボタンは選ばれていない状態になる
        composeRule.onNodeWithText("検証用の loss").performClick()
        composeRule.onNodeWithText("検証用の loss").assertIsNotSelected()
        composeRule.onNode(hasDescription("検証用の loss: 最新")).assertDoesNotExist()
        composeRule.onNode(hasDescription("学習用の loss: 最新")).assertExists()
        // 最後の 1 つはタップできず, 読み上げで理由が分かる
        composeRule.onNodeWithText("学習用の loss").assertIsNotEnabled()
        composeRule.onNodeWithText("学習用の loss").assertIsSelected()
        composeRule.onNode(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "表示中。最後の 1 つは非表示にできません。"),
        ).assertExists()
        // もう一度タップすると戻る
        composeRule.onNodeWithText("検証用の loss").performClick()
        composeRule.onNode(hasDescription("検証用の loss: 最新")).assertExists()
        composeRule.onNodeWithText("学習用の loss").assertIsEnabled()
    }

    @Test
    fun viewChangesAreFunctionsOfLatestView() {
        val three = Curve(
            series = listOf("a", "b", "c").map { name ->
                CurveSeries(name, (1..21).map { listOf(it.toDouble(), 1.0 / it) })
            },
        )
        val changes = mutableListOf<(CurveView) -> CurveView>()
        // 親が見え方を更新しない (再コンポーズの前に操作が続けて来た状態) まま 2 つの系列をタップする
        composeRule.setContent {
            NamedTheme { CurveChart(three, view = CurveView(), onViewChange = { changes += it }) }
        }
        composeRule.onNodeWithText("a").performClick()
        composeRule.onNodeWithText("b").performClick()

        // 後の操作が前の結果を上書きせず, 順に適用すると両方が隠れる
        val result = changes.fold(CurveView()) { view, change -> change(view) }
        assertEquals(setOf("a", "b"), result.hidden)
    }

    @Test
    fun zoomsWithButtonsAndResets() {
        composeRule.setContent { NamedTheme { CurveChart(longCurve) } }

        // 全体を見ているときも範囲の文を表示する. 「全体を見る」は拡大するまで表示されない
        composeRule.onNodeWithText("エポック 1 から 21 を見ています。").assertIsDisplayed()
        composeRule.onNodeWithText("全体を見る").assertDoesNotExist()
        composeRule.onNodeWithText("縮小する").assertIsNotEnabled()
        composeRule.onNodeWithText("拡大する").assertIsEnabled().assertHeightIsAtLeast(48.dp)
        composeRule.onNodeWithText("拡大する").performClick()
        composeRule.onNodeWithText("エポック 6 から 16 を見ています。").assertIsDisplayed()
        composeRule.onNode(hasDescription("エポック 6 から 16 を見ています。")).assertExists()
        composeRule.onNodeWithText("後のエポックへ").performClick()
        composeRule.onNodeWithText("エポック 11 から 21 を見ています。").assertIsDisplayed()
        composeRule.onNodeWithText("前のエポックへ").assertHeightIsAtLeast(48.dp)
        composeRule.onNodeWithText("縮小する").performClick()
        composeRule.onNodeWithText("エポック 1 から 21 を見ています。").assertIsDisplayed()
        composeRule.onNodeWithText("拡大する").performClick()
        composeRule.onNodeWithText("全体を見る").performClick()
        composeRule.onNodeWithText("エポック 1 から 21 を見ています。").assertIsDisplayed()
        composeRule.onNodeWithText("全体を見る").assertDoesNotExist()
    }

    @Test
    fun hidesZoomButtonsWhenCurveCannotBeZoomed() {
        val short = Curve(series = listOf(CurveSeries("train/loss", listOf(listOf(1.0, 0.9), listOf(2.0, 0.6), listOf(3.0, 0.5)))))
        composeRule.setContent { NamedTheme { CurveChart(short) } }

        composeRule.onNodeWithText("拡大する").assertDoesNotExist()
    }

    @Test
    fun keepsZoomAndHiddenSeriesAcrossRestoration() {
        val tester = StateRestorationTester(composeRule)
        tester.setContent { NamedTheme { CurveChart(longCurve) } }
        composeRule.onNodeWithText("拡大する").performClick()
        composeRule.onNodeWithText("検証用の loss").performClick()

        tester.emulateSavedInstanceStateRestore()

        composeRule.onNodeWithText("エポック 6 から 16 を見ています。").assertIsDisplayed()
        composeRule.onNodeWithText("検証用の loss").assertIsNotSelected()
    }

    @Test
    fun keepsZoomWhenLayoutChangesBetweenPortraitAndLandscape() {
        val side = mutableStateOf(false)
        composeRule.setContent {
            NamedTheme {
                TrainingContent(
                    state = Loadable(value = listOf(running, completed)),
                    problemName = "解約の引き止め",
                    selectedJob = "j2",
                    curve = Loadable(value = longCurve),
                    stop = StopState(),
                    onRefresh = {}, onRefreshCurve = {}, onSelect = {}, onStop = {},
                    onDismissStopProblem = {}, onOpenConnect = {},
                    sideBySide = side.value,
                )
            }
        }
        composeRule.onNodeWithText("拡大する").performScrollTo().performClick()
        composeRule.onNodeWithText("検証用の loss").performScrollTo().performClick()

        // 縦向きから横向きへ替わり, 曲線を置く場所が変わっても見え方は残る
        composeRule.runOnIdle { side.value = true }

        composeRule.onNodeWithText("エポック 6 から 16 を見ています。").assertIsDisplayed()
        composeRule.onNodeWithText("検証用の loss").assertIsNotSelected()
    }

    @Test
    fun longPressShowsValuesAndCanBeClosed() {
        composeRule.setContent { NamedTheme { CurveChart(longCurve, modifier = Modifier.width(360.dp)) } }

        composeRule.onNode(hasDescription("loss の曲線のグラフ")).performTouchInput { longClick(center) }

        // 値の表示の見出し「エポック 10」の形 (案内の文は「エポック」を含むので, 形で絞る)
        composeRule.onNode(
            SemanticsMatcher("エポックの見出し") { node ->
                node.config.getOrNull(SemanticsProperties.Text)?.any { Regex("エポック \\d+").matches(it.text) } == true
            },
        ).assertExists()
        composeRule.onAllNodesWithText("学習用の loss: ", substring = true).assertCountEquals(1)
        composeRule.onAllNodesWithText("検証用の loss: ", substring = true).assertCountEquals(1)
        composeRule.onNodeWithText("閉じる").assertHeightIsAtLeast(48.dp)
        composeRule.onNodeWithText("検証用の loss").performClick()
        composeRule.onAllNodesWithText("検証用の loss: ", substring = true).assertCountEquals(0)
        composeRule.onNodeWithText("閉じる").performClick()
        composeRule.onAllNodesWithText("学習用の loss: ", substring = true).assertCountEquals(0)
    }

    /** TalkBack の操作メニューと同じく, 付けた名前の操作を呼ぶ. */
    private fun runCustomAction(node: androidx.compose.ui.test.SemanticsNodeInteraction, label: String) {
        val action = node.fetchSemanticsNode().config[SemanticsActions.CustomActions].first { it.label == label }
        composeRule.runOnUiThread { action.action() }
        composeRule.waitForIdle()
    }

    @Test
    fun customActionsMoveToNeighbouringEpochs() {
        composeRule.setContent { NamedTheme { CurveChart(longCurve) } }
        val chart = composeRule.onNode(hasDescription("loss の曲線のグラフ"))

        runCustomAction(chart, "次のエポックの値を読む")
        composeRule.onNodeWithText("エポック 1").assertExists()
        runCustomAction(chart, "次のエポックの値を読む")
        composeRule.onNodeWithText("エポック 2").assertExists()
        runCustomAction(chart, "前のエポックの値を読む")
        composeRule.onNodeWithText("エポック 1").assertExists()
    }

    // ここから: ViewModel を結んだ画面

    private fun showScreen(jobsAnswers: ArrayDeque<List<TrainingJob>>, stopAnswer: ApiResult<TrainingJob>) {
        val viewModel = TrainingViewModel(
            clock = { 0L },
            loadJobs = { ApiResult.Ok(if (jobsAnswers.size > 1) jobsAnswers.removeFirst() else jobsAnswers.first()) },
            stopJob = { stopAnswer },
        )
        val curveFactory = { _: String ->
            viewModelFactory { initializer { CurveViewModel { ApiResult.Ok(curve) } } }
        }
        composeRule.setContent {
            NamedTheme {
                TrainingScreen(
                    viewModel = viewModel,
                    problemName = "解約の引き止め",
                    curveViewModelFactory = curveFactory,
                    onOpenConnect = {},
                )
            }
        }
    }

    @Test
    fun loadsOnShowAndOpensCurveOnPress() {
        showScreen(ArrayDeque(listOf(listOf(running, completed))), ApiResult.Ok(running))

        // 一覧は非同期で読むので, 表示されるのを待つ
        composeRule.waitUntilCount(hasText("3 / 20"))
        composeRule.onNodeWithText("3 / 20").assertIsDisplayed()
        composeRule.onNodeWithText("10 / 10").performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("学習用の loss").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("loss の曲線").assertIsDisplayed()
        // もう一度タップすると曲線を閉じる
        composeRule.onNodeWithText("10 / 10").performClick()
        composeRule.onAllNodesWithText("loss の曲線").assertCountEquals(0)
    }

    @Test
    fun reloadsListAfterStop() {
        val after = running.copy(state = "stopped", stateName = "中断")
        showScreen(ArrayDeque(listOf(listOf(running), listOf(after))), ApiResult.Ok(running))

        composeRule.waitUntilCount(hasText("実行中"))
        composeRule.onNodeWithText("実行中").assertIsDisplayed()
        composeRule.onNodeWithText("学習を止める").performClick()
        composeRule.onNode(hasText("学習を止める") and hasAnyAncestor(isDialog())).performClick()

        // 止めた後に一覧を再読み込みし, 状態が中断になる
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("中断").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onAllNodesWithText("学習を止める").assertCountEquals(0)
    }

    @Test
    fun showsSnapshotWithoutStopButtonOrCurve() {
        composeRule.setContent {
            NamedTheme {
                TrainingContent(
                    state = Loadable(
                        problem = ApiProblem.Unreachable,
                        snapshot = Snapshot(listOf(running, completed), "2026-11-30T21:05:00"),
                    ),
                    problemName = "解約の引き止め",
                    // 一覧のキャッシュを表示している間は今の時刻が進んでも, 経過時間は読めた時点の値のまま
                    nowMs = 9_999_000L,
                    // 一覧のキャッシュを表示する前に選んでいたジョブがあっても, 曲線は表示しない
                    selectedJob = "j2",
                    curve = Loadable(value = curve),
                    stop = StopState(),
                    onRefresh = {}, onRefreshCurve = {}, onSelect = { selected += it }, onStop = { stopped += it },
                    onDismissStopProblem = {}, onOpenConnect = {},
                )
            }
        }

        composeRule.onNodeWithText("ML-Studio に接続できません。11/30 21:05 の時点の進捗です。").assertIsDisplayed()
        composeRule.onNodeWithText("再読み込み").assertIsDisplayed()
        composeRule.onNodeWithText("実行中").assertIsDisplayed()
        composeRule.onNodeWithText("3 / 20").assertIsDisplayed()
        composeRule.onNodeWithText("経過時間 2 分").assertIsDisplayed()
        // 実行中のジョブでも, 一覧のキャッシュの中では止める操作と曲線を表示しない
        composeRule.onAllNodesWithText("学習を止める").assertCountEquals(0)
        composeRule.onAllNodesWithText("同じ設定でやり直す").assertCountEquals(0)
        composeRule.onAllNodesWithText("loss の曲線").assertCountEquals(0)
        // 帯に使えない操作を 1 文で案内し, 「選択中」は隠す
        composeRule.onNodeWithText("接続するまで「学習を止める」は使えません。").assertIsDisplayed()
        composeRule.onAllNodesWithText("選択中").assertCountEquals(0)
        composeRule.onAllNodesWithText("ジョブをタップすると", substring = true).assertCountEquals(0)
        composeRule.onNodeWithText("実行中").performClick()
        assertTrue(selected.isEmpty())
    }

    private val selected = mutableListOf<String>()

    @Test
    fun showsSnapshotInTwoColumnsWithoutStopOrCurve() {
        composeRule.setContent {
            NamedTheme {
                TrainingContent(
                    state = Loadable(
                        problem = ApiProblem.Unreachable,
                        snapshot = Snapshot(listOf(running, completed), "2026-11-30T21:05:00"),
                    ),
                    problemName = "解約の引き止め",
                    selectedJob = "j2",
                    curve = Loadable(value = curve),
                    stop = StopState(),
                    onRefresh = {}, onRefreshCurve = {}, onSelect = {}, onStop = { stopped += it },
                    onDismissStopProblem = {}, onOpenConnect = {},
                    sideBySide = true,
                )
            }
        }

        // 2 列でも, 帯と案内が表示され, 止める操作と曲線は表示されない
        composeRule.onNodeWithText("ML-Studio に接続できません。11/30 21:05 の時点の進捗です。").assertIsDisplayed()
        composeRule.onNodeWithText("接続するまで「学習を止める」は使えません。").assertIsDisplayed()
        composeRule.onAllNodesWithText("学習を止める").assertCountEquals(0)
        composeRule.onAllNodesWithText("同じ設定でやり直す").assertCountEquals(0)
        composeRule.onAllNodesWithText("loss の曲線").assertCountEquals(0)
    }

    // ここから: 2 つのジョブの曲線を重ねて比べる

    private fun showCompareScreen(otherAnswer: ApiResult<Curve>, restoration: StateRestorationTester? = null) {
        val viewModel = TrainingViewModel(
            clock = { 0L },
            loadJobs = { ApiResult.Ok(listOf(running, completed)) },
            stopJob = { ApiResult.Ok(running) },
        )
        val curveFactory = { job: String ->
            viewModelFactory { initializer { CurveViewModel { if (job == "j2") ApiResult.Ok(curve) else otherAnswer } } }
        }
        val content: @androidx.compose.runtime.Composable () -> Unit = {
            NamedTheme {
                TrainingScreen(
                    viewModel = viewModel,
                    problemName = "解約の引き止め",
                    curveViewModelFactory = curveFactory,
                    onOpenConnect = {},
                )
            }
        }
        if (restoration != null) restoration.setContent(content) else composeRule.setContent(content)
    }

    private fun startComparing() {
        composeRule.waitUntilCount(hasText("3 / 20"))
        composeRule.onNodeWithText("3 / 20").performScrollTo().performClick()
        composeRule.waitUntilCount(hasText("ほかの学習と比べる"))
        composeRule.onNodeWithText("ほかの学習と比べる").performScrollTo().performClick()
        composeRule.onNodeWithText("j1 (完了)").performClick()
    }

    @Test
    fun comparingShowsTwoJobsAndStopReturnsToOne() {
        showCompareScreen(ApiResult.Ok(curve))
        startComparing()

        // 相手の曲線は非同期で読むので, 凡例に表示されるのを待つ
        composeRule.waitUntilCount(hasText("j1 の 学習用の loss"))
        composeRule.onNodeWithText("11/30 21:05 の 学習用の loss").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("j1 の 検証用の loss").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithText("比べるのをやめる").performScrollTo().performClick()
        composeRule.onAllNodesWithText("j1 の 学習用の loss").assertCountEquals(0)
        composeRule.onNodeWithText("学習用の loss").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("ほかの学習と比べる").performScrollTo().assertIsDisplayed()
    }

    /** 比べる相手の曲線. 自分の曲線と値が違うので, 値の表示でどちらの値か区別できる. */
    private val partnerCurve = Curve(
        monitor = "valid/loss",
        series = listOf(
            CurveSeries("train/loss", listOf(listOf(1.0, 0.5), listOf(2.0, 0.4))),
            CurveSeries("valid/loss", listOf(listOf(1.0, 0.45), listOf(2.0, 0.35))),
        ),
    )

    /** 曲線の左の端 ([atRight] が false) か右の端を 1 回タップする. 画面の大きさに頼らない. */
    private fun tapChartAt(atRight: Boolean) {
        val chart = composeRule.onNode(hasContentDescription("loss の曲線のグラフ", substring = true))
        chart.performScrollTo()
        chart.performTouchInput { click(androidx.compose.ui.geometry.Offset(if (atRight) width - 3f else 2f, centerY)) }
        composeRule.mainClock.advanceTimeBy(1_000)
    }

    @Test
    fun comparingShowsPartnerNameAndBothJobsValuesInReadout() {
        showCompareScreen(ApiResult.Ok(partnerCurve))
        startComparing()
        composeRule.waitUntilCount(hasText("j1 の 学習用の loss"))
        composeRule.onNodeWithText("比べている学習: j1").performScrollTo().assertIsDisplayed()

        // 左の端はエポック 1. 2 つのジョブの値が並ぶ
        tapChartAt(atRight = false)
        composeRule.onNodeWithText("11/30 21:05 の 学習用の loss: 0.900").assertExists()
        composeRule.onNodeWithText("11/30 21:05 の 検証用の loss: 0.800").assertExists()
        composeRule.onNodeWithText("j1 の 学習用の loss: 0.500").assertExists()
        composeRule.onNodeWithText("j1 の 検証用の loss: 0.450").assertExists()

        // やめると, 1 つ目のジョブの値だけになる. 右の端 (エポック 2) の値で確認する
        composeRule.onNodeWithText("比べるのをやめる").performScrollTo().performClick()
        composeRule.onAllNodesWithText("比べている学習: j1").assertCountEquals(0)
        tapChartAt(atRight = true)
        composeRule.onNodeWithText("学習用の loss: 0.600").assertExists()
        composeRule.onAllNodesWithText("j1 の ", substring = true).assertCountEquals(0)
    }

    @Test
    fun comparingIsShownInSideBySideLayout() {
        // 比較の状態は引数で渡す. 横向きの配置でも比較の表示が現れることを確認する (状態が残ることは comparingSurvivesRestoration)
        val side = mutableStateOf(false)
        composeRule.setContent {
            NamedTheme {
                TrainingContent(
                    state = Loadable(value = listOf(running, completed)),
                    problemName = "解約の引き止め",
                    selectedJob = "j2",
                    curve = Loadable(value = curve),
                    stop = StopState(),
                    onRefresh = {}, onRefreshCurve = {}, onSelect = {}, onStop = {},
                    onDismissStopProblem = {}, onOpenConnect = {},
                    sideBySide = side.value,
                    compareJob = "j1",
                    compareCurve = Loadable(value = partnerCurve),
                )
            }
        }
        composeRule.onNodeWithText("比べている学習: j1").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("j1 の 学習用の loss").performScrollTo().assertIsDisplayed()

        composeRule.runOnIdle { side.value = true }

        composeRule.onNodeWithText("比べている学習: j1").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("j1 の 学習用の loss").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("11/30 21:05 の 学習用の loss").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun comparingSurvivesRestoration() {
        val tester = StateRestorationTester(composeRule)
        showCompareScreen(ApiResult.Ok(curve), tester)
        startComparing()
        composeRule.waitUntilCount(hasText("j1 の 学習用の loss"))

        tester.emulateSavedInstanceStateRestore()

        composeRule.waitUntilCount(hasText("j1 の 学習用の loss"))
        composeRule.onNodeWithText("比べるのをやめる").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun unreadablePartnerKeepsOriginalCurveAndTellsShortly() {
        showCompareScreen(ApiResult.Failed(ApiProblem.Unreachable))
        startComparing()

        composeRule.waitUntilCount(hasText("比べる学習の曲線を読み込めませんでした。元の曲線だけを表示しています。"))
        composeRule.onNodeWithText("学習用の loss").performScrollTo().assertIsDisplayed()
        composeRule.onAllNodesWithText("j1 の 学習用の loss").assertCountEquals(0)
    }

    private val older = completed.copy(job = "j0", epoch = EpochProgress(5.0, 5.0))

    @Test
    fun openingAnotherJobDropsPartner() {
        val viewModel = TrainingViewModel(
            clock = { 0L },
            loadJobs = { ApiResult.Ok(listOf(running, completed, older)) },
            stopJob = { ApiResult.Ok(running) },
        )
        val curveFactory = { _: String -> viewModelFactory { initializer { CurveViewModel { ApiResult.Ok(curve) } } } }
        composeRule.setContent {
            NamedTheme {
                TrainingScreen(viewModel, "解約の引き止め", curveFactory, onOpenConnect = {})
            }
        }
        composeRule.waitUntilCount(hasText("3 / 20"))
        composeRule.onNodeWithText("3 / 20").performClick()
        composeRule.waitUntilCount(hasText("ほかの学習と比べる"))
        composeRule.onNodeWithText("ほかの学習と比べる").performScrollTo().performClick()
        composeRule.onNodeWithText("j1 (完了)").performClick()
        composeRule.waitUntilCount(hasText("j1 の 学習用の loss"))

        composeRule.onNodeWithText("5 / 5").performClick()

        composeRule.waitUntilCount(hasText("ほかの学習と比べる"))
        composeRule.onAllNodesWithText("比べるのをやめる").assertCountEquals(0)
        composeRule.onAllNodesWithText("j1 の 学習用の loss").assertCountEquals(0)
    }

    @Test
    fun changingProblemDropsPartner() {
        fun model() = TrainingViewModel(
            clock = { 0L },
            loadJobs = { ApiResult.Ok(listOf(running, completed)) },
            stopJob = { ApiResult.Ok(running) },
        )
        val first = model()
        val second = model()
        val current = mutableStateOf(first)
        val curveFactory = { _: String -> viewModelFactory { initializer { CurveViewModel { ApiResult.Ok(curve) } } } }
        composeRule.setContent {
            NamedTheme {
                TrainingScreen(current.value, "解約の引き止め", curveFactory, onOpenConnect = {})
            }
        }
        composeRule.waitUntilCount(hasText("3 / 20"))
        composeRule.onNodeWithText("3 / 20").performClick()
        composeRule.waitUntilCount(hasText("ほかの学習と比べる"))
        composeRule.onNodeWithText("ほかの学習と比べる").performScrollTo().performClick()
        composeRule.onNodeWithText("j1 (完了)").performClick()
        composeRule.waitUntilCount(hasText("j1 の 学習用の loss"))

        // 別の問題へ替えて, 同じジョブを開き直す
        composeRule.runOnIdle {
            // 画面が再開したときの読み込みは起きないので, 替える先の一覧を先に読む
            second.refresh()
            current.value = second
        }
        composeRule.waitUntilCount(hasText("3 / 20"))
        composeRule.onNodeWithText("3 / 20").performClick()

        composeRule.waitUntilCount(hasText("ほかの学習と比べる"))
        composeRule.onAllNodesWithText("比べるのをやめる").assertCountEquals(0)
    }

    @Test
    fun partnerVanishingFromListDropsPartner() {
        val jobs = mutableStateOf(listOf(running, completed))
        val partner = mutableStateOf<String?>("j1")
        composeRule.setContent {
            NamedTheme {
                TrainingContent(
                    state = Loadable(value = jobs.value),
                    problemName = "解約の引き止め",
                    selectedJob = "j2",
                    curve = Loadable(value = curve),
                    stop = StopState(),
                    onRefresh = {}, onRefreshCurve = {}, onSelect = {}, onStop = {},
                    onDismissStopProblem = {}, onOpenConnect = {},
                    compareJob = partner.value,
                    compareCurve = Loadable(value = curve),
                    onCompare = { partner.value = it },
                )
            }
        }
        composeRule.onNodeWithText("比べるのをやめる").performScrollTo().assertIsDisplayed()

        composeRule.runOnIdle { jobs.value = listOf(running) }

        composeRule.waitUntil(5_000) { composeRule.runOnIdle { partner.value == null } }
    }

    @Test
    fun failedRefreshOfPartnerShowsNoticeAndRetries() {
        var retries = 0
        composeRule.setContent {
            NamedTheme {
                TrainingContent(
                    state = Loadable(value = listOf(running, completed)),
                    problemName = "解約の引き止め",
                    selectedJob = "j2",
                    curve = Loadable(value = curve),
                    stop = StopState(),
                    onRefresh = {}, onRefreshCurve = {}, onSelect = {}, onStop = {},
                    onDismissStopProblem = {}, onOpenConnect = {},
                    compareJob = "j1",
                    compareCurve = Loadable(value = curve, problem = ApiProblem.Unreachable),
                    onCompare = {},
                    onRefreshCompare = { retries++ },
                )
            }
        }
        composeRule.onNodeWithText("比べる学習の曲線を再読み込みできませんでした。前に読めた曲線を表示しています。")
            .performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("再読み込み").performScrollTo().performClick()
        composeRule.runOnIdle { assertEquals(1, retries) }
    }

    @Test
    fun retryIsDisabledWhileRefreshingFailedPartner() {
        composeRule.setContent {
            NamedTheme {
                TrainingContent(
                    state = Loadable(value = listOf(running, completed)),
                    problemName = "解約の引き止め",
                    selectedJob = "j2",
                    curve = Loadable(value = curve),
                    stop = StopState(),
                    onRefresh = {}, onRefreshCurve = {}, onSelect = {}, onStop = {},
                    onDismissStopProblem = {}, onOpenConnect = {},
                    compareJob = "j1",
                    compareCurve = Loadable(value = curve, problem = ApiProblem.Unreachable, loading = true),
                    onCompare = {},
                )
            }
        }
        composeRule.onNodeWithText("再読み込み").performScrollTo().assertIsNotEnabled()
        composeRule.onNodeWithText("比べる学習の曲線を読み込んでいます。").assertIsDisplayed()
        composeRule.onAllNodesWithText("比べる学習の曲線を再読み込みできませんでした。前に読めた曲線を表示しています。").assertCountEquals(0)
    }

    @Test
    fun loadingListDoesNotDropPartner() {
        val calls = mutableListOf<String?>()
        composeRule.setContent {
            NamedTheme {
                TrainingContent(
                    state = Loadable(loading = true),
                    problemName = "解約の引き止め",
                    selectedJob = "j2",
                    curve = Loadable(),
                    stop = StopState(),
                    onRefresh = {}, onRefreshCurve = {}, onSelect = {}, onStop = {},
                    onDismissStopProblem = {}, onOpenConnect = {},
                    compareJob = "j1",
                    onCompare = { calls += it },
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.runOnIdle { assertTrue(calls.isEmpty()) }
    }

    @Test
    fun partnerIsGoneAfterClosingAndReopeningCurve() {
        showCompareScreen(ApiResult.Ok(curve))
        startComparing()
        composeRule.waitUntilCount(hasText("j1 の 学習用の loss"))

        // 曲線を閉じる (selectedJob が null になる). 開き直すと比べる相手は残っていない
        composeRule.onNodeWithText("3 / 20").performClick()
        composeRule.onAllNodesWithText("loss の曲線").assertCountEquals(0)
        composeRule.onNodeWithText("3 / 20").performClick()

        composeRule.waitUntilCount(hasText("ほかの学習と比べる"))
        composeRule.onAllNodesWithText("比べるのをやめる").assertCountEquals(0)
    }

    @Test
    fun startingCompareClearsHiddenSeries() {
        showCompareScreen(ApiResult.Ok(curve))
        startComparing()
        composeRule.waitUntilCount(hasText("j1 の 検証用の loss"))
        composeRule.onNodeWithText("j1 の 検証用の loss").performScrollTo().performClick()
        composeRule.onNodeWithText("j1 の 検証用の loss").assertIsNotSelected()

        // やめてからもう一度同じ相手と比べ始めると, 隠した系列が全て表示される
        composeRule.onNodeWithText("比べるのをやめる").performScrollTo().performClick()
        composeRule.onNodeWithText("ほかの学習と比べる").performScrollTo().performClick()
        composeRule.onNodeWithText("j1 (完了)").performClick()

        composeRule.waitUntilCount(hasText("j1 の 検証用の loss"))
        composeRule.onNodeWithText("j1 の 検証用の loss").performScrollTo().assertIsSelected()
    }

    @Test
    fun hiddenSeriesWhileComparingSurviveRestoration() {
        val tester = StateRestorationTester(composeRule)
        showCompareScreen(ApiResult.Ok(curve), tester)
        startComparing()
        composeRule.waitUntilCount(hasText("j1 の 検証用の loss"))
        composeRule.onNodeWithText("j1 の 検証用の loss").performScrollTo().performClick()

        tester.emulateSavedInstanceStateRestore()

        composeRule.waitUntilCount(hasText("j1 の 検証用の loss"))
        composeRule.onNodeWithText("j1 の 検証用の loss").performScrollTo().assertIsNotSelected()
    }
}
