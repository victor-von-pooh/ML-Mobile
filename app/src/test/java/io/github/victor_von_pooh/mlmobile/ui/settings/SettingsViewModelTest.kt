package io.github.victor_von_pooh.mlmobile.ui.settings

import io.github.victor_von_pooh.mlmobile.data.CheckInterval
import io.github.victor_von_pooh.mlmobile.data.Connection
import io.github.victor_von_pooh.mlmobile.data.ConnectionStore
import io.github.victor_von_pooh.mlmobile.data.SettingsStore
import io.github.victor_von_pooh.mlmobile.notification.TrainingEventsScheduler
import io.github.victor_von_pooh.mlmobile.testing.FakeTokenCipher
import io.github.victor_von_pooh.mlmobile.testing.MemoryDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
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
        // viewModelScope は Dispatchers.Main を使うので, 単体テストでは糸に頼らない物に替える
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun viewModel(loadName: suspend (Connection) -> String? = { null }) =
        SettingsViewModel(settings, connections, scheduler, loadName)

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
    fun changingIntervalWhileOffOnlySaves() = runTest {
        settings.setNotificationsEnabled(false)
        val viewModel = viewModel()

        viewModel.setCheckInterval(CheckInterval.Minutes30)

        // 知らせを切っている間は仕事を入れない. 値だけ覚え, 入れたときに使う
        assertTrue(scheduler.calls.isEmpty())
        assertEquals(CheckInterval.Minutes30, settings.checkInterval.first())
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

        // アプリを開き直すと, 同じファイルから新しい保存の物を作る
        val reopened = SettingsStore(dataStore).snapshot()

        assertEquals(SettingsStore.Snapshot(false, CheckInterval.Minutes30), reopened)
    }

    @Test
    fun stateFollowsSavedValuesAndConnection() = runTest {
        connections.save(Connection("https://mac.example.ts.net:8765", "token"))
        settings.setCheckInterval(CheckInterval.Hour1)
        val viewModel = viewModel(loadName = { "ML-Studio" })

        // state は購読されている間だけ動くので, 1 度読んで値を確認する
        val state = viewModel.state.first { it.connection != null && it.studioName != null }

        assertEquals(CheckInterval.Hour1, state.checkInterval)
        assertEquals("https://mac.example.ts.net:8765", state.connection?.url)
        assertEquals("ML-Studio", state.studioName)
    }

    @Test
    fun disconnectClearsConnectionThenNotifies() = runTest {
        connections.save(Connection("https://mac.example.ts.net:8765", "token"))
        val viewModel = viewModel()
        var done = false

        viewModel.disconnect { done = true }

        assertNull(connections.connection.first())
        assertTrue(done)
    }

    @Test
    fun rapidTogglesApplyInOrder() = runTest {
        val viewModel = viewModel()

        viewModel.setNotificationsEnabled(false)
        viewModel.setNotificationsEnabled(true)
        viewModel.setNotificationsEnabled(false)

        // 押した順に 1 つずつ処理するので, 最後の操作 (切る) が最後に残る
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

        // 切っていた間に終わった学習をまとめて知らせないよう, 次の確認を最初の回にする
        assertNull(connections.eventsSince())
    }

    @Test
    fun stateIsNotLoadedUntilFirstRead() {
        assertFalse(SettingsState().loaded)
    }
}
