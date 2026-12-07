package io.github.victor_von_pooh.mlmobile.ui.notification

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** 通知の許可を求める部品の見た目を, 許可のダイアログや設定に頼らずに確認する. */
@RunWith(AndroidJUnit4::class)
class NotificationPermissionTest {
    @get:Rule
    val composeRule = createComposeRule()

    private var requested = 0
    private var openedSettings = 0

    private fun show(access: NotificationAccess) {
        composeRule.setContent {
            MLMobileTheme {
                NotificationPermissionCard(
                    access = access,
                    onRequest = { requested++ },
                    onOpenSettings = { openedSettings++ },
                )
            }
        }
    }

    @Test
    fun askShowsReasonAndRequestsOnlyWhenPressed() {
        show(NotificationAccess.Ask)

        // 理由を先に書き, タップされたときだけ許可のダイアログを表示する (開いただけでは表示しない)
        composeRule.onNodeWithText("学習が終わったときに通知します。", substring = true).assertIsDisplayed()
        // 許可していない間に終わった学習は後から通知されないことも案内する
        composeRule.onNodeWithText("後から通知できません", substring = true).assertIsDisplayed()
        assertEquals(0, requested)

        composeRule.onNode(hasText("通知を許可する") and hasClickAction()).performClick()

        assertEquals(1, requested)
        assertEquals(0, openedSettings)
    }

    @Test
    fun deniedGuidesToSettings() {
        show(NotificationAccess.Denied)

        composeRule.onNodeWithText("通知が許可されていないので", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("後から通知できません", substring = true).assertIsDisplayed()
        composeRule.onNode(hasText("通知を許可する")).assertDoesNotExist()

        composeRule.onNode(hasText("通知の設定を開く") and hasClickAction()).performClick()

        assertEquals(1, openedSettings)
        assertEquals(0, requested)
    }

    @Test
    fun channelOffGuidesToSettings() {
        show(NotificationAccess.ChannelOff)

        composeRule.onNodeWithText("「学習の終わり」の通知がオフになっているので", substring = true).assertIsDisplayed()
        composeRule.onNode(hasText("通知を許可する")).assertDoesNotExist()

        composeRule.onNode(hasText("通知の設定を開く") and hasClickAction()).performClick()

        assertEquals(1, openedSettings)
        assertEquals(0, requested)
    }

    @Test
    fun grantedShowsNothing() {
        show(NotificationAccess.Granted)

        composeRule.onNode(hasText("通知を許可する")).assertDoesNotExist()
        composeRule.onNode(hasText("通知の設定を開く")).assertDoesNotExist()
    }
}
