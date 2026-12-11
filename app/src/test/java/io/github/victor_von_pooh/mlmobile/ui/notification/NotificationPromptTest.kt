package io.github.victor_von_pooh.mlmobile.ui.notification

import io.github.victor_von_pooh.mlmobile.data.SettingsStore
import io.github.victor_von_pooh.mlmobile.testing.MemoryDataStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 学習のタブの通知の案内の出し方と, 求め終えたかの保存を確認する. */
class NotificationPromptTest {
    @Test
    fun asksOnlyBeforeAskingAndOnlyWhereTheDialogCanShow() {
        assertEquals(NotificationPrompt.Ask, notificationPrompt(NotificationAccess.Ask, done = false, justDeclined = false))
        // 求め終えたら, アプリを開き直しても学習のタブでは求めない
        assertEquals(NotificationPrompt.None, notificationPrompt(NotificationAccess.Ask, done = true, justDeclined = false))
        // 端末の設定で自分でオフにした人には, 学習のタブでは求めない (設定の画面にだけ案内を残す)
        assertEquals(NotificationPrompt.None, notificationPrompt(NotificationAccess.Denied, done = false, justDeclined = false))
        assertEquals(NotificationPrompt.None, notificationPrompt(NotificationAccess.ChannelOff, done = false, justDeclined = false))
    }

    @Test
    fun tellsWhereToAllowOnlyRightAfterDeclining() {
        assertEquals(NotificationPrompt.Declined, notificationPrompt(NotificationAccess.Denied, done = true, justDeclined = true))
        assertEquals(NotificationPrompt.Declined, notificationPrompt(NotificationAccess.Ask, done = true, justDeclined = true))
    }

    @Test
    fun showsNothingOnceAllowed() {
        for (done in listOf(true, false)) for (justDeclined in listOf(true, false)) {
            assertEquals(NotificationPrompt.None, notificationPrompt(NotificationAccess.Granted, done, justDeclined))
        }
    }

    @Test
    fun remembersThatThePromptWasDone() = runTest {
        val store = SettingsStore(MemoryDataStore())
        assertFalse(store.notificationPromptDone.first())

        store.setNotificationPromptDone()

        assertTrue(store.notificationPromptDone.first())
    }
}
