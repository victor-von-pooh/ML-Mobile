package io.github.victor_von_pooh.mlmobile.ui.training

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.victor_von_pooh.mlmobile.data.EpochProgress
import io.github.victor_von_pooh.mlmobile.data.TrainingJob
import io.github.victor_von_pooh.mlmobile.ui.common.Loadable
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 早期終了で止まった学習のカードに, 状態の横の「早期終了」と 1 行の文が表示され, 読み上げられることを確認する.
 * 50 エポックの予定が 25 エポックで「完了」になったとき, 途中で落ちたのではないと分かるようにするため.
 */
@RunWith(AndroidJUnit4::class)
class EarlyStopScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    private fun job(id: String, earlyStop: String?) = TrainingJob(
        job = id,
        state = "completed",
        startedAt = "2026-11-30T19:00:00",
        finishedAt = "2026-11-30T19:35:00",
        epoch = EpochProgress(25.0, 50.0),
        elapsedSec = 2100.0,
        earlyStopJson = earlyStop?.let { Json.parseToJsonElement(it) as JsonElement },
    )

    private fun show(vararg jobs: TrainingJob) {
        composeRule.setContent {
            MLMobileTheme {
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
    fun showsLabelAndSentenceWithBestEpochAndMode() {
        show(job("a", """{"epoch": 25, "best_epoch": 15, "monitor": "valid/loss", "mode": "min"}"""))

        val sentence = "「検証の損失 (小さいほど良い)」の最良は 15 エポック目で、その後良くならなかったので 25 エポックで止めました。"
        composeRule.onNodeWithText("早期終了").assertIsDisplayed()
        composeRule.onNodeWithText(sentence).assertIsDisplayed()
        // カードは 1 つにまとめて読むので, 状態, 「早期終了」, 文が同じ欄の読み上げに入る
        composeRule.onNode(hasContentDescription("完了", substring = true) and hasContentDescription("早期終了", substring = true))
            .assertIsDisplayed()
        composeRule.onNode(hasContentDescription(sentence, substring = true)).assertIsDisplayed()
    }

    @Test
    fun showsSentenceWithMonitorOnly() {
        show(job("a", """{"epoch": 25, "best_epoch": null, "monitor": "acc", "mode": "max"}"""))

        composeRule.onNodeWithText("「acc (大きいほど良い)」が良くならなかったので、25 エポックで止めました。").assertIsDisplayed()
    }

    @Test
    fun showsSentenceWithoutMonitor() {
        show(job("a", """{"epoch": 25, "best_epoch": null, "monitor": null, "mode": null}"""))

        composeRule.onNodeWithText("早期終了").assertIsDisplayed()
        composeRule.onNodeWithText("指標が良くならなかったので、25 エポックで止めました。").assertIsDisplayed()
    }

    @Test
    fun showsNothingWithoutEarlyStop() {
        // early_stop が null の学習と, 項目を返さない古い ML-Studio の学習は, 今までどおりの表示
        show(job("a", "null"), job("b", null))

        assertEquals(2, composeRule.onAllNodesWithText("完了").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText("早期終了").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText("止めました", substring = true).fetchSemanticsNodes().size)
    }
}
