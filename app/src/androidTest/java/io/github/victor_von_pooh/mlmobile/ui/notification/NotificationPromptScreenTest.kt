package io.github.victor_von_pooh.mlmobile.ui.notification

import androidx.compose.material3.Text
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.victor_von_pooh.mlmobile.data.EpochProgress
import io.github.victor_von_pooh.mlmobile.data.RunningJob
import io.github.victor_von_pooh.mlmobile.data.Snapshot
import io.github.victor_von_pooh.mlmobile.data.TrainingJob
import io.github.victor_von_pooh.mlmobile.ui.common.Loadable
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme
import io.github.victor_von_pooh.mlmobile.ui.training.RunningJobsContent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 学習のタブの通知の案内を確認する. 案内は「実行中の学習」の欄で, 動いている学習のカードの下にだけ出る.
 * 電車の中などで進み具合を見る人の, 毎回見る所を押し下げないため.
 */
@RunWith(AndroidJUnit4::class)
class NotificationPromptScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val running = RunningJob(
        "p1", "解約の引き止め",
        TrainingJob("job-a", "running", stateName = "実行中", epoch = EpochProgress(3.0, 20.0), elapsedSec = 125.0),
    )

    private fun showSection(state: Loadable<List<RunningJob>>) {
        composeRule.setContent {
            MLMobileTheme {
                RunningJobsContent(
                    state = state,
                    failed = 0,
                    nowMs = 0L,
                    onOpen = {},
                    onRetry = {},
                    onOpenConnect = {},
                    notificationPrompt = { Text("通知の案内") },
                )
            }
        }
    }

    @Test
    fun promptSitsBelowRunningJobs() {
        showSection(Loadable(value = listOf(running)))

        val card = composeRule.onNode(hasText("解約の引き止め", substring = true) and hasClickAction())
        val prompt = composeRule.onNodeWithText("通知の案内")
        prompt.assertIsDisplayed()
        // 動いている学習のカードより下にある
        assertTrue(prompt.fetchSemanticsNode().positionInRoot.y > card.fetchSemanticsNode().positionInRoot.y)
    }

    @Test
    fun noPromptWithoutRunningJobs() {
        showSection(Loadable(value = emptyList()))

        composeRule.onNodeWithText("実行中の学習はありません。").assertIsDisplayed()
        composeRule.onNodeWithText("通知の案内").assertDoesNotExist()
    }

    @Test
    fun noPromptWhileShowingSavedList() {
        showSection(Loadable(snapshot = Snapshot(listOf(running), "2026-12-11T20:00:00+09:00")))

        composeRule.onNodeWithText("通知の案内").assertDoesNotExist()
    }

    @Test
    fun askCardOffersAllowAndLater() {
        var allowed = 0
        var later = 0
        composeRule.setContent {
            MLMobileTheme {
                NotificationPromptCard(NotificationPrompt.Ask, onAllow = { allowed++ }, onLater = { later++ }, onClose = {})
            }
        }

        composeRule.onNodeWithText("許可すると、学習が終わったときに通知します。").assertIsDisplayed()
        // エミルの絵は文の横に出るが, 飾りなので読み上げない (説明の文を持たない)
        val emil = composeRule.onNodeWithTag(EMIL_TAG, useUnmergedTree = true)
        emil.assertIsDisplayed()
        emil.assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription))
        composeRule.onNode(hasText("通知を許可する") and hasClickAction()).performClick()
        composeRule.onNode(hasText("今はしない") and hasClickAction()).performClick()
        assertEquals(1, allowed)
        assertEquals(1, later)
    }

    @Test
    fun declinedCardTellsWhereToAllowAndCloses() {
        var closed = 0
        composeRule.setContent {
            MLMobileTheme {
                NotificationPromptCard(NotificationPrompt.Declined, onAllow = {}, onLater = {}, onClose = { closed++ })
            }
        }

        composeRule.onNodeWithText("右上の歯車のボタンで設定を開き、「通知を許可する」を押してください。", substring = true).assertIsDisplayed()
        composeRule.onNode(hasText("通知を許可する")).assertDoesNotExist()
        // エミルは通知することを知らせる案内にだけ置く (断った後の案内には置かない)
        composeRule.onNodeWithTag(EMIL_TAG, useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNode(hasText("閉じる") and hasClickAction()).performClick()
        assertEquals(1, closed)
    }

    @Test
    fun noneShowsNothing() {
        composeRule.setContent {
            MLMobileTheme {
                NotificationPromptCard(NotificationPrompt.None, onAllow = {}, onLater = {}, onClose = {})
            }
        }

        composeRule.onNodeWithText("許可すると、学習が終わったときに通知します。").assertDoesNotExist()
        composeRule.onNodeWithText("閉じる").assertDoesNotExist()
    }
}
