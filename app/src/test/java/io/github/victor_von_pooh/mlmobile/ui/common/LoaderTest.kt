package io.github.victor_von_pooh.mlmobile.ui.common

import io.github.victor_von_pooh.mlmobile.data.ApiProblem
import io.github.victor_von_pooh.mlmobile.data.ApiResult
import io.github.victor_von_pooh.mlmobile.data.Snapshot
import io.github.victor_von_pooh.mlmobile.testing.FakeSnapshotSlot
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * ML-Studio から読む状態の移り変わりを確認する.
 *
 * 応答を CompletableDeferred (後から値を入れるオブジェクト) で止めておき, 読んでいる途中の状態も確認する.
 * runCurrent は, 今動ける処理だけを進めるテストの道具.
 */
class LoaderTest {
    @Test
    fun keepsValueWhileRefreshingAndAfterFailure() = runTest {
        val answers = ArrayDeque(
            listOf<ApiResult<String>>(ApiResult.Ok("一覧"), ApiResult.Failed(ApiProblem.Unreachable), ApiResult.Ok("新しい一覧")),
        )
        var gate = CompletableDeferred<Unit>()
        val loader = Loader(backgroundScope) {
            gate.await()
            answers.removeFirst()
        }

        // 初めて読む間は, 読めたデータが無く読んでいる途中
        loader.refresh()
        runCurrent()
        assertEquals(Loadable<String>(loading = true), loader.state.value)
        gate.complete(Unit)
        runCurrent()
        assertEquals(Loadable(value = "一覧"), loader.state.value)

        // 再読み込みが失敗しても, 前に読めたデータは残す
        gate = CompletableDeferred()
        loader.refresh()
        runCurrent()
        assertEquals(Loadable(value = "一覧", loading = true), loader.state.value)
        gate.complete(Unit)
        runCurrent()
        assertEquals(Loadable(value = "一覧", problem = ApiProblem.Unreachable), loader.state.value)

        // 次に読めたら理由を消す
        gate = CompletableDeferred()
        loader.refresh()
        gate.complete(Unit)
        runCurrent()
        assertEquals(Loadable(value = "新しい一覧"), loader.state.value)
    }

    @Test
    fun refreshAgainReadsOnceMoreAfterCurrentLoad() = runTest {
        var calls = 0
        var gate = CompletableDeferred<Unit>()
        val loader = Loader(backgroundScope) {
            calls++
            gate.await()
            ApiResult.Ok(calls)
        }

        loader.refresh()
        runCurrent()
        // 読んでいる途中に何度要求しても, 後でもう一度読むのは 1 回だけ
        loader.refreshAgain()
        loader.refreshAgain()
        gate.complete(Unit)
        runCurrent()

        assertEquals(2, calls)
        assertEquals(Loadable(value = 2), loader.state.value)
    }

    @Test
    fun refreshAgainReadsNowWhenIdle() = runTest {
        var calls = 0
        val loader = Loader(backgroundScope) { ApiResult.Ok(++calls) }

        loader.refreshAgain()
        runCurrent()

        assertEquals(1, calls)
        assertEquals(Loadable(value = 1), loader.state.value)
    }

    @Test
    fun doesNotOverlapLoads() = runTest {
        var calls = 0
        val gate = CompletableDeferred<Unit>()
        val loader = Loader(backgroundScope) {
            calls++
            gate.await()
            ApiResult.Ok(calls)
        }

        // 読んでいる途中にスワイプして再読み込みしても, 問い合わせを重ねない
        loader.refresh()
        runCurrent()
        loader.refresh()
        gate.complete(Unit)
        runCurrent()

        assertEquals(1, calls)
        assertEquals(Loadable(value = 1), loader.state.value)
    }

    @Test
    fun turnsUnexpectedExceptionIntoUnreachable() = runTest {
        // 読む処理が思わない例外を投げても落ちず, 読み込み中のフラグを消して「再読み込み」を表示できる理由にする
        val loader = Loader<String>(backgroundScope) { error("思わない誤り") }

        loader.refresh()
        runCurrent()

        assertEquals(Loadable<String>(problem = ApiProblem.Unreachable), loader.state.value)
    }

    @Test
    fun clearsLoadingWhenCancelled() = runTest {
        // 画面を閉じて読み込みが止められても, 読み込み中のフラグは残さない
        val scope = CoroutineScope(coroutineContext + Job())
        val loader = Loader<String>(scope) { awaitCancellation() }

        loader.refresh()
        runCurrent()
        assertEquals(true, loader.state.value.loading)
        scope.cancel()
        runCurrent()

        assertEquals(Loadable<String>(), loader.state.value)
    }

    private val oldSnapshot = Snapshot(listOf("前の一覧"), "2026-11-30T21:05:00+09:00")

    @Test
    fun showsSnapshotWhenFirstLoadCannotReach() = runTest {
        val slot = FakeSnapshotSlot(oldSnapshot)
        val loader = Loader<List<String>>(backgroundScope, { slot }) { ApiResult.Failed(ApiProblem.Unreachable) }

        loader.refresh()
        runCurrent()

        assertEquals(Loadable(problem = ApiProblem.Unreachable, snapshot = oldSnapshot), loader.state.value)
    }

    @Test
    fun showsSnapshotForTimeoutAndServerErrorOnly() = runTest {
        val problems = listOf(ApiProblem.TimedOut, ApiProblem.ServerError(502))
        problems.forEach { problem ->
            val loader = Loader<List<String>>(backgroundScope, { FakeSnapshotSlot(oldSnapshot) }) { ApiResult.Failed(problem) }
            loader.refresh()
            runCurrent()
            assertEquals(oldSnapshot, loader.state.value.snapshot)
        }
        // QR コードをもう一度読み取るべき理由, 読むデータが無い, 読めない応答では, 一覧のキャッシュを表示しない
        val hidden = listOf(
            ApiProblem.Unauthorized, ApiProblem.NoConnection, ApiProblem.TooManyFailures,
            ApiProblem.NotFound, ApiProblem.UnreadableBody, ApiProblem.UnexpectedStatus(302),
        )
        hidden.forEach { problem ->
            val slot = FakeSnapshotSlot(oldSnapshot)
            val loader = Loader<List<String>>(backgroundScope, { slot }) { ApiResult.Failed(problem) }
            loader.refresh()
            runCurrent()
            assertEquals(Loadable<List<String>>(problem = problem), loader.state.value)
            assertEquals(0, slot.restores)
        }
    }

    @Test
    fun savesOnSuccessAndDropsSnapshotOnceLoaded() = runTest {
        val slot = FakeSnapshotSlot<List<String>>()
        val answers = ArrayDeque(
            listOf<ApiResult<List<String>>>(ApiResult.Failed(ApiProblem.Unreachable), ApiResult.Ok(listOf("新しい一覧"))),
        )
        slot.saved = oldSnapshot
        val loader = Loader(backgroundScope, { slot }) { answers.removeFirst() }

        loader.refresh()
        runCurrent()
        assertEquals(oldSnapshot, loader.state.value.snapshot)

        loader.refresh()
        runCurrent()
        // 読めたらキャッシュは新しい一覧になり, 画面の状態からキャッシュは消える
        assertEquals(Loadable(value = listOf("新しい一覧")), loader.state.value)
        assertEquals(listOf("新しい一覧"), slot.saved!!.value)
    }

    @Test
    fun keepsLoadedValueInsteadOfSnapshotOnLaterFailure() = runTest {
        val slot = FakeSnapshotSlot<List<String>>()
        val answers = ArrayDeque(
            listOf<ApiResult<List<String>>>(ApiResult.Ok(listOf("一覧")), ApiResult.Failed(ApiProblem.Unreachable)),
        )
        val loader = Loader(backgroundScope, { slot }) { answers.removeFirst() }

        loader.refresh()
        runCurrent()
        loader.refresh()
        runCurrent()

        // 読めたデータが画面に残っているので, 一覧のキャッシュは読まない
        assertEquals(Loadable(value = listOf("一覧"), problem = ApiProblem.Unreachable), loader.state.value)
        assertEquals(0, slot.restores)
    }

    @Test
    fun noConnectionSlotMeansNoSnapshot() = runTest {
        val loader = Loader<List<String>>(backgroundScope, { null }) { ApiResult.Failed(ApiProblem.Unreachable) }

        loader.refresh()
        runCurrent()

        assertEquals(Loadable<List<String>>(problem = ApiProblem.Unreachable), loader.state.value)
    }

    @Test
    fun snapshotTroubleDoesNotBreakLoading() = runTest {
        val broken = object : io.github.victor_von_pooh.mlmobile.data.SnapshotSlot<List<String>> {
            override suspend fun save(value: List<String>) = throw IllegalStateException("書けない")
            override suspend fun restore(): Snapshot<List<String>>? = throw IllegalStateException("読めない")
        }
        val answers = ArrayDeque(
            listOf<ApiResult<List<String>>>(ApiResult.Ok(listOf("一覧")), ApiResult.Failed(ApiProblem.Unreachable)),
        )
        val loader = Loader(backgroundScope, { broken }) { answers.removeFirst() }

        loader.refresh()
        runCurrent()
        assertEquals(Loadable(value = listOf("一覧")), loader.state.value)

        val second = Loader<List<String>>(backgroundScope, { broken }) { ApiResult.Failed(ApiProblem.Unreachable) }
        second.refresh()
        runCurrent()
        assertEquals(Loadable<List<String>>(problem = ApiProblem.Unreachable), second.state.value)
    }

    @Test
    fun recordsLoadedTimeFromClockAndKeepsItAfterFailure() = runTest {
        val answers = ArrayDeque(
            listOf<ApiResult<String>>(ApiResult.Ok("一覧"), ApiResult.Failed(ApiProblem.Unreachable), ApiResult.Ok("新しい一覧")),
        )
        var now = 1_000L
        val loader = Loader(backgroundScope, clock = { now }) { answers.removeFirst() }

        loader.refresh()
        runCurrent()
        assertEquals(1_000L, loader.state.value.loadedAtMs)

        // 再読み込みに失敗しても, 前に読み込んだ時刻のまま (表示の経過時間を戻さないため)
        now = 61_000L
        loader.refresh()
        runCurrent()
        assertEquals("一覧", loader.state.value.value)
        assertEquals(1_000L, loader.state.value.loadedAtMs)

        loader.refresh()
        runCurrent()
        assertEquals(61_000L, loader.state.value.loadedAtMs)
    }

    @Test
    fun leavesLoadedTimeEmptyWithoutClock() = runTest {
        val loader = Loader(backgroundScope) { ApiResult.Ok("一覧") }
        loader.refresh()
        runCurrent()
        assertEquals(Loadable(value = "一覧"), loader.state.value)
    }
}
