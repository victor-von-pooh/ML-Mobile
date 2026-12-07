package io.github.victor_von_pooh.mlmobile.ui.settings

import io.github.victor_von_pooh.mlmobile.ui.connect.ForgetNotice
import io.github.victor_von_pooh.mlmobile.ui.connect.ForgetNotices
import io.github.victor_von_pooh.mlmobile.data.CheckInterval
import io.github.victor_von_pooh.mlmobile.data.Connection
import io.github.victor_von_pooh.mlmobile.data.ConnectionStore
import io.github.victor_von_pooh.mlmobile.data.NotificationKinds
import io.github.victor_von_pooh.mlmobile.data.QuietHours
import io.github.victor_von_pooh.mlmobile.data.SettingsStore
import io.github.victor_von_pooh.mlmobile.notification.TrainingEventsScheduler
import io.github.victor_von_pooh.mlmobile.testing.FakeTokenCipher
import io.github.victor_von_pooh.mlmobile.testing.HookedDataStore
import io.github.victor_von_pooh.mlmobile.testing.MemoryDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 呼ばれ方を記録する, 確認の仕事の登録の偽物 (WorkManager は端末が無いと動かないため). */
private class FakeScheduler : TrainingEventsScheduler {
    /** 呼ばれた順の記録. 登録は「間隔, 入れ替えか」, 取り消しは "cancel". */
    val calls = mutableListOf<String>()

    override fun schedule(interval: CheckInterval, replace: Boolean) {
        calls += "schedule(${interval.minutes}, replace=$replace)"
    }

    override suspend fun checkSoon() {
        calls += "checkSoon"
    }

    override fun cancel() {
        calls += "cancel"
    }
}

/** 設定の画面の動きを確認する. 値の保存と, 確認の仕事の登録の呼ばれ方. */
@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {
    private val dataStore = MemoryDataStore()
    private val settings = SettingsStore(dataStore)
    private val connections = ConnectionStore(MemoryDataStore(), FakeTokenCipher())
    private val scheduler = FakeScheduler()

    @Before
    fun setUp() {
        // viewModelScope は Dispatchers.Main を使うので, 単体テストではスレッドに頼らないものに替える
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private val notices = ForgetNotices()

    private fun viewModel() = SettingsViewModel(settings, connections, scheduler, notices)

    @Test
    fun defaultsAreOnAndFifteenMinutes() = runTest {
        assertTrue(settings.notificationsEnabled.first())
        assertEquals(CheckInterval.Minutes15, settings.checkInterval.first())
    }

    @Test
    fun turningOffCancelsWorkAndSaves() = runTest {
        val viewModel = viewModel()

        viewModel.setNotificationsEnabled(false)

        assertEquals(listOf("cancel"), scheduler.calls)
        assertFalse(settings.notificationsEnabled.first())
    }

    @Test
    fun turningOnSchedulesWithSavedInterval() = runTest {
        settings.setCheckInterval(CheckInterval.Hour1)
        settings.setNotificationsEnabled(false)
        val viewModel = viewModel()

        viewModel.setNotificationsEnabled(true)

        assertEquals(listOf("schedule(60, replace=true)"), scheduler.calls)
        assertTrue(settings.notificationsEnabled.first())
    }

    @Test
    fun changingIntervalReschedulesAndSaves() = runTest {
        val viewModel = viewModel()

        viewModel.setCheckInterval(CheckInterval.Hours3)

        assertEquals(listOf("schedule(180, replace=true)"), scheduler.calls)
        assertEquals(CheckInterval.Hours3, settings.checkInterval.first())
    }

    @Test
    fun intervalCanBeSetTo30MinutesAndBackTo15() = runTest {
        val viewModel = viewModel()

        viewModel.setCheckInterval(CheckInterval.Minutes30)
        viewModel.setCheckInterval(CheckInterval.Minutes15)

        assertEquals(listOf("schedule(30, replace=true)", "schedule(15, replace=true)"), scheduler.calls)
        assertEquals(CheckInterval.Minutes15, settings.checkInterval.first())
    }

    @Test
    fun changingIntervalWhileOffOnlySaves() = runTest {
        settings.setNotificationsEnabled(false)
        val viewModel = viewModel()

        viewModel.setCheckInterval(CheckInterval.Minutes30)

        // 通知をオフにしている間は仕事を登録しない. 値だけ保存し, オンにしたときに使う
        assertTrue(scheduler.calls.isEmpty())
        assertEquals(CheckInterval.Minutes30, settings.checkInterval.first())
    }

    @Test
    fun quietHoursAreOffByDefaultAndSaveWithoutTouchingScheduler() = runTest {
        val viewModel = viewModel()
        assertEquals(QuietHours(), settings.quietHours.first())

        viewModel.setQuietStart(22 * 60 + 30)
        viewModel.setQuietEnd(6 * 60)
        viewModel.setQuietEnabled(true)

        // 確認のたびに設定を読むので, 仕事は登録し直さない
        assertTrue(scheduler.calls.isEmpty())
        assertEquals(QuietHours(true, 22 * 60 + 30, 6 * 60), viewModel.state.first { it.quietHours.enabled }.quietHours)
        assertEquals(QuietHours(true, 22 * 60 + 30, 6 * 60), SettingsStore(dataStore).quietHours.first())
    }

    @Test
    fun outOfRangeQuietMinutesAreClamped() = runTest {
        settings.setQuietStart(99999)
        settings.setQuietEnd(-5)

        assertEquals(QuietHours(false, 24 * 60 - 1, 0), settings.quietHours.first())
    }

    @Test
    fun outOfRangeSavedQuietMinutesFallBackToDefaultOnRead() = runTest {
        // 保存の関数を使わず, DataStore に範囲の外の値を直接書く (書き換わった, 壊れたファイル)
        dataStore.edit {
            it[booleanPreferencesKey("quiet_enabled")] = true
            it[intPreferencesKey("quiet_start_minute")] = 99999
            it[intPreferencesKey("quiet_end_minute")] = -1
        }

        assertEquals(QuietHours(true, QuietHours.DEFAULT_START_MINUTE, QuietHours.DEFAULT_END_MINUTE), settings.quietHours.first())
    }

    @Test
    fun unknownSavedIntervalFallsBackToDefault() = runTest {
        assertEquals(CheckInterval.Default, CheckInterval.fromMinutes(7))
        assertEquals(CheckInterval.Default, CheckInterval.fromMinutes(null))
        assertEquals(CheckInterval.Hours3, CheckInterval.fromMinutes(180))
    }

    @Test
    fun valuesSurviveANewStoreOnTheSameFile() = runTest {
        settings.setNotificationsEnabled(false)
        settings.setCheckInterval(CheckInterval.Minutes30)

        // アプリを開き直すと, 同じファイルから新しい保存のインスタンスを作る
        val reopened = SettingsStore(dataStore).snapshot()

        assertEquals(SettingsStore.Snapshot(false, CheckInterval.Minutes30), reopened)
    }

    private val home = Connection("http://home.example.ts.net:8000", "home-token")
    private val lab = Connection("http://lab.example.ts.net:8000", "lab-token")

    @Test
    fun stateFollowsSavedValuesAndStudios() = runTest {
        connections.save(home, "家の Mac")
        connections.save(lab, "研究室の Mac")
        settings.setCheckInterval(CheckInterval.Hour1)
        val viewModel = viewModel()

        // state は購読されている間だけ動くので, 1 度読んで値を確認する
        val state = viewModel.state.first { it.studios.size == 2 }

        assertEquals(CheckInterval.Hour1, state.checkInterval)
        assertEquals(listOf("研究室の Mac", "家の Mac"), state.studios.map { it.name })
        assertTrue(state.studios.first().active)
        assertTrue(state.canAdd)
    }

    @Test
    fun switchToChangesActiveThenNotifies() = runTest {
        connections.save(home, "家の Mac")
        connections.save(lab, "研究室の Mac")
        var switched = false

        viewModel().switchTo(home.url) { switched = true }

        assertEquals(home, connections.connection.first())
        assertTrue(switched)
    }

    @Test
    fun switchFailureShowsProblemAndDoesNotNotify() = runTest {
        val cipher = FakeTokenCipher()
        val store = ConnectionStore(MemoryDataStore(), cipher)
        store.save(home)
        store.save(lab)
        cipher.decryptFailsTemporarily = true
        val viewModel = SettingsViewModel(settings, store, scheduler)
        var switched = false

        viewModel.switchTo(home.url) { switched = true }

        assertFalse(switched)
        assertEquals(SwitchProblem.Temporary, viewModel.state.first { it.switchProblem != null }.switchProblem)
        assertEquals(lab.url, store.studios.first().first { it.active }.url)
    }

    @Test
    fun removingInactiveStaysAndRemovingLastDisconnects() = runTest {
        connections.save(home)
        connections.save(lab)
        val viewModel = viewModel()
        var switched = 0
        var disconnected = 0

        viewModel.remove(home.url, { switched++ }, { disconnected++ })
        assertEquals(0, switched + disconnected)
        assertEquals(lab, connections.connection.first())

        viewModel.remove(lab.url, { switched++ }, { disconnected++ })
        assertEquals(1, disconnected)
        assertNull(connections.connection.first())
    }

    @Test
    fun secondSwitchWhileBusyIsIgnored() = runTest {
        connections.save(home)
        connections.save(lab)
        val viewModel = viewModel()
        var switched = 0

        viewModel.switchTo(home.url) { switched++ }
        viewModel.switchTo(home.url) { switched++ }

        // 成功のあとは画面を移るのでタップできないままにし, 2 度目は受けない
        assertEquals(1, switched)
    }

    @Test
    fun removingActiveWithOthersSwitches() = runTest {
        connections.save(home)
        connections.save(lab)
        var switched = false

        viewModel().remove(lab.url, { switched = true }, {})

        assertTrue(switched)
        assertEquals(home, connections.connection.first())
        // 黙って別の ML-Studio に替えないよう, 案内を置き場に置く (名前が無い接続先は宛先)
        assertEquals(ForgetNotice(lab.url, home.url), notices.notice.value)
    }

    @Test
    fun removingInactiveOrLastPostsNoNotice() = runTest {
        connections.save(home)
        connections.save(lab)
        val viewModel = viewModel()

        viewModel.remove(home.url, {}, {})
        viewModel.remove(lab.url, {}, {})

        assertNull(notices.notice.value)
    }

    @Test
    fun switchingByUserClearsOldNotice() = runTest {
        connections.save(home)
        connections.save(lab)
        notices.post(ForgetNotice("前の接続先", "次の接続先"))

        viewModel().switchTo(home.url) {}

        assertNull(notices.notice.value)
    }

    @Test
    fun rapidTogglesApplyInOrder() = runTest {
        val viewModel = viewModel()

        viewModel.setNotificationsEnabled(false)
        viewModel.setNotificationsEnabled(true)
        viewModel.setNotificationsEnabled(false)

        // タップした順に 1 つずつ処理するので, 最後の操作 (オフ) が最後に残る
        assertEquals(listOf("cancel", "schedule(15, replace=true)", "cancel"), scheduler.calls)
        assertFalse(settings.notificationsEnabled.first())
    }

    @Test
    fun turningOnAgainResetsEventsSince() = runTest {
        val connection = Connection("https://mac.example.ts.net:8765", "token")
        connections.save(connection)
        connections.saveEventsSince(connection, "2026-01-01T00:00:00+09:00")
        val viewModel = viewModel()

        viewModel.setNotificationsEnabled(true)

        // オフにしていた間に終わった学習をまとめて通知しないよう, 次の確認を最初の回にする
        assertNull(connections.eventsSince())
    }

    @Test
    fun turningOnResultsKindForgetsSeenResultsButTurningOffKeepsThem() = runTest {
        val connection = Connection("https://mac.example.ts.net:8765", "token")
        connections.save(connection)
        connections.saveResultsSeen(connection, listOf("p1/r1"))
        val viewModel = viewModel()

        viewModel.setNotifyResults(false)
        assertEquals(listOf("p1/r1"), connections.resultsSeen())

        // オフの間に増えた結果をまとめて通知しないよう, 次の確認を初回にする
        viewModel.setNotifyResults(true)
        assertNull(connections.resultsSeen())
    }

    @Test
    fun switchToFailureReturnsBusyAndShowsProblem() = runTest {
        val hooked = HookedDataStore()
        val store = ConnectionStore(hooked, FakeTokenCipher())
        store.save(home)
        store.save(lab)
        val viewModel = SettingsViewModel(settings, store, scheduler)
        backgroundScope.launch { viewModel.state.collect {} }
        hooked.failure = java.io.IOException("disk")
        var switched = false

        viewModel.switchTo(home.url) { switched = true }

        advanceUntilIdle()
        val state = viewModel.state.value
        assertEquals(SwitchProblem.Failed, state.switchProblem)
        assertFalse(state.busy)
        assertFalse(switched)
    }

    @Test
    fun removeFailureReturnsBusyAndShowsProblem() = runTest {
        val hooked = HookedDataStore()
        val store = ConnectionStore(hooked, FakeTokenCipher())
        store.save(home)
        store.save(lab)
        val viewModel = SettingsViewModel(settings, store, scheduler)
        backgroundScope.launch { viewModel.state.collect {} }
        hooked.failure = java.io.IOException("disk")
        var left = false

        viewModel.remove(lab.url, onSwitched = { left = true }, onDisconnected = { left = true })

        advanceUntilIdle()
        val state = viewModel.state.value
        assertEquals(SwitchProblem.Failed, state.switchProblem)
        assertFalse(state.busy)
        assertFalse(left)
    }

    @Test
    fun switchToCallbackFailureReturnsBusy() = runTest {
        connections.save(home)
        connections.save(lab)
        val viewModel = viewModel()
        backgroundScope.launch { viewModel.state.collect {} }

        viewModel.switchTo(home.url) { error("画面の移動に失敗") }

        advanceUntilIdle()
        val state = viewModel.state.value
        assertEquals(SwitchProblem.Failed, state.switchProblem)
        assertFalse(state.busy)
    }

    @Test
    fun removeCallbackFailureReturnsBusy() = runTest {
        connections.save(home)
        connections.save(lab)
        val viewModel = viewModel()
        backgroundScope.launch { viewModel.state.collect {} }

        // 今使う件 (lab) を消すと home に替わる. その移動が投げる場合
        viewModel.remove(lab.url, onSwitched = { error("画面の移動に失敗") }, onDisconnected = {})

        advanceUntilIdle()
        val state = viewModel.state.value
        assertEquals(SwitchProblem.Failed, state.switchProblem)
        assertFalse(state.busy)
    }

    @Test
    fun stateIsNotLoadedUntilFirstRead() {
        assertFalse(SettingsState().loaded)
    }

    @Test
    fun kindsDefaultToAllOn() = runTest {
        assertEquals(NotificationKinds.All, settings.notificationKinds.first())
    }

    @Test
    fun changingKindsSavesAndDoesNotTouchWork() = runTest {
        val viewModel = viewModel()

        viewModel.setNotifyStopped(false)
        viewModel.setNotifyFailed(false)

        assertEquals(NotificationKinds(completed = true, stopped = false, failed = false, warning = true, results = true), settings.notificationKinds.first())
        // 全ての種類をオフにしても確認の仕事は止めない (since を進め続けるため)
        viewModel.setNotifyCompleted(false)
        viewModel.setNotifyWarning(false)
        viewModel.setNotifyResults(false)
        assertEquals(NotificationKinds(false, false, false, false, false), settings.notificationKinds.first())
        assertTrue(scheduler.calls.isEmpty())
    }

    @Test
    fun kindsSurviveANewStoreOnTheSameFileAndStayWhenNotificationsAreOff() = runTest {
        settings.setNotifyFailed(false)
        settings.setNotificationsEnabled(false)

        val reopened = SettingsStore(dataStore)

        assertEquals(NotificationKinds(failed = false), reopened.notificationKinds.first())
        assertFalse(reopened.notificationsEnabled.first())
    }
}
