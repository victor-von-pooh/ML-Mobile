package io.github.victor_von_pooh.mlmobile.ui.results

import io.github.victor_von_pooh.mlmobile.data.ApiProblem
import io.github.victor_von_pooh.mlmobile.data.ApiResult
import io.github.victor_von_pooh.mlmobile.data.InferenceResult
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

/** 結果の要約の ViewModel を確かめる. viewModelScope はテストの糸に差し替える. */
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

    private val first = InferenceResult(id = "r1", bundle = "一式")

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
        // 読み直しに失敗しても, 前の一覧を残して理由を足す
        viewModel.refresh()
        assertEquals(Loadable(value = listOf(first), problem = ApiProblem.Unreachable), viewModel.state.value)
    }

    @Test
    fun keepsEmptyListAsLoaded() = runTest {
        val viewModel = ResultsViewModel { ApiResult.Ok(emptyList()) }

        viewModel.refresh()

        assertEquals(Loadable(value = emptyList<InferenceResult>()), viewModel.state.value)
    }

    @Test
    fun remembersAcknowledgedIdsAcrossRefreshes() = runTest {
        val viewModel = ResultsViewModel { ApiResult.Ok(listOf(first)) }

        assertEquals(emptySet<String>(), viewModel.acknowledged.value)
        viewModel.acknowledge("r1")
        viewModel.acknowledge("r2")
        // 読み直しでは消えない
        viewModel.refresh()
        assertEquals(setOf("r1", "r2"), viewModel.acknowledged.value)
        // 結果のタブを離れたときは空にする
        viewModel.clearAcknowledged()
        assertEquals(emptySet<String>(), viewModel.acknowledged.value)
    }

    @Test
    fun detailFindsLoadedResultAndSharesAcknowledgement() = runTest {
        val viewModel = ResultsViewModel { ApiResult.Ok(listOf(first)) }
        viewModel.refresh()

        // 詳細の画面は一覧と同じ ViewModel の一覧から結果を探し, 見た状態も共有する
        assertEquals(first, findResult(viewModel.state.value.value, "r1"))
        viewModel.acknowledge("r1")
        assertEquals(setOf("r1"), viewModel.acknowledged.value)
        // 結果のタブを離れると, 一覧と詳細の両方で隠し直す
        viewModel.clearAcknowledged()
        assertEquals(emptySet<String>(), viewModel.acknowledged.value)
    }
}
