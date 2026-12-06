package io.github.victor_von_pooh.mlmobile.ui.results

import io.github.victor_von_pooh.mlmobile.data.ApiProblem
import io.github.victor_von_pooh.mlmobile.data.ApiResult
import io.github.victor_von_pooh.mlmobile.data.Brief
import io.github.victor_von_pooh.mlmobile.data.InferenceResult
import io.github.victor_von_pooh.mlmobile.data.Snapshot
import io.github.victor_von_pooh.mlmobile.testing.FakeSnapshotSlot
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

/** 結果の要約の ViewModel を確認する. viewModelScope はテストのスレッドに差し替える. */
@OptIn(ExperimentalCoroutinesApi::class)
class ResultsViewModelTest {
    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private val first = InferenceResult(id = "r1", bundle = "パッケージ")

    @Test
    fun loadsOnRefreshAndKeepsListOnFailure() = runTest {
        val answers = ArrayDeque(
            listOf<ApiResult<List<InferenceResult>>>(ApiResult.Ok(listOf(first)), ApiResult.Failed(ApiProblem.Unreachable)),
        )
        val viewModel = ResultsViewModel { answers.removeFirst() }

        // 作っただけでは読まない
        assertEquals(Loadable<List<InferenceResult>>(), viewModel.state.value)
        viewModel.refresh()
        assertEquals(Loadable(value = listOf(first)), viewModel.state.value)
        // 再読み込みに失敗しても, 前の一覧を残して理由を追加する
        viewModel.refresh()
        assertEquals(Loadable(value = listOf(first), problem = ApiProblem.Unreachable), viewModel.state.value)
    }

    @Test
    fun loadsDetailAndKeepsLastOneOnFailure() = runTest {
        val detail = first.copy(brief = Brief(decided = "a", verdict = "reliable", reason = "b", next = "c", points = listOf("箇条")))
        val answers = ArrayDeque(
            listOf<ApiResult<InferenceResult>>(ApiResult.Ok(detail), ApiResult.Failed(ApiProblem.NotFound), ApiResult.Ok(detail.copy(id = "other"))),
        )
        val asked = mutableListOf<String>()
        val viewModel = ResultsViewModel(loadDetail = { asked += it; answers.removeFirst() }) { ApiResult.Ok(listOf(first)) }

        viewModel.loadDetail("r1")
        assertEquals(mapOf("r1" to detail), viewModel.details.value)
        // 読めなかったとき (古い ML-Studio の 404 など) は前に読めた詳細を残す
        viewModel.loadDetail("r1")
        assertEquals(mapOf("r1" to detail), viewModel.details.value)
        // 頼んだ結果と違う結果が返れば入れない
        viewModel.loadDetail("r1")
        assertEquals(mapOf("r1" to detail), viewModel.details.value)
        assertEquals(listOf("r1", "r1", "r1"), asked)
    }

    @Test
    fun skipsDetailWithoutLoader() = runTest {
        val viewModel = ResultsViewModel { ApiResult.Ok(listOf(first)) }

        viewModel.loadDetail("r1")

        assertEquals(emptyMap<String, InferenceResult>(), viewModel.details.value)
    }

    @Test
    fun keepsEmptyListAsLoaded() = runTest {
        val viewModel = ResultsViewModel { ApiResult.Ok(emptyList()) }

        viewModel.refresh()

        assertEquals(Loadable(value = emptyList<InferenceResult>()), viewModel.state.value)
    }

    @Test
    fun showsSnapshotWhenCannotReachStudio() = runTest {
        val slot = FakeSnapshotSlot<List<InferenceResult>>()
        val answers = ArrayDeque(
            listOf<ApiResult<List<InferenceResult>>>(ApiResult.Ok(listOf(first)), ApiResult.Failed(ApiProblem.Unreachable)),
        )
        // 前に読めたときに保存したキャッシュを, 開き直したアプリ (新しい ViewModel) で読めなかったときに表示する
        ResultsViewModel(openSnapshot = { slot }) { answers.removeFirst() }.refresh()
        val reopened = ResultsViewModel(openSnapshot = { slot }) { answers.removeFirst() }

        reopened.refresh()

        val state = reopened.state.value
        assertEquals(ApiProblem.Unreachable, state.problem)
        assertEquals(null, state.value)
        assertEquals(Snapshot(listOf(first), slot.saved!!.savedAt), state.snapshot)
    }
}
