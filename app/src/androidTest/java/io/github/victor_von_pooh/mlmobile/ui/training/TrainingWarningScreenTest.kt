package io.github.victor_von_pooh.mlmobile.ui.training

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.victor_von_pooh.mlmobile.data.EpochProgress
import io.github.victor_von_pooh.mlmobile.data.RunningJob
import io.github.victor_von_pooh.mlmobile.data.TrainingJob
import io.github.victor_von_pooh.mlmobile.ui.common.Loadable
import io.github.victor_von_pooh.mlmobile.NamedTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** 学習の警告が, 実行中の学習のカードと学習のジョブのカードに, アイコンと文で表示されること, 読み上げられることを確認する. */
@RunWith(AndroidJUnit4::class)
class TrainingWarningScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    private fun job(id: String, warning: String?) =
        TrainingJob(job = id, state = "running", stateName = "実行中", epoch = EpochProgress(3.0, 20.0), elapsedSec = 125.0, warning = warning)

    private fun showRunning(vararg jobs: TrainingJob) {
        composeRule.setContent {
            NamedTheme {
                RunningJobsContent(
                    state = Loadable(value = jobs.map { RunningJob("p-${it.job}", "問題 ${it.job}", it) }),
                    failed = 0,
                    nowMs = 0L,
                    onOpen = {},
                    onRetry = {},
                    onOpenConnect = {},
                )
            }
        }
    }

    private fun showJobs(vararg jobs: TrainingJob) {
        composeRule.setContent {
            NamedTheme {
                TrainingContent(
                    state = Loadable(value = jobs.toList()),
                    problemName = "解約の引き止め",
                    selectedJob = null,
                    curve = Loadable(),
                    stop = StopState(),
                    onRefresh = {}, onRefreshCurve = {}, onSelect = {}, onStop = {},
                    onDismissStopProblem = {}, onOpenConnect = {},
                )
            }
        }
    }

    @Test
    fun runningCardShowsNotFiniteWarningAndSpeaksIt() {
        showRunning(job("a", "loss_not_finite"))

        composeRule.onNodeWithText("loss が NaN か無限大になりました。").assertIsDisplayed()
        // 読み上げは「警告: 」を付けた文
        composeRule.onNode(hasContentDescription("警告: loss が NaN か無限大になりました", substring = true)).assertIsDisplayed()
    }

    @Test
    fun runningCardShowsStalledWarning() {
        showRunning(job("a", "loss_stalled"))

        composeRule.onNodeWithText("loss が下がっていません。").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("警告: loss が下がっていません。", substring = true).assertIsDisplayed()
    }

    @Test
    fun runningCardsShowWarningOnlyOnTheJobThatHasIt() {
        showRunning(job("a", "loss_stalled"), job("b", "none"), job("c", null), job("d", "from_the_future"))

        assertEquals(1, composeRule.onAllNodesWithText("loss が下がっていません。").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText("loss が NaN か無限大になりました。").fetchSemanticsNodes().size)
    }

    @Test
    fun jobCardShowsWarning() {
        showJobs(job("a", "loss_not_finite"))

        composeRule.onNodeWithText("loss が NaN か無限大になりました。").assertIsDisplayed()
        composeRule.onNode(hasContentDescription("警告: loss が NaN か無限大になりました", substring = true)).assertIsDisplayed()
    }

    @Test
    fun jobCardShowsNothingWithoutWarning() {
        // warning を返さない古い ML-Studio
        showJobs(job("a", null))

        assertEquals(0, composeRule.onAllNodesWithText("loss が NaN か無限大になりました。").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText("loss が下がっていません。").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText("警告", substring = true).fetchSemanticsNodes().size)
    }
}
