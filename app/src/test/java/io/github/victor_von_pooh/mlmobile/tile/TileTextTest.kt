package io.github.victor_von_pooh.mlmobile.tile

import io.github.victor_von_pooh.mlmobile.testing.SAMPLE_SCREEN_NAMES
import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.ui.common.Message
import io.github.victor_von_pooh.mlmobile.widget.WidgetFailure
import io.github.victor_von_pooh.mlmobile.widget.WidgetSnapshot
import io.github.victor_von_pooh.mlmobile.widget.WidgetState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** クイック設定のタイルの文の振り分けと, 再読み込みするかの決め方を確認する. */
class TileTextTest {
    private val id = "a1b2c3d4e5f6"
    private val name = "解約の引き止め"

    private fun snapshot(state: WidgetState, failure: WidgetFailure? = null) =
        WidgetSnapshot(state, updatedAtMillis = 1_000L, failure = failure)

    private fun job(state: String?, epoch: Int? = null, total: Int? = null, stateName: String? = null) =
        snapshot(WidgetState.Job(id, name, state, epoch, total, stateName = stateName))

    /** ML-Studio が返した名前の文. */
    private fun named(text: String) = Message(R.string.value_text, listOf(text))

    @Test
    fun neverUpdated() {
        val text = tileTextOf(null, SAMPLE_SCREEN_NAMES)
        assertEquals(Message(R.string.widget_never_updated), text.status)
        assertNull(text.notice)
        assertFalse(text.active)
    }

    @Test
    fun runningShowsEpochAndSpeaksItInWords() {
        val text = tileTextOf(job("running", 3, 10), SAMPLE_SCREEN_NAMES)
        assertEquals(Message(R.string.widget_running_of, listOf("実行中", 3, 10)), text.status)
        // 「3 / 10」の「/」を読ませない
        assertEquals(Message(R.string.widget_running_spoken, listOf("実行中", 3, 10)), text.statusSpoken)
        assertTrue(text.active)
    }

    @Test
    fun runningWithoutTotalOrEpoch() {
        assertEquals(Message(R.string.widget_running_current, listOf("実行中", 3)), tileTextOf(job("running", 3), SAMPLE_SCREEN_NAMES).status)
        val bare = tileTextOf(job("running", stateName = "実行中"), SAMPLE_SCREEN_NAMES)
        assertEquals(named("実行中"), bare.status)
        assertEquals(bare.status, bare.statusSpoken)
        assertTrue(bare.active)
    }

    @Test
    fun runningShowsItemCountAndSpeaksItInWords() {
        val state = WidgetState.Job(id, name, "running", null, null, items = 300, itemsTotal = 1200)
        val text = tileTextOf(snapshot(state), SAMPLE_SCREEN_NAMES)
        assertEquals(Message(R.string.widget_running_items_of, listOf("実行中", "300", "1,200")), text.status)
        assertEquals(Message(R.string.widget_running_items_spoken, listOf("実行中", "300", "1,200")), text.statusSpoken)
        assertTrue(text.active)
        val current = tileTextOf(snapshot(state.copy(itemsTotal = null)), SAMPLE_SCREEN_NAMES)
        assertEquals(Message(R.string.widget_running_items_current, listOf("実行中", "300")), current.status)
        assertEquals(current.status, current.statusSpoken)
    }

    @Test
    fun finishingIsStillActive() {
        val text = tileTextOf(job("finishing", stateName = "終了処理中"), SAMPLE_SCREEN_NAMES)
        assertEquals(named("終了処理中"), text.status)
        assertTrue(text.active)
        // 名前を返さない古い ML-Studio では状態の値をそのまま出す
        assertEquals(named("finishing"), tileTextOf(job("finishing"), SAMPLE_SCREEN_NAMES).status)
    }

    @Test
    fun endedJobsUseStateWordsAndAreInactive() {
        val cases = mapOf(
            "completed" to "完了",
            "stopped" to "中断",
            "failed" to "失敗",
            "something-new" to "未完了",
        )
        for ((state, expected) in cases) {
            val text = tileTextOf(job(state, 10, 10, stateName = expected), SAMPLE_SCREEN_NAMES)
            assertEquals(state, named(expected), text.status)
            assertEquals(state, text.status, text.statusSpoken)
            assertFalse(state, text.active)
        }
    }

    @Test
    fun statesWithoutJob() {
        val notConnected = tileTextOf(snapshot(WidgetState.NotConnected), SAMPLE_SCREEN_NAMES)
        assertEquals(Message(R.string.tile_not_connected), notConnected.status)
        // 読み上げでは「未接続」でなく, 何に接続していないかを言う
        assertEquals(Message(R.string.widget_not_connected_compact), notConnected.statusSpoken)
        assertFalse(notConnected.active)

        assertEquals(Message(R.string.tile_no_problem), tileTextOf(snapshot(WidgetState.NoProblem), SAMPLE_SCREEN_NAMES).status)
        assertEquals(Message(R.string.tile_no_training), tileTextOf(snapshot(WidgetState.NoTraining(id, name)), SAMPLE_SCREEN_NAMES).status)
    }

    @Test
    fun unreadableAndReconnect() {
        val unreadable = tileTextOf(snapshot(WidgetState.Unreadable(id, name, needsReconnect = false)), SAMPLE_SCREEN_NAMES)
        assertEquals(Message(R.string.tile_unreadable), unreadable.status)
        assertEquals(Message(R.string.widget_unreadable_compact), unreadable.statusSpoken)

        val reconnect = tileTextOf(snapshot(WidgetState.Unreadable(id, name, needsReconnect = true)), SAMPLE_SCREEN_NAMES)
        assertEquals(Message(R.string.tile_reconnect), reconnect.status)
        assertEquals(Message(R.string.widget_reconnect_compact), reconnect.statusSpoken)
    }

    @Test
    fun staleSnapshotKeepsStateAndAddsNotice() {
        val stale = tileTextOf(
            snapshot(WidgetState.Job(id, name, "running", 3, 10), failure = WidgetFailure.Unreadable), SAMPLE_SCREEN_NAMES,
        )
        assertEquals(Message(R.string.widget_running_of, listOf("実行中", 3, 10)), stale.status)
        assertEquals(Message(R.string.widget_notice_unreadable), stale.notice)
        assertTrue(stale.active)

        val reconnect = tileTextOf(snapshot(WidgetState.NoTraining(id, name), failure = WidgetFailure.Reconnect), SAMPLE_SCREEN_NAMES)
        assertEquals(Message(R.string.widget_reconnect_compact), reconnect.notice)
    }

    @Test
    fun noTextCarriesProblemName() {
        // クイック設定はロックの上からも開けるので, 問題の名前を文に入れない
        val texts = listOf(
            tileTextOf(job("running", 3, 10), SAMPLE_SCREEN_NAMES),
            tileTextOf(snapshot(WidgetState.NoTraining(id, name)), SAMPLE_SCREEN_NAMES),
            tileTextOf(snapshot(WidgetState.Unreadable(id, name, needsReconnect = false)), SAMPLE_SCREEN_NAMES),
        )
        for (text in texts) {
            val args = listOfNotNull(text.status, text.statusSpoken, text.notice).flatMap { it.args }
            assertFalse(args.contains(name))
        }
    }

    @Test
    fun reloadsOnlyWhenMissingOrOld() {
        assertTrue(needsTileReload(null, nowMillis = 0L))
        val saved = snapshot(WidgetState.NoTraining(id, name))
        assertFalse(needsTileReload(saved, nowMillis = 1_000L))
        assertFalse(needsTileReload(saved, nowMillis = 1_000L + TILE_STALE_MILLIS - 1))
        assertTrue(needsTileReload(saved, nowMillis = 1_000L + TILE_STALE_MILLIS))
        // 端末の時計を戻したときは古さを測れないので再読み込みする
        assertTrue(needsTileReload(saved, nowMillis = 0L))
    }

    @Test
    fun alwaysReloadsWhenNotConnected() {
        // 通信せずに済み, 接続し直した後の状態をすぐ表示できる
        assertTrue(needsTileReload(snapshot(WidgetState.NotConnected), nowMillis = 1_000L))
    }

    @Test
    fun noProblemReloadsOnlyWhenStale() {
        // 問題を選んでいないときは実行中の学習を読むので, 新しければ再読み込みしない
        assertFalse(needsTileReload(snapshot(WidgetState.NoProblem), nowMillis = 1_000L))
        assertTrue(needsTileReload(snapshot(WidgetState.NoProblem), nowMillis = 1_000L + TILE_STALE_MILLIS))
    }

    @Test
    fun runningOfAnotherProblemShowsOthersWithoutName() {
        val text = tileTextOf(snapshot(WidgetState.Job(id, name, "running", 3, 10, jobId = "j9", others = 1)), SAMPLE_SCREEN_NAMES)
        val base = Message(R.string.widget_running_of, listOf("実行中", 3, 10))
        assertEquals(Message(R.string.widget_with_others, listOf(base, 1)), text.status)
        assertEquals(
            Message(R.string.widget_with_others, listOf(Message(R.string.widget_running_spoken, listOf("実行中", 3, 10)), 1)),
            text.statusSpoken,
        )
        assertTrue(text.active)
        // 名前はどこにも入らない
        assertFalse(text.toString().contains(name))
    }

    @Test
    fun noOthersLeavesTextAsIs() {
        val text = tileTextOf(snapshot(WidgetState.Job(id, name, "running", 3, 10, jobId = "j9", others = 0)), SAMPLE_SCREEN_NAMES)
        assertEquals(Message(R.string.widget_running_of, listOf("実行中", 3, 10)), text.status)
    }
}
