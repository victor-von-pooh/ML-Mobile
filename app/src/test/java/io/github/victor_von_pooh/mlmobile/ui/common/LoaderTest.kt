package io.github.victor_von_pooh.mlmobile.ui.common

import io.github.victor_von_pooh.mlmobile.data.ApiProblem
import io.github.victor_von_pooh.mlmobile.data.ApiResult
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
 * 殻から読む様子の移り変わりを確かめる.
 *
 * 答えを CompletableDeferred (後から値を入れる箱) で止めておき, 読んでいる途中の様子も確かめる.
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

        // 初めて読む間は, 読めた物が無く読んでいる途中
        loader.refresh()
        runCurrent()
        assertEquals(Loadable<String>(loading = true), loader.state.value)
        gate.complete(Unit)
        runCurrent()
        assertEquals(Loadable(value = "一覧"), loader.state.value)

        // 読み直しが失敗しても, 前に読めた物は残す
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
        // 読んでいる途中に何度頼んでも, 後でもう一度読むのは 1 回だけ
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

        // 読んでいる途中に引いて読み直しても, 問い合わせを重ねない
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
        // 読む処理が思わない例外を投げても落ちず, 読み込み中の印を消して「もう一度読む」を出せる理由にする
        val loader = Loader<String>(backgroundScope) { error("思わない誤り") }

        loader.refresh()
        runCurrent()

        assertEquals(Loadable<String>(problem = ApiProblem.Unreachable), loader.state.value)
    }

    @Test
    fun clearsLoadingWhenCancelled() = runTest {
        // 画面を閉じて読み込みが止められても, 読み込み中の印は残さない
        val scope = CoroutineScope(coroutineContext + Job())
        val loader = Loader<String>(scope) { awaitCancellation() }

        loader.refresh()
        runCurrent()
        assertEquals(true, loader.state.value.loading)
        scope.cancel()
        runCurrent()

        assertEquals(Loadable<String>(), loader.state.value)
    }
}
