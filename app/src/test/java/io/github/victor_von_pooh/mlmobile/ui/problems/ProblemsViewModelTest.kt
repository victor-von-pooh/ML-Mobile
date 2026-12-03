package io.github.victor_von_pooh.mlmobile.ui.problems

import io.github.victor_von_pooh.mlmobile.data.ApiProblem
import io.github.victor_von_pooh.mlmobile.data.ApiResult
import io.github.victor_von_pooh.mlmobile.data.Problem
import io.github.victor_von_pooh.mlmobile.data.Snapshot
import io.github.victor_von_pooh.mlmobile.testing.FakeSnapshotSlot
import io.github.victor_von_pooh.mlmobile.ui.common.AutoRetry
import io.github.victor_von_pooh.mlmobile.ui.common.Loadable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/**
 * 問題の一覧と進捗の画面の ViewModel を確認する.
 *
 * viewModelScope は画面のスレッド (Dispatchers.Main) で動くので, テストのスレッドに差し替える.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ProblemsViewModelTest {
    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun reloadsAutomaticallyAfterNetworkError() = runTest {
        val problems = listOf(Problem(id = "a1b2c3d4e5f6", name = "解約の引き止め"))
        val answers = ArrayDeque(
            listOf<ApiResult<List<Problem>>>(ApiResult.Failed(ApiProblem.Unreachable), ApiResult.Ok(problems)),
        )
        val viewModel = ProblemsViewModel(autoRetry = AutoRetry.Default) { answers.removeFirst() }

        // ML-Studio を起動し直した直後の失敗. 理由を残したまま再読み込みを待つ
        viewModel.refresh()
        assertEquals(Loadable<List<Problem>>(problem = ApiProblem.Unreachable, loading = true), viewModel.state.value)
        testScheduler.advanceTimeBy(2_000)
        testScheduler.runCurrent()
        assertEquals(Loadable(value = problems), viewModel.state.value)
    }

    @Test
    fun doesNotReloadAutomaticallyWhenTokenIsRejected() = runTest {
        var calls = 0
        val viewModel = ProblemsViewModel(autoRetry = AutoRetry.Default) {
            calls++
            ApiResult.Failed(ApiProblem.Unauthorized)
        }

        viewModel.refresh()
        testScheduler.advanceTimeBy(30_000)
        testScheduler.runCurrent()
        assertEquals(1, calls)
        assertEquals(Loadable<List<Problem>>(problem = ApiProblem.Unauthorized), viewModel.state.value)
    }

    @Test
    fun loadsOnRefresh() = runTest {
        val answers = ArrayDeque(
            listOf<ApiResult<List<Problem>>>(
                ApiResult.Ok(listOf(Problem(id = "a1b2c3d4e5f6", name = "解約の引き止め"))),
                ApiResult.Failed(ApiProblem.Unreachable),
            ),
        )
        val viewModel = ProblemsViewModel { answers.removeFirst() }

        // 作っただけでは読まない (画面が見えたときに画面の側が読ませる)
        assertEquals(Loadable<List<Problem>>(), viewModel.state.value)
        viewModel.refresh()
        val problems = listOf(Problem(id = "a1b2c3d4e5f6", name = "解約の引き止め"))
        assertEquals(Loadable(value = problems), viewModel.state.value)

        // 再読み込みが失敗しても, 前に読めた一覧は残す
        viewModel.refresh()
        assertEquals(Loadable(value = problems, problem = ApiProblem.Unreachable), viewModel.state.value)
    }

    @Test
    fun showsSnapshotWhenCannotReachStudio() = runTest {
        val saved = Snapshot(listOf(Problem(id = "a1b2c3d4e5f6", name = "解約の引き止め")), "2026-12-01T10:00:00+09:00")
        val viewModel = ProblemsViewModel(openSnapshot = { FakeSnapshotSlot(saved) }) {
            ApiResult.Failed(ApiProblem.TimedOut)
        }

        viewModel.refresh()

        assertEquals(Loadable(problem = ApiProblem.TimedOut, snapshot = saved), viewModel.state.value)
    }
}
