package io.github.victor_von_pooh.mlmobile.ui.main

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.victor_von_pooh.mlmobile.AppContainer
import io.github.victor_von_pooh.mlmobile.data.ApiResult
import io.github.victor_von_pooh.mlmobile.data.Curve
import io.github.victor_von_pooh.mlmobile.data.CurveSeries
import io.github.victor_von_pooh.mlmobile.data.EpochProgress
import io.github.victor_von_pooh.mlmobile.data.TrainingJob
import io.github.victor_von_pooh.mlmobile.notification.TrainingOpenRequest
import io.github.victor_von_pooh.mlmobile.notification.TrainingOpenRequests
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme
import io.github.victor_von_pooh.mlmobile.ui.training.CurveViewModel
import io.github.victor_von_pooh.mlmobile.ui.training.TrainingViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CopyOnWriteArrayList

/** 学習の終わりの通知をタップしたとき, 通知のジョブの loss の曲線まで開くことを確認する. */
@RunWith(AndroidJUnit4::class)
class NotificationOpensJobTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val container = AppContainer(InstrumentationRegistry.getInstrumentation().targetContext)
    private val requests = TrainingOpenRequests()
    private val mainViewModel = MainViewModel(SavedStateHandle())
    private val curveLoadedFor = CopyOnWriteArrayList<String>()
    private val curve = Curve(series = listOf(CurveSeries("train/loss", listOf(listOf(1.0, 0.9), listOf(2.0, 0.6)))))

    /** どの問題でも, 完了したジョブ 1 件 (job-a) だけを返す学習のタブの ViewModel の作り方. */
    private val trainingFactory: (String) -> ViewModelProvider.Factory = {
        viewModelFactory {
            initializer {
                TrainingViewModel(
                    clock = { 0L },
                    loadJobs = { ApiResult.Ok(listOf(TrainingJob("job-a", "completed", stateName = "完了", epoch = EpochProgress(20.0, 20.0)))) },
                    stopJob = { error("止めない") },
                )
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

    private fun show() {
        composeRule.setContent {
            MLMobileTheme {
                MainScreen(
                    container = container,
                    widthClass = WidthClass.Compact,
                    onOpenConnect = {},
                    onOpenSettings = {},
                    openRequests = requests,
                    mainViewModel = mainViewModel,
                    trainingViewModelFactory = trainingFactory,
                    curveViewModelFactory = curveFactory,
                )
            }
        }
    }

    @Test
    fun opensCurveOfNotifiedJob() {
        show()
        composeRule.runOnIdle { requests.post(TrainingOpenRequest("p1", "解約の引き止め", "job-a")) }

        composeRule.waitUntil(5_000) { "job-a" in curveLoadedFor }
        composeRule.waitUntil(5_000) { requests.request.value == null && mainViewModel.requestedJob.value == null }
        assertEquals(SelectedProblem("p1", "解約の引き止め"), mainViewModel.selected.value)
        // 曲線の欄の見出しが表示される (一覧は非同期で表示されるので待つ)
        composeRule.waitUntilCount(hasText("loss の曲線"))
    }

    @Test
    fun opensCurveEvenWhenAnotherProblemIsSelected() {
        show()
        composeRule.runOnIdle { mainViewModel.select(SelectedProblem("p0", "図形の仕分け")) }
        composeRule.runOnIdle { requests.post(TrainingOpenRequest("p1", "解約の引き止め", "job-a")) }

        composeRule.waitUntil(5_000) { "job-a" in curveLoadedFor }
        assertEquals(SelectedProblem("p1", "解約の引き止め"), mainViewModel.selected.value)
    }

    @Test
    fun opensOnlyTrainingTabWhenJobIsMissingFromList() {
        show()
        composeRule.runOnIdle { requests.post(TrainingOpenRequest("p1", "解約の引き止め", "job-gone")) }

        // 一覧に無いジョブでも落ちず, 学習のタブを開いて要求は空になる
        composeRule.waitUntil(5_000) { requests.request.value == null && mainViewModel.requestedJob.value == null }
        composeRule.onNodeWithText("学習の進捗").assertIsDisplayed()
        composeRule.onNodeWithText("loss の曲線").assertDoesNotExist()
        assertEquals("p1", mainViewModel.selected.value?.id)
    }

    @Test
    fun opensOnlyTrainingTabWithoutJob() {
        show()
        composeRule.runOnIdle { requests.post(TrainingOpenRequest("p1", "解約の引き止め")) }

        composeRule.waitUntil(5_000) { requests.request.value == null }
        composeRule.onNodeWithText("学習の進捗").assertIsDisplayed()
        assertEquals(SelectedProblem("p1", "解約の引き止め"), mainViewModel.selected.value)
        assertTrue(curveLoadedFor.isEmpty())
    }
}
