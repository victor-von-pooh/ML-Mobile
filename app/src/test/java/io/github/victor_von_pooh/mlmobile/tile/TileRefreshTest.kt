package io.github.victor_von_pooh.mlmobile.tile

import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.ui.common.Message
import io.github.victor_von_pooh.mlmobile.widget.WidgetSnapshot
import io.github.victor_von_pooh.mlmobile.widget.WidgetState
import io.github.victor_von_pooh.mlmobile.widget.widgetText
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** タイルを開いたときの流れ (覚えた様子を先に描き, 古いときだけ読み直す) を, 偽の読み込みで確かめる. */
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

        // 開いてすぐ前の文が出て, 読み直した後で替わる
        assertEquals(listOf(old, fresh), run.rendered)
        assertEquals(1, run.reloads)
        assertEquals(Message(R.string.widget_running_of, listOf(3, 10)), tileTextOf(run.rendered[0]).status)
        assertEquals(Message(R.string.widget_running_of, listOf(4, 10)), tileTextOf(run.rendered[1]).status)
    }

    @Test
    fun freshSnapshotIsNotReloaded() = runTest {
        val saved = snapshot(running, updatedAt = now - TILE_STALE_MILLIS + 1)
        val run = Run(saved, snapshot(running), now)
        run.go()

        // 5 分たつまで読み直さない. 文は前のまま
        assertEquals(listOf(saved), run.rendered)
        assertEquals(0, run.reloads)
    }

    @Test
    fun neverReadSnapshotIsReloaded() = runTest {
        val loaded = snapshot(WidgetState.NoProblem)
        val run = Run(null, loaded, now)
        run.go()

        assertEquals(listOf(null, loaded), run.rendered)
        assertEquals(Message(R.string.widget_never_updated), tileTextOf(null).status)
        assertEquals(1, run.reloads)
    }

    @Test
    fun notConnectedIsReplacedAfterReconnectEvenWhenFresh() = runTest {
        // つなぎ直した後は「未接続」を残さず, 問題を選んでいない文になる
        val run = Run(snapshot(WidgetState.NotConnected), snapshot(WidgetState.NoProblem), now)
        run.go()

        assertEquals(Message(R.string.tile_not_connected), tileTextOf(run.rendered[0]).status)
        assertEquals(Message(R.string.tile_no_problem), tileTextOf(run.rendered.last()).status)
    }

    @Test
    fun otherProblemWithoutTrainingDoesNotKeepPreviousState() = runTest {
        val run = Run(
            snapshot(running, updatedAt = now - TILE_STALE_MILLIS),
            snapshot(WidgetState.NoTraining("p2", "図形の仕分け")),
            now,
        )
        run.go()

        assertEquals(Message(R.string.tile_no_training), tileTextOf(run.rendered.last()).status)
    }

    @Test
    fun runningElsewhereDisappearsWhenAllStopped() {
        val withOthers = tileTextOf(snapshot(WidgetState.Job("p1", "解約の引き止め", "running", 3, 10, jobId = "j1", others = 1)))
        assertEquals(Message(R.string.widget_with_others, listOf(Message(R.string.widget_running_of, listOf(3, 10)), 1)), withOthers.status)
        // 1 本止めると「(ほか 1 件)」が消え, 全て止めると問題を選んでいない文になる
        assertEquals(Message(R.string.widget_running_of, listOf(3, 10)), tileTextOf(snapshot(running)).status)
        assertEquals(Message(R.string.tile_no_problem), tileTextOf(snapshot(WidgetState.NoProblem)).status)
    }

    @Test
    fun tileAndWidgetUseSameWordsForRunningJob() {
        // タイルとウィジェットは同じ様子から文を作る. 動いている間の 2 行目は同じ文
        val states = listOf(
            running,
            WidgetState.Job("p1", "解約の引き止め", "running", 3, 10, jobId = "j1", others = 2),
            WidgetState.Job("p1", "解約の引き止め", "running", 3, null),
        )
        for (state in states) {
            val saved = snapshot(state)
            assertEquals(state.toString(), widgetText(saved).compactStatus, tileTextOf(saved).status)
        }
    }
}
