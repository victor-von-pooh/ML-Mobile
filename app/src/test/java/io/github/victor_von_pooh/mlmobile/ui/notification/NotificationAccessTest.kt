package io.github.victor_von_pooh.mlmobile.ui.notification

import org.junit.Assert.assertEquals
import org.junit.Test

/** 通知の許可の状態の決め方を確認する. */
class NotificationAccessTest {
    @Test
    fun grantedWhenEnabled() {
        for (canAsk in listOf(true, false)) for (asked in listOf(true, false)) {
            assertEquals(NotificationAccess.Granted, notificationAccess(enabled = true, canAsk = canAsk, asked = asked))
        }
    }

    @Test
    fun channelOffWhenOnlyTheChannelIsTurnedOff() {
        assertEquals(
            NotificationAccess.ChannelOff,
            notificationAccess(enabled = true, canAsk = true, asked = false, channelEnabled = false),
        )
        // アプリの通知が許されていなければ, チャネルの状態より許可の案内を先にする
        assertEquals(
            NotificationAccess.Ask,
            notificationAccess(enabled = false, canAsk = true, asked = false, channelEnabled = false),
        )
    }

    @Test
    fun asksOnceWhereAskingIsPossible() {
        assertEquals(NotificationAccess.Ask, notificationAccess(enabled = false, canAsk = true, asked = false))
    }

    @Test
    fun guidesToSettingsAfterRefusalOrWhereAskingIsNotPossible() {
        // ダイアログを表示して断られた後
        assertEquals(NotificationAccess.Denied, notificationAccess(enabled = false, canAsk = true, asked = true))
        // Android 12 以前で, 利用者が設定でオフにしているとき
        assertEquals(NotificationAccess.Denied, notificationAccess(enabled = false, canAsk = false, asked = false))
    }
}
