package io.github.victor_von_pooh.mlmobile.ui.training

import android.Manifest
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import io.github.victor_von_pooh.mlmobile.AppContainer
import io.github.victor_von_pooh.mlmobile.data.ApiProblem
import io.github.victor_von_pooh.mlmobile.data.ApiResult
import io.github.victor_von_pooh.mlmobile.data.Curve
import io.github.victor_von_pooh.mlmobile.data.CurveSeries
import io.github.victor_von_pooh.mlmobile.data.EpochProgress
import io.github.victor_von_pooh.mlmobile.data.RunningJobs
import io.github.victor_von_pooh.mlmobile.data.RunningJob
import io.github.victor_von_pooh.mlmobile.data.TrainingJob
import io.github.victor_von_pooh.mlmobile.ui.main.MainScreen
import io.github.victor_von_pooh.mlmobile.ui.main.MainViewModel
import io.github.victor_von_pooh.mlmobile.ui.main.SelectedProblem
import io.github.victor_von_pooh.mlmobile.ui.main.WidthClass
import io.github.victor_von_pooh.mlmobile.ui.main.waitUntilCount
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** 学習のタブの上の「実行中の学習」の欄を確認する. */
@RunWith(AndroidJUnit4::class)
class RunningJobsTest {
    /**
     * 通知を許可しておく. 未許可だと学習のタブの先頭に権限の案内が出て, 確認したい表示が画面の外に押し出されることがある
     * (API 33 以降のエミュレータは既定で未許可).
     */
    @get:Rule(order = 0)
    val permission: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS)

    @get:Rule(order = 1)
    val composeRule = createComposeRule()

    private val container = AppContainer(InstrumentationRegistry.getInstrumentation().targetContext)

    private val jobA = TrainingJob("job-a", "running", epoch = EpochProgress(3.0, 20.0), elapsedSec = 125.0)
    private val jobB = TrainingJob("job-b", "finishing", epoch = EpochProgress(10.0, 10.0), elapsedSec = 900.0)
    private val curve = Curve(series = listOf(CurveSeries("train/loss", listOf(listOf(1.0, 0.9), listOf(2.0, 0.6)))))
    private val curveLoadedFor = CopyOnWriteArrayList<String>()

    private fun runningFactory(result: ApiResult<RunningJobs>): ViewModelProvider.Factory = viewModelFactory {
        initializer { RunningJobsViewModel(loadRunning = { result }, clock = { 0L }) }
    }

    /** 問題ごとに, その問題の実行中のジョブの 1 件だけを返す学習のタブの ViewModel の作り方. */
    private val trainingFactory: (String) -> ViewModelProvider.Factory = { problem ->
        val job = if (problem == "p1") jobA else jobB
        viewModelFactory {
            initializer {
                TrainingViewModel(clock = { 0L }, loadJobs = { ApiResult.Ok(listOf(job)) }, stopJob = { error("止めない") })
            }
        }
    }

    private val curveFactory: (String) -> ViewModelProvider.Factory = { job ->
        viewModelFactory {
            initializer {
                CurveViewModel {
                    curveLoadedFor += job
                    ApiResult.Ok(curve)
                }
            }
        }
    }

    private fun show(mainViewModel: MainViewModel, running: ApiResult<RunningJobs>) {
        composeRule.setContent {
            MLMobileTheme {
                MainScreen(
                    container = container,
                    widthClass = WidthClass.Compact,
                    onOpenConnect = {},
                    onOpenSettings = {},
                    mainViewModel = mainViewModel,
                    runningJobsViewModelFactory = runningFactory(running),
                    trainingViewModelFactory = trainingFactory,
                    curveViewModelFactory = curveFactory,
                )
            }
        }
        composeRule.onNodeWithText("学習").performClick()
    }

    @Test
    fun opensCurveOfPressedJobAfterSelectingItsProblem() {
        val mainViewModel = MainViewModel(SavedStateHandle())
        // 1 つ目の問題を選んでいても, 2 つ目の問題の実行中の学習をタップできる
        mainViewModel.select(SelectedProblem("p1", "解約の引き止め"))
        val running = RunningJobs(
            listOf(RunningJob("p1", "解約の引き止め", jobA), RunningJob("p2", "図形の仕分け", jobB)),
        )
        show(mainViewModel, ApiResult.Ok(running))

        val card = hasText("図形の仕分け", substring = true) and hasClickAction()
        composeRule.waitUntilCount(card)
        composeRule.onNode(card).performClick()

        composeRule.waitUntil(5_000) { mainViewModel.selected.value == SelectedProblem("p2", "図形の仕分け") }
        composeRule.waitUntil(5_000) { "job-b" in curveLoadedFor }
        composeRule.waitUntilCount(hasText("損失の曲線"))
        composeRule.waitForIdle()
        // タップしたジョブの曲線だけを, 1 回だけ読む
        assertEquals(listOf("job-b"), curveLoadedFor.toList())
        assertEquals(null, mainViewModel.requestedJob.value)
    }

    @Test
    fun opensAnotherJobOfSameProblemAfterPressingOne() {
        val mainViewModel = MainViewModel(SavedStateHandle())
        mainViewModel.select(SelectedProblem("p1", "解約の引き止め"))
        val jobA2 = TrainingJob("job-a2", "running", epoch = EpochProgress(1.0, 20.0), elapsedSec = 30.0)
        val running = RunningJobs(
            listOf(RunningJob("p1", "解約の引き止め", jobA), RunningJob("p1", "解約の引き止め", jobA2)),
        )
        // 同じ問題の 2 つのジョブを学習の一覧に表示する
        val twoJobs: (String) -> ViewModelProvider.Factory = {
            viewModelFactory {
                initializer {
                    TrainingViewModel(clock = { 0L }, loadJobs = { ApiResult.Ok(listOf(jobA, jobA2)) }, stopJob = { error("止めない") })
                }
            }
        }
        composeRule.setContent {
            MLMobileTheme {
                MainScreen(
                    container = container,
                    widthClass = WidthClass.Compact,
                    onOpenConnect = {},
                    onOpenSettings = {},
                    mainViewModel = mainViewModel,
                    runningJobsViewModelFactory = runningFactory(ApiResult.Ok(running)),
                    trainingViewModelFactory = twoJobs,
                    curveViewModelFactory = curveFactory,
                )
            }
        }
        composeRule.onNodeWithText("学習").performClick()

        val cards = hasText("解約の引き止め", substring = true) and hasClickAction()
        composeRule.waitUntilCount(cards, 2)
        // 並びは開始時刻が無いので, ジョブの識別子の順 (job-a, job-a2)
        composeRule.onAllNodes(cards)[0].performClick()
        composeRule.waitUntil(5_000) { "job-a" in curveLoadedFor }
        composeRule.onAllNodes(cards)[1].performClick()
        composeRule.waitUntil(5_000) { "job-a2" in curveLoadedFor }
        assertEquals(listOf("job-a", "job-a2"), curveLoadedFor.toList())
    }

    @Test
    fun showsRunningJobsWithoutSelectedProblemAndOpensCurve() {
        val mainViewModel = MainViewModel(SavedStateHandle())
        show(mainViewModel, ApiResult.Ok(RunningJobs(listOf(RunningJob("p1", "解約の引き止め", jobA)))))

        val card = hasText("解約の引き止め", substring = true) and hasClickAction()
        composeRule.waitUntilCount(card)
        composeRule.onNode(card).performClick()

        composeRule.waitUntil(5_000) { mainViewModel.selected.value == SelectedProblem("p1", "解約の引き止め") }
        composeRule.waitUntil(5_000) { "job-a" in curveLoadedFor }
    }

    @Test
    fun showsShortNoticeWhenNothingIsRunning() {
        show(MainViewModel(SavedStateHandle()), ApiResult.Ok(RunningJobs(emptyList())))

        composeRule.waitUntilCount(hasText("実行中の学習はありません"))
        composeRule.onNodeWithText("実行中の学習はありません").assertIsDisplayed()
    }

    @Test
    fun showsFailedCountAndOtherProblems() {
        val running = RunningJobs(listOf(RunningJob("p1", "解約の引き止め", jobA)), failed = 1)
        show(MainViewModel(SavedStateHandle()), ApiResult.Ok(running))

        composeRule.waitUntilCount(hasText("1 件の問題で学習の一覧を読み込めませんでした", substring = true))
        composeRule.onNodeWithText("解約の引き止め", substring = true).assertIsDisplayed()
    }

    @Test
    fun showsTruncatedNoticeWithoutFailedCount() {
        val running = RunningJobs(listOf(RunningJob("p1", "解約の引き止め", jobA)), truncated = true)
        show(MainViewModel(SavedStateHandle()), ApiResult.Ok(running))

        composeRule.waitUntilCount(hasText("新しい 50 件だけを表示しています"))
        composeRule.onNodeWithText("新しい 50 件だけを表示しています").assertIsDisplayed()
        composeRule.onNodeWithText("学習の一覧を読み込めませんでした", substring = true).assertDoesNotExist()
    }

    @Test
    fun showsProblemPanelWhenCannotRead() {
        show(MainViewModel(SavedStateHandle()), ApiResult.Failed(ApiProblem.Unreachable))

        composeRule.waitUntilCount(hasText("再読み込み"))
    }
}
