package io.github.victor_von_pooh.mlmobile.tile

import io.github.victor_von_pooh.mlmobile.testing.SAMPLE_SCREEN_NAMES
import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.ui.common.Message
import io.github.victor_von_pooh.mlmobile.widget.WidgetSnapshot
import io.github.victor_von_pooh.mlmobile.widget.WidgetState
import io.github.victor_von_pooh.mlmobile.widget.widgetText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** タイルを開いたときの流れ (保存してある状態を先に表示し, 古いときだけ再取得する) を, フェイクの読み込みで確認する. */
class TileRefreshTest {
    private val now = 10_000_000L
    private val running = WidgetState.Job("p1", "解約の引き止め", "running", 3, 10)

    private fun snapshot(state: WidgetState, updatedAt: Long = now) = WidgetSnapshot(state, updatedAt)

    private class Run(private val remembered: WidgetSnapshot?, private val reloaded: WidgetSnapshot?, private val now: Long) {
        val rendered = mutableListOf<WidgetSnapshot?>()
        var reloads = 0

        suspend fun go() = refreshTile(
            readRemembered = { remembered },
            reload = { reloads++; CompletableDeferred(reloaded) },
            nowMillis = { now },
            render = { rendered += it },
        )
    }

    @Test
    fun staleSnapshotIsDrawnFirstThenReplacedByReloaded() = runTest {
        val old = snapshot(running, updatedAt = now - TILE_STALE_MILLIS)
        val fresh = snapshot(WidgetState.Job("p1", "解約の引き止め", "running", 4, 10))
        val run = Run(old, fresh, now)
        run.go()

        // 開いてすぐ前の文が表示され, 再取得した後で替わる
        assertEquals(listOf(old, fresh), run.rendered)
        assertEquals(1, run.reloads)
        assertEquals(Message(R.string.widget_running_of, listOf("実行中", 3, 10)), tileTextOf(run.rendered[0], SAMPLE_SCREEN_NAMES).status)
        assertEquals(Message(R.string.widget_running_of, listOf("実行中", 4, 10)), tileTextOf(run.rendered[1], SAMPLE_SCREEN_NAMES).status)
    }

    @Test
    fun freshSnapshotIsNotReloaded() = runTest {
        val saved = snapshot(running, updatedAt = now - TILE_STALE_MILLIS + 1)
        val run = Run(saved, snapshot(running), now)
        run.go()

        // 5 分たつまで再取得しない. 文は前のまま
        assertEquals(listOf(saved), run.rendered)
        assertEquals(0, run.reloads)
    }

    @Test
    fun neverReadSnapshotIsReloaded() = runTest {
        val loaded = snapshot(WidgetState.NoProblem)
        val run = Run(null, loaded, now)
        run.go()

        assertEquals(listOf(null, loaded), run.rendered)
        assertEquals(Message(R.string.widget_never_updated), tileTextOf(null, SAMPLE_SCREEN_NAMES).status)
        assertEquals(1, run.reloads)
    }

    @Test
    fun notConnectedIsReplacedAfterReconnectEvenWhenFresh() = runTest {
        // 再接続した後は「未接続」を残さず, 問題を選んでいない文になる
        val run = Run(snapshot(WidgetState.NotConnected), snapshot(WidgetState.NoProblem), now)
        run.go()

        assertEquals(Message(R.string.tile_not_connected), tileTextOf(run.rendered[0], SAMPLE_SCREEN_NAMES).status)
        assertEquals(Message(R.string.tile_no_problem), tileTextOf(run.rendered.last(), SAMPLE_SCREEN_NAMES).status)
    }

    @Test
    fun reloadedNoTrainingReplacesPreviousRunningText() = runTest {
        val run = Run(
            snapshot(running, updatedAt = now - TILE_STALE_MILLIS),
            snapshot(WidgetState.NoTraining("p2", "図形の仕分け")),
            now,
        )
        run.go()

        // 別の問題を選んで再取得した後は, 前の問題の「実行中」が残らない
        val last = tileTextOf(run.rendered.last(), SAMPLE_SCREEN_NAMES)
        assertEquals(Message(R.string.tile_no_training), last.status)
        assertEquals(last.status, last.statusSpoken)
        assertFalse(last.active)
        assertNull(last.notice)
    }

    @Test
    fun othersMarkDisappearsAfterReload() = runTest {
        val stale = now - TILE_STALE_MILLIS
        val twoRunning = snapshot(WidgetState.Job("p1", "解約の引き止め", "running", 3, 10, jobId = "j1", others = 1), stale)
        val oneRunning = snapshot(WidgetState.Job("p1", "解約の引き止め", "running", 3, 10, jobId = "j1", others = 0))
        val run = Run(twoRunning, oneRunning, now)
        run.go()

        // 再取得の前は「(ほか 1 件)」が付き, 1 本止まった後の再取得で消える
        val base = Message(R.string.widget_running_of, listOf("実行中", 3, 10))
        assertEquals(Message(R.string.widget_with_others, listOf(base, 1)), tileTextOf(run.rendered.first(), SAMPLE_SCREEN_NAMES).status)
        assertEquals(base, tileTextOf(run.rendered.last(), SAMPLE_SCREEN_NAMES).status)
    }

    @Test
    fun noProblemAfterAllStoppedReplacesRunningText() = runTest {
        val run = Run(snapshot(running, updatedAt = now - TILE_STALE_MILLIS), snapshot(WidgetState.NoProblem), now)
        run.go()

        // 全て止まった後の再取得は「問題を選んでいません」になる
        assertEquals(Message(R.string.tile_no_problem), tileTextOf(run.rendered.last(), SAMPLE_SCREEN_NAMES).status)
        assertFalse(tileTextOf(run.rendered.last(), SAMPLE_SCREEN_NAMES).active)
    }

    @Test
    fun cancellingDuringReloadStopsWithoutRenderingAgain() = runTest {
        val old = snapshot(running, updatedAt = now - TILE_STALE_MILLIS)
        val gate = CompletableDeferred<WidgetSnapshot?>()
        val rendered = mutableListOf<WidgetSnapshot?>()
        var thrown: Throwable? = null
        val job = launch {
            try {
                refreshTile(readRemembered = { old }, reload = { gate }, nowMillis = { now }, render = { rendered += it })
            } catch (e: CancellationException) {
                thrown = e
                throw e
            }
        }
        runCurrent()
        assertEquals(listOf(old), rendered)

        // クイック設定を閉じると, 再取得を待っている側は取り消される. その後に再取得が終わっても表示しない
        job.cancel()
        job.join()
        gate.complete(snapshot(WidgetState.NoProblem))
        runCurrent()

        assertTrue(thrown is CancellationException)
        assertEquals(listOf(old), rendered)
    }

    @Test
    fun tileAndWidgetUseSameWordsForRunningJob() {
        // タイルとウィジェットは同じ状態から文を作る. 動いている間の 2 行目は同じ文
        val states = listOf(
            running,
            WidgetState.Job("p1", "解約の引き止め", "running", 3, 10, jobId = "j1", others = 2),
            WidgetState.Job("p1", "解約の引き止め", "running", 3, null),
        )
        for (state in states) {
            val saved = snapshot(state)
            assertEquals(state.toString(), widgetText(saved, SAMPLE_SCREEN_NAMES).compactStatus, tileTextOf(saved, SAMPLE_SCREEN_NAMES).status)
        }
    }
}
