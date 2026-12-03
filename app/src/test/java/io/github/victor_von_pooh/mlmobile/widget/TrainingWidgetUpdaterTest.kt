package io.github.victor_von_pooh.mlmobile.widget

import io.github.victor_von_pooh.mlmobile.data.Connection
import io.github.victor_von_pooh.mlmobile.data.ConnectionStore
import io.github.victor_von_pooh.mlmobile.data.StudioApi
import io.github.victor_von_pooh.mlmobile.data.StudioClient
import io.github.victor_von_pooh.mlmobile.testing.FakeTokenCipher
import io.github.victor_von_pooh.mlmobile.testing.MemoryDataStore
import io.github.victor_von_pooh.mlmobile.ui.main.SelectedProblem
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** ウィジェットの再読み込み ([TrainingWidgetUpdater]) の, 忘れる条件と, 選び替えの競合を確認する. */
class TrainingWidgetUpdaterTest {
    private val connection = Connection("http://mac.example.ts.net:8000", "abcdefghijklmnopqrstuvwxyz012345")
    private val other = Connection("http://other.example.ts.net:8000", "abcdefghijklmnopqrstuvwxyz012345")
    private val trainingJson = """{"items": [{"job": "j1", "state": "running", "epoch": {"current": 3, "total": 10}}]}"""

    private class Fixture(var trainingJson: String, var status: HttpStatusCode = HttpStatusCode.OK) {
        val cipher = FakeTokenCipher()
        val connectionStore = ConnectionStore(MemoryDataStore(), cipher)
        val widgetStore = WidgetStore(MemoryDataStore())
        val requested = mutableListOf<String>()
        var onRequest: suspend () -> Unit = {}
        val redrawCount = java.util.concurrent.atomic.AtomicInteger()
        val redraws get() = redrawCount.get()
        val engine = MockEngine { request ->
            requested += request.url.encodedPath
            onRequest()
            respond(trainingJson, status, headersOf(HttpHeaders.ContentType, "application/json"))
        }
        fun updater(scope: kotlinx.coroutines.CoroutineScope, placed: Boolean = true) = TrainingWidgetUpdater(
            client = StudioClient(connectionStore, StudioApi(engine)),
            connectionStore = connectionStore,
            store = widgetStore,
            scope = scope,
            isPlaced = { placed },
            redraw = { redrawCount.incrementAndGet() },
            now = { 5_000L },
        )
    }

    @Test
    fun tileReloadReadsEvenWithoutWidget() = runTest {
        // クイック設定のタイルは, ウィジェットが無くても再読み込みして保存する. 描き直すウィジェットは無い
        val f = Fixture(trainingJson)
        val updater = f.updater(backgroundScope, placed = false)
        f.connectionStore.save(connection)
        f.widgetStore.saveProblem(WidgetProblem("p1", "解約の引き止め", connectionKeyOf(connection.url)))

        val snapshot = updater.reloadForTile().await()

        assertEquals(WidgetState.Job("p1", "解約の引き止め", "running", 3, 10), snapshot?.state)
        assertEquals(snapshot, f.widgetStore.snapshot())
        assertEquals(1, f.requested.size)
        assertEquals(0, f.redraws)
    }

    @Test
    fun tileReloadFinishesEvenIfCallerIsCancelled() = runTest {
        // クイック設定をすぐ閉じて待つ側が取り消されても, 読んだ状態は保存する
        val f = Fixture(trainingJson)
        val updater = f.updater(backgroundScope, placed = false)
        f.connectionStore.save(connection)
        f.widgetStore.saveProblem(WidgetProblem("p1", "解約の引き止め", connectionKeyOf(connection.url)))

        val reload = updater.reloadForTile()
        val waiting = launch { reload.await() }
        waiting.cancel()
        // 通信は Ktor の別のスレッドで進むので, 再読み込みそのものの終わりを待つ
        reload.await()

        assertTrue(waiting.isCancelled)
        assertTrue(f.widgetStore.snapshot()?.state is WidgetState.Job)
    }

    @Test
    fun tileReloadDoesNotStackWhileRunning() = runTest {
        // 走っている間に開き直しても, 同じ再読み込みを待つ (通信を重ねない)
        val f = Fixture(trainingJson)
        val updater = f.updater(backgroundScope, placed = false)
        f.connectionStore.save(connection)
        f.widgetStore.saveProblem(WidgetProblem("p1", "解約の引き止め", connectionKeyOf(connection.url)))

        val first = updater.reloadForTile()
        val second = updater.reloadForTile()
        assertSame(first, second)
        first.await()
        assertEquals(1, f.requested.size)

        // 終わった後は新しく再読み込みする
        updater.reloadForTile().await()
        assertEquals(2, f.requested.size)
    }

    @Test
    fun tileReloadRedrawsPlacedWidget() = runTest {
        // ウィジェットが置かれていれば, タイルと同じ状態に描き直す
        val f = Fixture(trainingJson)
        val updater = f.updater(backgroundScope)
        f.connectionStore.save(connection)
        f.widgetStore.saveProblem(WidgetProblem("p1", "解約の引き止め", connectionKeyOf(connection.url)))

        updater.reloadForTile().await()

        assertEquals(1, f.redraws)
    }

    @Test
    fun forgetsProblemAndStateWhenConnectionIsCleared() = runTest {
        val f = Fixture(trainingJson)
        val updater = f.updater(backgroundScope)
        f.connectionStore.save(connection)
        f.widgetStore.saveProblem(WidgetProblem("p1", "解約の引き止め", connectionKeyOf(connection.url)))
        updater.load()
        assertTrue(f.widgetStore.snapshot()?.state is WidgetState.Job)

        f.connectionStore.clear()
        val snapshot = updater.load()

        assertEquals(WidgetState.NotConnected, snapshot?.state)
        assertNull(f.widgetStore.problem())
    }

    private val runningJson = """
        {"items": [
          {"problem": "p1", "problem_name": "古い", "job": "j-old", "state": "running", "started_at": "2026-12-01T09:00:00+09:00", "epoch": null},
          {"problem": "p2", "problem_name": "新しい", "job": "j-new", "state": "running", "started_at": "2026-12-01T10:00:00+09:00", "epoch": {"current": 3, "total": 10}}
        ], "truncated": false}
    """.trimIndent()

    @Test
    fun noProblemReadsRunningJobsAndKeepsNewest() = runTest {
        val f = Fixture(runningJson)
        val updater = f.updater(backgroundScope)
        f.connectionStore.save(connection)

        val snapshot = updater.load()

        assertEquals(WidgetState.Job("p2", "新しい", "running", 3, 10, jobId = "j-new", others = 1, connection = connectionKeyOf(connection.url)), snapshot?.state)
        assertEquals(snapshot, f.widgetStore.snapshot())
        assertEquals(listOf("/api/mobile/v1/training/running"), f.requested)
    }

    @Test
    fun failedReadKeepsPreviousRunningJobWithNotice() = runTest {
        val f = Fixture(runningJson)
        val updater = f.updater(backgroundScope)
        f.connectionStore.save(connection)
        val first = updater.load()!!

        f.status = HttpStatusCode.BadGateway
        val second = updater.load()!!

        assertEquals(first.state, second.state)
        assertEquals(first.updatedAtMillis, second.updatedAtMillis)
        assertEquals(WidgetFailure.Unreadable, second.failure)
    }

    @Test
    fun unauthorizedReadKeepsPreviousRunningJobAndAsksReconnect() = runTest {
        val f = Fixture(runningJson)
        val updater = f.updater(backgroundScope)
        f.connectionStore.save(connection)
        updater.load()

        f.status = HttpStatusCode.Unauthorized
        assertEquals(WidgetFailure.Reconnect, updater.load()?.failure)
    }

    @Test
    fun failedReadWithoutPreviousRunningJobStaysNoProblem() = runTest {
        val f = Fixture(runningJson, HttpStatusCode.BadGateway)
        val updater = f.updater(backgroundScope)
        f.connectionStore.save(connection)

        val snapshot = updater.load()!!

        assertEquals(WidgetState.NoProblem, snapshot.state)
        assertNull(snapshot.failure)
    }

    @Test
    fun missingRunningRouteDoesNotFallBackToPerProblemReads() = runTest {
        // 古い ML-Studio (404) でも問題の数だけ読まない. 実行中が 0 件の扱いにする
        val f = Fixture(runningJson, HttpStatusCode.NotFound)
        val updater = f.updater(backgroundScope)
        f.connectionStore.save(connection)

        val snapshot = updater.load()!!

        assertEquals(WidgetState.NoProblem, snapshot.state)
        assertEquals(listOf("/api/mobile/v1/training/running"), f.requested)
    }

    @Test
    fun forgetsRunningJobOfPreviousConnection() = runTest {
        val f = Fixture(runningJson)
        val updater = f.updater(backgroundScope)
        f.connectionStore.save(connection)
        assertTrue(updater.load()?.state is WidgetState.Job)

        // 問題を選ばないまま, 接続先を替える. 読めなくても前の接続先の 1 件は残らない
        f.connectionStore.save(other)
        f.status = HttpStatusCode.BadGateway
        val snapshot = updater.load()!!

        assertEquals(WidgetState.NoProblem, snapshot.state)
    }

    @Test
    fun doesNotSaveResultReadForPreviousConnection() = runTest {
        val f = Fixture(runningJson)
        val updater = f.updater(backgroundScope)
        f.connectionStore.save(connection)
        // 読んでいる間に接続先が替わった
        f.onRequest = { f.connectionStore.save(other) }
        updater.load()

        assertNull(f.widgetStore.snapshot())
    }

    @Test
    fun selectedProblemDoesNotReadRunningJobs() = runTest {
        val f = Fixture(trainingJson)
        val updater = f.updater(backgroundScope)
        f.connectionStore.save(connection)
        f.widgetStore.saveProblem(WidgetProblem("p1", "解約の引き止め", connectionKeyOf(connection.url)))

        updater.load()

        assertTrue(f.requested.none { it.endsWith("/training/running") })
    }

    @Test
    fun forgetsOldProblemWhenConnectedToAnotherStudio() = runTest {
        val f = Fixture(trainingJson)
        val updater = f.updater(backgroundScope)
        f.connectionStore.save(connection)
        f.widgetStore.saveProblem(WidgetProblem("p1", "解約の引き止め", connectionKeyOf(connection.url)))

        f.connectionStore.save(other)

        assertEquals(WidgetState.NoProblem, updater.load()?.state)
        assertNull(f.widgetStore.problem())
    }

    @Test
    fun savingProblemDropsOldSnapshot() = runTest {
        val f = Fixture(trainingJson)
        f.widgetStore.saveSnapshot(WidgetSnapshot(WidgetState.NoProblem, 1L), forProblem = null)

        f.widgetStore.saveProblem(WidgetProblem("p2", "別の問題", 1))

        assertNull(f.widgetStore.snapshot())
    }

    @Test
    fun doesNotSaveSnapshotOfAnotherProblem() = runTest {
        val f = Fixture(trainingJson)
        val first = WidgetProblem("p1", "A", 1)
        f.widgetStore.saveProblem(WidgetProblem("p2", "B", 1))

        // 読み始めたときの問題 (p1) が, 書く前に p2 へ替わっていた
        val written = f.widgetStore.saveSnapshot(WidgetSnapshot(WidgetState.NoProblem, 1L), forProblem = first)

        assertEquals(false, written)
        assertNull(f.widgetStore.snapshot())
    }

    @Test
    fun reselectingSameProblemDoesNothing() = runTest {
        val f = Fixture(trainingJson)
        val updater = f.updater(backgroundScope)
        f.connectionStore.save(connection)
        f.widgetStore.saveProblem(WidgetProblem("p1", "解約の引き止め", connectionKeyOf(connection.url)))

        updater.onProblemSelected(SelectedProblem("p1", "解約の引き止め"))
        testScheduler.advanceUntilIdle()

        assertEquals(0, f.requested.size)
        assertEquals(0, f.redraws)
    }

    @Test
    fun keepsPreviousStateWhenReadingFails() = runTest {
        val f = Fixture(trainingJson)
        val updater = f.updater(backgroundScope)
        f.connectionStore.save(connection)
        f.widgetStore.saveProblem(WidgetProblem("p1", "解約の引き止め", connectionKeyOf(connection.url)))
        updater.load()

        val failing = Fixture("{}", HttpStatusCode.BadGateway)
        // 同じ保存で, 失敗するネットワークに替えた再読み込みをする
        val updater2 = TrainingWidgetUpdater(
            client = StudioClient(f.connectionStore, StudioApi(failing.engine)),
            connectionStore = f.connectionStore,
            store = f.widgetStore,
            scope = backgroundScope,
            isPlaced = { true },
            redraw = {},
            now = { 9_000L },
        )
        val snapshot = updater2.load()

        assertEquals(WidgetFailure.Unreadable, snapshot?.failure)
        assertEquals(5_000L, snapshot?.updatedAtMillis)
        assertTrue(snapshot?.state is WidgetState.Job)
    }

    @Test
    fun keepsProblemWhenConnectionIsTemporarilyUnreadable() = runTest {
        val f = Fixture(trainingJson)
        val updater = f.updater(backgroundScope)
        val problem = WidgetProblem("p1", "解約の引き止め", connectionKeyOf(connection.url))
        f.connectionStore.save(connection)
        f.widgetStore.saveProblem(problem)
        updater.load()

        // Keystore の一時の失敗: connection は null を流すが, 接続先は消えていない
        f.cipher.decryptFailsTemporarily = true
        val requestsBefore = f.requested.size
        updater.refresh()

        assertEquals(problem, f.widgetStore.problem())
        assertTrue(f.widgetStore.snapshot()?.state is WidgetState.Job)
        assertEquals(requestsBefore, f.requested.size)

        // 戻ったら, 問題を選び直さなくても読める
        f.cipher.decryptFailsTemporarily = false
        assertTrue(updater.load()?.state is WidgetState.Job)
    }

    // --- watchConnection: refresh() を呼ばなくても, 接続先の変更を受けて古い問題を削除する ---

    private fun selectedProblemOf(c: Connection) = WidgetProblem("p1", "解約の引き止め", connectionKeyOf(c.url))

    private fun runningJobOf(c: Connection) =
        WidgetState.Job("p1", "解約の引き止め", "running", 3, 10, jobId = "j1", connection = connectionKeyOf(c.url))

    /**
     * [condition] が true になるまで待つ. DataStore の読み書きは実際のスレッドで進むので, テストの仮想時間では待てない.
     * 5 秒待っても true にならなければ失敗にする.
     */
    private suspend fun awaitUntil(condition: suspend () -> Boolean) {
        withContext(Dispatchers.Default) {
            withTimeout(5_000) {
                while (!condition()) delay(5)
            }
        }
    }

    /** `watchConnection` の再読み込みが [count] 回目まで終わるのを待つ. ウィジェットを追加した状態で行い, redraw が呼ばれた回数で数える. */
    private suspend fun Fixture.awaitRedraws(count: Int) = awaitUntil { redraws >= count }

    @Test
    fun watchDeletesProblemWhenActiveConnectionIsSwitched() = runTest {
        val f = Fixture(trainingJson)
        f.connectionStore.save(connection)
        f.widgetStore.saveProblem(selectedProblemOf(connection))
        f.updater(backgroundScope).watchConnection()
        f.awaitRedraws(1)
        assertEquals(selectedProblemOf(connection), f.widgetStore.problem())

        // 設定の切り替えと同じく, 現在の接続先が別の ML-Studio になる. このテストから refresh() は呼ばない
        f.connectionStore.save(other)
        f.awaitRedraws(2)

        assertNull(f.widgetStore.problem())
    }

    @Test
    fun watchDeletesProblemWhenActiveConnectionIsRemoved() = runTest {
        val f = Fixture(trainingJson)
        f.connectionStore.save(connection)
        f.widgetStore.saveProblem(selectedProblemOf(connection))
        f.updater(backgroundScope).watchConnection()
        f.awaitRedraws(1)

        f.connectionStore.clear()
        f.awaitRedraws(2)

        assertNull(f.widgetStore.problem())
    }

    @Test
    fun watchDeletesRunningJobWhenConnectionIsSwitched() = runTest {
        // 問題を選んでいないときの実行中の 1 件も, 別の ML-Studio に切り替わると削除する
        val f = Fixture(trainingJson)
        f.connectionStore.save(connection)
        f.updater(backgroundScope).watchConnection()
        f.awaitRedraws(1)
        val job = runningJobOf(connection)
        f.widgetStore.saveSnapshot(WidgetSnapshot(job, 1_000L), null)
        assertEquals(job, f.widgetStore.snapshot()?.state)

        f.connectionStore.save(other)
        f.awaitRedraws(2)

        // 切り替えた先の ML-Studio を再読み込みた結果に置き換わる. 前の ML-Studio の問題は残らない
        assertEquals(WidgetState.NoProblem, f.widgetStore.snapshot()?.state)
    }

    @Test
    fun watchDeletesProblemOfOtherStudioAtStart() = runTest {
        // アプリを閉じている間に接続先が切り替わっていた場合, 起動の 1 回目の再読み込みで削除する
        val f = Fixture(trainingJson)
        f.connectionStore.save(other)
        f.widgetStore.saveProblem(selectedProblemOf(connection))

        f.updater(backgroundScope).watchConnection()
        f.awaitRedraws(1)

        assertNull(f.widgetStore.problem())
    }

    @Test
    fun watchKeepsProblemWhenOnlyTokenChanges() = runTest {
        // 同じ接続先でトークンだけ更新されたときは, 再読み込みはするが問題は削除しない. 問題を削除するかどうかは, 接続先だけで決まる.
        val f = Fixture(trainingJson)
        f.connectionStore.save(connection)
        val problem = selectedProblemOf(connection)
        f.widgetStore.saveProblem(problem)
        f.updater(backgroundScope).watchConnection()
        f.awaitRedraws(1)

        f.connectionStore.save(Connection(connection.url, "ABCDEFGHIJKLMNOPQRSTUVWXYZ012345"))
        f.awaitRedraws(2)

        assertEquals(problem, f.widgetStore.problem())
    }

    @Test
    fun watchDoesNotReloadWhenSameConnectionIsSavedAgain() = runTest {
        // 接続先もトークンも同じなら変更ではないので, 再読み込みせず, 問題も削除しない
        val f = Fixture(trainingJson)
        f.connectionStore.save(connection)
        val problem = selectedProblemOf(connection)
        f.widgetStore.saveProblem(problem)
        f.updater(backgroundScope).watchConnection()
        f.awaitRedraws(1)

        f.connectionStore.save(connection)
        // 同じ内容の保存で余分な redraw が無いことを, 次のトークンの更新で 2 回目になることで確認する
        f.connectionStore.save(Connection(connection.url, "ABCDEFGHIJKLMNOPQRSTUVWXYZ012345"))
        f.awaitRedraws(2)

        assertEquals(2, f.redraws)
        assertEquals(problem, f.widgetStore.problem())
    }

    @Test
    fun watchKeepsRunningJobWhenOnlyTokenChanges() = runTest {
        val f = Fixture(trainingJson)
        f.connectionStore.save(connection)
        f.updater(backgroundScope).watchConnection()
        f.awaitRedraws(1)
        val job = runningJobOf(connection)
        f.widgetStore.saveSnapshot(WidgetSnapshot(job, 1_000L), null)

        f.connectionStore.save(Connection(connection.url, "ABCDEFGHIJKLMNOPQRSTUVWXYZ012345"))
        f.awaitRedraws(2)

        // 同じ接続先なので, 前の状態は削除されない. 再読み込みで実行中の学習が 0 件でも, 前の状態が残る
        assertEquals(job, f.widgetStore.snapshot()?.state)
    }
}
