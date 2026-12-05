package io.github.victor_von_pooh.mlmobile.ui.training

import io.github.victor_von_pooh.mlmobile.data.ApiProblem
import io.github.victor_von_pooh.mlmobile.data.ApiResult
import io.github.victor_von_pooh.mlmobile.data.Curve
import io.github.victor_von_pooh.mlmobile.data.RunningJob
import io.github.victor_von_pooh.mlmobile.data.RunningJobs
import io.github.victor_von_pooh.mlmobile.data.Snapshot
import io.github.victor_von_pooh.mlmobile.data.TrainingJob
import io.github.victor_von_pooh.mlmobile.testing.FakeSnapshotSlot
import io.github.victor_von_pooh.mlmobile.ui.common.Loadable
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/** 学習の進捗の ViewModel (一覧, 選び, 止める操作) と曲線の ViewModel を確認する. viewModelScope はテストのスレッドに差し替える. */
@OptIn(ExperimentalCoroutinesApi::class)
class TrainingViewModelTest {
    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private val running = TrainingJob(job = "j2", state = "running")
    private val stopped = TrainingJob(job = "j2", state = "stopped")

    @Test
    fun selectKeepsJobSelectedUnlikeToggle() = runTest {
        val viewModel = TrainingViewModel(clock = { 0L }, loadJobs = { ApiResult.Ok(listOf(running)) }, stopJob = { ApiResult.Ok(running) })

        viewModel.select("j2")
        viewModel.select("j2")

        assertEquals("j2", viewModel.selectedJob.value)
    }

    @Test
    fun remembersJobOpenedFromResultUntilAnotherIsChosen() = runTest {
        val viewModel = TrainingViewModel(clock = { 0L }, loadJobs = { ApiResult.Ok(listOf(running)) }, stopJob = { ApiResult.Ok(running) })

        // 結果の詳細から開いたジョブを保持する (一覧に無ければ画面が理由を表示する)
        viewModel.select("a1b2c3d4e5f6", fromResult = true)
        assertEquals("a1b2c3d4e5f6", viewModel.resultJob.value)
        assertEquals("a1b2c3d4e5f6", viewModel.selectedJob.value)

        // 別のジョブを選んだら空にする. 他のタブから開いたときも空にする
        viewModel.toggleSelect("j2")
        assertNull(viewModel.resultJob.value)
        viewModel.select("a1b2c3d4e5f6", fromResult = true)
        viewModel.select("j2")
        assertNull(viewModel.resultJob.value)
    }

    @Test
    fun showsSnapshotOfJobsWhenCannotReachStudio() = runTest {
        val saved = Snapshot(listOf(running), "2026-12-01T10:00:00+09:00")
        val viewModel = TrainingViewModel(
            clock = { 0L },
            loadJobs = { ApiResult.Failed(ApiProblem.Unreachable) },
            stopJob = { ApiResult.Ok(running) },
            openSnapshot = { FakeSnapshotSlot(saved) },
        )

        viewModel.refresh()

        assertEquals(Loadable(problem = ApiProblem.Unreachable, snapshot = saved), viewModel.state.value)
    }

    @Test
    fun keepsLoadedTimeAcrossFailedRefresh() = runTest {
        val answers = ArrayDeque(
            listOf<ApiResult<List<TrainingJob>>>(ApiResult.Ok(listOf(running)), ApiResult.Failed(ApiProblem.Unreachable)),
        )
        var now = 5_000L
        val viewModel = TrainingViewModel({ answers.removeFirst() }, { ApiResult.Ok(running) }, clock = { now })

        viewModel.refresh()
        now = 125_000L
        viewModel.refresh()

        // 起点は ViewModel が保持するので, カードを描き直しても (回転など) 戻らない. 失敗した再読み込みでも変わらない
        assertEquals(5_000L, viewModel.state.value.loadedAtMs)
        assertEquals(listOf(running), viewModel.state.value.value)
    }

    @Test
    fun loadsOnRefreshAndKeepsListOnFailure() = runTest {
        val answers = ArrayDeque(
            listOf<ApiResult<List<TrainingJob>>>(ApiResult.Ok(listOf(running)), ApiResult.Failed(ApiProblem.Unreachable)),
        )
        val viewModel = TrainingViewModel({ answers.removeFirst() }, { ApiResult.Ok(running) }, { 0L })

        // 作っただけでは読まない
        assertEquals(Loadable<List<TrainingJob>>(), viewModel.state.value)
        viewModel.refresh()
        assertEquals(Loadable(value = listOf(running), loadedAtMs = 0L), viewModel.state.value)
        viewModel.refresh()
        assertEquals(Loadable(value = listOf(running), problem = ApiProblem.Unreachable, loadedAtMs = 0L), viewModel.state.value)
    }

    @Test
    fun togglesSelectedJob() = runTest {
        val viewModel = TrainingViewModel({ ApiResult.Ok(emptyList()) }, { ApiResult.Ok(running) }, { 0L })

        assertNull(viewModel.selectedJob.value)
        viewModel.toggleSelect("j2")
        assertEquals("j2", viewModel.selectedJob.value)
        viewModel.toggleSelect("j1")
        assertEquals("j1", viewModel.selectedJob.value)
        viewModel.toggleSelect("j1")
        assertNull(viewModel.selectedJob.value)
    }

    @Test
    fun stopReloadsListAndTellsRequested() = runTest {
        val listAnswers = ArrayDeque(listOf(listOf(running), listOf(stopped)))
        val requests = mutableListOf<String>()
        val viewModel = TrainingViewModel(
            clock = { 0L },
            loadJobs = { ApiResult.Ok(listAnswers.removeFirst()) },
            stopJob = { requests += it; ApiResult.Ok(running) },
        )
        viewModel.refresh()

        viewModel.stop("j2")

        assertEquals(listOf("j2"), requests)
        assertEquals(StopState(requestedJob = "j2"), viewModel.stop.value)
        // 止めた後に一覧を再読み込みしている
        assertEquals("stopped", viewModel.state.value.value!!.single().state)
    }

    @Test
    fun stopDuringLoadReadsAgainAfterIt() = runTest {
        // 読んでいる途中に止めても, 止めた後の状態をもう一度読む (読んでいる途中の応答は止める前かもしれない)
        val gate = CompletableDeferred<Unit>()
        val answers = ArrayDeque(listOf(listOf(running), listOf(this@TrainingViewModelTest.stopped)))
        var loads = 0
        val viewModel = TrainingViewModel(
            clock = { 0L },
            loadJobs = { loads++; if (loads == 1) gate.await(); ApiResult.Ok(answers.removeFirst()) },
            stopJob = { ApiResult.Ok(running) },
        )
        viewModel.refresh()

        viewModel.stop("j2")
        gate.complete(Unit)

        assertEquals(2, loads)
        assertEquals("stopped", viewModel.state.value.value!!.single().state)
        assertEquals(false, viewModel.state.value.loading)
    }

    @Test
    fun stopFailureShowsProblemAndReloads() = runTest {
        var loads = 0
        val viewModel = TrainingViewModel(
            clock = { 0L },
            loadJobs = { loads++; ApiResult.Ok(listOf(running)) },
            stopJob = { ApiResult.Failed(ApiProblem.UnexpectedStatus(409)) },
        )

        viewModel.stop("j2")

        assertEquals(StopState(problem = ApiProblem.UnexpectedStatus(409)), viewModel.stop.value)
        assertEquals(1, loads)
        viewModel.dismissStopProblem()
        assertEquals(StopState(), viewModel.stop.value)
    }

    @Test
    fun ignoresSecondStopWhileStopping() = runTest {
        val gate = CompletableDeferred<ApiResult<TrainingJob>>()
        var calls = 0
        val viewModel = TrainingViewModel(
            clock = { 0L },
            loadJobs = { ApiResult.Ok(listOf(running)) },
            stopJob = { calls++; gate.await() },
        )

        viewModel.stop("j2")
        assertEquals(StopState(stopping = "j2"), viewModel.stop.value)
        viewModel.stop("j2")
        gate.complete(ApiResult.Ok(running))

        // 送っている間の 2 度目は受けない
        assertEquals(1, calls)
        assertEquals(StopState(requestedJob = "j2"), viewModel.stop.value)
    }

    @Test
    fun stopTurnsUnexpectedExceptionIntoUnreachable() = runTest {
        val viewModel = TrainingViewModel(
            clock = { 0L },
            loadJobs = { ApiResult.Ok(listOf(running)) },
            stopJob = { error("想定外") },
        )

        viewModel.stop("j2")

        assertEquals(StopState(problem = ApiProblem.Unreachable), viewModel.stop.value)
    }

    @Test
    fun curveLoadsAndKeepsOnFailure() = runTest {
        val curve = Curve(monitor = "valid/loss")
        val answers = ArrayDeque(listOf<ApiResult<Curve>>(ApiResult.Ok(curve), ApiResult.Failed(ApiProblem.NotFound)))
        val viewModel = CurveViewModel { answers.removeFirst() }

        viewModel.refresh()
        assertEquals(Loadable(value = curve), viewModel.state.value)
        viewModel.refresh()
        assertEquals(Loadable(value = curve, problem = ApiProblem.NotFound), viewModel.state.value)
    }

    @Test
    fun rerunReloadsListAndShowsStarted() = runTest {
        val answers = ArrayDeque(listOf(listOf(stopped), listOf(running, stopped)))
        val requests = mutableListOf<String>()
        val viewModel = TrainingViewModel(
            clock = { 0L },
            loadJobs = { ApiResult.Ok(answers.removeFirst()) },
            stopJob = { ApiResult.Ok(running) },
            rerunJob = { requests += it; ApiResult.Ok(running) },
        )
        viewModel.refresh()

        viewModel.rerun("j2")

        assertEquals(listOf("j2"), requests)
        assertEquals(RerunState(startedFrom = "j2"), viewModel.rerun.value)
        // 開始した後に再読み込みし, 新しいジョブが一覧に表示される
        assertEquals(2, viewModel.state.value.value!!.size)
    }

    @Test
    fun rerunFailureShowsProblemAndReloads() = runTest {
        var loads = 0
        val viewModel = TrainingViewModel(
            clock = { 0L },
            loadJobs = { loads++; ApiResult.Ok(listOf(stopped)) },
            stopJob = { ApiResult.Ok(running) },
            rerunJob = { ApiResult.Failed(ApiProblem.TimedOut) },
        )

        viewModel.rerun("j2")

        assertEquals(RerunState(problem = ApiProblem.TimedOut), viewModel.rerun.value)
        // 時間切れでも Mac では学習が開始していることがあるので, 一覧を再読み込みする
        assertEquals(1, loads)
        viewModel.dismissRerunProblem()
        assertEquals(RerunState(), viewModel.rerun.value)
    }

    @Test
    fun rerunDuringLoadReadsAgainAfterIt() = runTest {
        // 読んでいる途中にやり直しの応答を受け取っても, 開始した後の状態をもう一度読む (読んでいる途中の応答は開始の前かもしれない)
        val gate = CompletableDeferred<Unit>()
        val answers = ArrayDeque(listOf(listOf(stopped), listOf(running, stopped)))
        var loads = 0
        val viewModel = TrainingViewModel(
            clock = { 0L },
            loadJobs = { loads++; if (loads == 1) gate.await(); ApiResult.Ok(answers.removeFirst()) },
            stopJob = { ApiResult.Ok(running) },
            rerunJob = { ApiResult.Ok(running) },
        )
        viewModel.refresh()

        viewModel.rerun("j2")
        gate.complete(Unit)

        assertEquals(2, loads)
        assertEquals(2, viewModel.state.value.value!!.size)
        assertEquals(false, viewModel.state.value.loading)
    }

    @Test
    fun ignoresAnotherRerunWhileRerunning() = runTest {
        val gate = CompletableDeferred<ApiResult<TrainingJob>>()
        val requests = mutableListOf<String>()
        val viewModel = TrainingViewModel(
            clock = { 0L },
            loadJobs = { ApiResult.Ok(listOf(stopped)) },
            stopJob = { ApiResult.Ok(running) },
            rerunJob = { requests += it; gate.await() },
        )

        viewModel.rerun("j2")
        assertEquals(RerunState(rerunning = "j2"), viewModel.rerun.value)
        // 送っている間は, 同じジョブも別のジョブも受けない
        viewModel.rerun("j2")
        viewModel.rerun("j9")
        gate.complete(ApiResult.Ok(running))

        assertEquals(listOf("j2"), requests)
        assertEquals(RerunState(startedFrom = "j2"), viewModel.rerun.value)
    }

    @Test
    fun rerunTurnsUnexpectedExceptionIntoLostAfterSending() = runTest {
        val viewModel = TrainingViewModel(
            clock = { 0L },
            loadJobs = { ApiResult.Ok(listOf(stopped)) },
            stopJob = { ApiResult.Ok(running) },
            rerunJob = { error("想定外") },
        )

        viewModel.rerun("j2")

        // 送ったかどうかが分からないので, 送った後に切れたときと同じに扱う
        assertEquals(RerunState(problem = ApiProblem.LostAfterSending), viewModel.rerun.value)
    }
}

/** 全ての問題の実行中の学習の ViewModel を確認する. */
@OptIn(ExperimentalCoroutinesApi::class)
class RunningJobsViewModelTest {
    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private val item = RunningJob("p1", "解約の引き止め", TrainingJob(job = "j1", state = "running"))

    @Test
    fun loadsItemsAndFailedCount() = runTest {
        val viewModel = RunningJobsViewModel({ ApiResult.Ok(RunningJobs(listOf(item), failed = 2)) }, clock = { 7L })

        viewModel.refresh()

        assertEquals(Loadable(value = listOf(item), loadedAtMs = 7L), viewModel.state.value)
        assertEquals(2, viewModel.failed.value)
    }

    @Test
    fun loadsTruncatedFlagAndResetsItWhenReloadFails() = runTest {
        val answers = ArrayDeque(
            listOf<ApiResult<RunningJobs>>(ApiResult.Ok(RunningJobs(listOf(item), truncated = true)), ApiResult.Failed(ApiProblem.Unreachable)),
        )
        val viewModel = RunningJobsViewModel({ answers.removeFirst() }, clock = { 0L })

        viewModel.refresh()
        assertEquals(true, viewModel.truncated.value)
        viewModel.refresh()

        assertEquals(false, viewModel.truncated.value)
    }

    @Test
    fun resetsFailedCountWhenReloadFails() = runTest {
        val answers = ArrayDeque(
            listOf<ApiResult<RunningJobs>>(ApiResult.Ok(RunningJobs(listOf(item), failed = 2)), ApiResult.Failed(ApiProblem.Unreachable)),
        )
        val viewModel = RunningJobsViewModel({ answers.removeFirst() }, clock = { 0L })

        viewModel.refresh()
        viewModel.refresh()

        assertEquals(0, viewModel.failed.value)
    }

    @Test
    fun showsSnapshotWhenCannotReachStudio() = runTest {
        val saved = Snapshot(listOf(item), "2026-12-01T10:00:00+09:00")
        val viewModel = RunningJobsViewModel(
            { ApiResult.Failed(ApiProblem.Unreachable) },
            clock = { 0L },
            openSnapshot = { FakeSnapshotSlot(saved) },
        )

        viewModel.refresh()

        assertEquals(Loadable(problem = ApiProblem.Unreachable, snapshot = saved), viewModel.state.value)
    }

    @Test
    fun autoRefreshOnlyWhileSomethingRuns() {
        val running = TrainingJob(job = "j2", state = "running")
        val finishing = TrainingJob(job = "j3", state = "finishing")
        val completed = TrainingJob(job = "j1", state = "completed")
        val unknown = TrainingJob(job = "j4", state = null)
        val section = RunningJob("p1", "解約の引き止め", running)

        // 一覧に実行中か後の処理中のジョブがあれば読み直す
        assertEquals(true, needsAutoRefresh(Loadable(value = listOf(completed, running)), null))
        assertEquals(true, needsAutoRefresh(Loadable(value = listOf(finishing)), null))
        // 終わったジョブと状態の分からないジョブだけなら読み直さない (やり直しで始めたジョブも, 完了すればここに入る)
        assertEquals(false, needsAutoRefresh(Loadable(value = listOf(completed, unknown)), Loadable(value = emptyList())))
        // 一覧に無くても, 実行中の学習の欄にあれば読み直す (問題を選んでいないときも含む)
        assertEquals(true, needsAutoRefresh(Loadable(value = listOf(completed)), Loadable(value = listOf(section))))
        assertEquals(true, needsAutoRefresh(null, Loadable(value = listOf(section))))
        assertEquals(false, needsAutoRefresh(null, Loadable(value = emptyList())))
        // まだ読めていないときは読み直さない
        assertEquals(false, needsAutoRefresh(Loadable(loading = true), null))
    }

    @Test
    fun autoRefreshStopsAfterFailureOrWithSnapshot() {
        val running = TrainingJob(job = "j2", state = "running")
        val section = RunningJob("p1", "解約の引き止め", running)

        // 最後の読み込みが失敗したら, 前に読めた一覧に動いている学習があっても読み直さない
        assertEquals(false, needsAutoRefresh(Loadable(value = listOf(running), problem = ApiProblem.Unreachable), null))
        assertEquals(
            false,
            needsAutoRefresh(Loadable(value = listOf(running)), Loadable(value = listOf(section), problem = ApiProblem.NotFound)),
        )
        // 最後に読めた一覧を表示している間も読み直さない
        assertEquals(
            false,
            needsAutoRefresh(Loadable(problem = ApiProblem.Unreachable, snapshot = Snapshot(listOf(running), "2026-12-05T12:58:34")), null),
        )
    }
}
