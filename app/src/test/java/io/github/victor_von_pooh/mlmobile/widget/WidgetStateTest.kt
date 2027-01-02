package io.github.victor_von_pooh.mlmobile.widget

import io.github.victor_von_pooh.mlmobile.testing.SAMPLE_SCREEN_NAMES
import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.data.ApiProblem
import io.github.victor_von_pooh.mlmobile.data.ApiResult
import io.github.victor_von_pooh.mlmobile.data.EpochProgress
import io.github.victor_von_pooh.mlmobile.data.ItemCount
import io.github.victor_von_pooh.mlmobile.data.RunningJob
import io.github.victor_von_pooh.mlmobile.data.RunningJobs
import io.github.victor_von_pooh.mlmobile.data.TrainingJob
import io.github.victor_von_pooh.mlmobile.ui.common.Message
import androidx.compose.ui.unit.dp
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** ウィジェットに表示する状態の決め方と, 3 行の文の振り分けを確認する. */
class WidgetStateTest {
    private val problem = WidgetProblem("a1b2c3d4e5f6", "解約の引き止め", connection = 1)
    private val utc = ZoneId.of("UTC")

    private fun job(state: String?, current: Double? = null, total: Double? = null) =
        TrainingJob(job = "j1", state = state, epoch = EpochProgress(current, total))

    private fun runningJob(problemId: String, name: String, jobId: String, startedAt: String?, state: String = "running") =
        RunningJob(problemId, name, TrainingJob(job = jobId, state = state, startedAt = startedAt, epoch = EpochProgress(3.0, 10.0)))

    @Test
    fun noProblemShowsNewestRunningWithOthers() {
        val running = ApiResult.Ok(
            RunningJobs(
                listOf(
                    runningJob("p1", "古い", "j1", "2026-12-01T09:00:00+09:00"),
                    runningJob("p2", "新しい", "j2", "2026-12-01T10:00:00+09:00"),
                    runningJob("p3", "時刻なし", "j3", null),
                ),
            ),
        )
        assertEquals(
            WidgetState.Job("p2", "新しい", "running", 3, 10, jobId = "j2", others = 2, connection = 5),
            widgetStateOf(true, null, null, running, connection = 5),
        )
    }

    @Test
    fun noProblemRunningJobCarriesConnectionMark() {
        val running = ApiResult.Ok(RunningJobs(listOf(runningJob("p1", "A", "j1", null))))
        assertEquals(42, (widgetStateOf(true, null, null, running, connection = 42) as WidgetState.Job).connection)
    }

    @Test
    fun mergeRunningKeepsPreviousJobWhenReadFails() {
        val previous = WidgetSnapshot(WidgetState.Job("p1", "A", "running", 3, 10, "j1", 0, connection = 7), 1_000L)
        val failed = ApiResult.Failed(ApiProblem.Unreachable)
        val merged = mergeRunningSnapshot(previous, WidgetState.NoProblem, failed, 7, 9_000L)
        assertEquals(previous.copy(failure = WidgetFailure.Unreadable), merged)
        val unauthorized = mergeRunningSnapshot(previous, WidgetState.NoProblem, ApiResult.Failed(ApiProblem.Unauthorized), 7, 9_000L)
        assertEquals(WidgetFailure.Reconnect, unauthorized.failure)
    }

    @Test
    fun mergeRunningDropsPreviousJobOfOtherConnectionOrSuccess() {
        val previous = WidgetSnapshot(WidgetState.Job("p1", "A", "running", 3, 10, "j1", 0, connection = 7), 1_000L)
        val failed = ApiResult.Failed(ApiProblem.Unreachable)
        assertEquals(WidgetSnapshot(WidgetState.NoProblem, 9_000L), mergeRunningSnapshot(previous, WidgetState.NoProblem, failed, 8, 9_000L))
        // 実行中が 0 件の成功は前の 1 件を残さない
        val empty = ApiResult.Ok(RunningJobs(emptyList()))
        assertEquals(WidgetSnapshot(WidgetState.NoProblem, 9_000L), mergeRunningSnapshot(previous, WidgetState.NoProblem, empty, 7, 9_000L))
        // 選んだ問題のジョブ (jobId なし) は残さない
        val selected = WidgetSnapshot(WidgetState.Job("p1", "A", "running", 3, 10), 1_000L)
        assertEquals(WidgetSnapshot(WidgetState.NoProblem, 9_000L), mergeRunningSnapshot(selected, WidgetState.NoProblem, failed, null, 9_000L))
    }

    @Test
    fun readsSnapshotSavedByPreviousVersion() {
        // jobId, others, connection が無い保存でも読める
        val saved = """{"state":{"type":"io.github.victor_von_pooh.mlmobile.widget.WidgetState.Job","problemId":"p1","problemName":"A","state":"running","epoch":3,"epochTotal":10},"updatedAtMillis":5}"""
        val decoded = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }.decodeFromString(WidgetSnapshot.serializer(), saved)
        assertEquals(WidgetState.Job("p1", "A", "running", 3, 10), decoded.state)
    }

    @Test
    fun noProblemWithSingleRunningHasNoOthers() {
        val running = ApiResult.Ok(RunningJobs(listOf(runningJob("p1", "A", "j1", null))))
        assertEquals(0, (runningWidgetState(running) as WidgetState.Job).others)
    }

    @Test
    fun noProblemWithoutRunningStaysNoProblem() {
        assertEquals(WidgetState.NoProblem, runningWidgetState(ApiResult.Ok(RunningJobs(emptyList()))))
        assertEquals(WidgetState.NoProblem, runningWidgetState(ApiResult.Failed(ApiProblem.Unreachable)))
        assertEquals(WidgetState.NoProblem, runningWidgetState(null))
        assertEquals(WidgetState.NotConnected, runningWidgetState(ApiResult.Failed(ApiProblem.NoConnection)))
    }

    @Test
    fun selectedProblemIgnoresRunningList() {
        val running = ApiResult.Ok(RunningJobs(listOf(runningJob("p9", "別", "j9", null))))
        assertEquals(
            WidgetState.NoTraining(problem.id, problem.name),
            widgetStateOf(true, problem, ApiResult.Ok(emptyList()), running),
        )
    }

    @Test
    fun othersAreAddedToStatusAndSpoken() {
        val state = WidgetState.Job("p2", "新しい", "running", 3, 10, jobId = "j2", others = 1)
        val text = widgetText(WidgetSnapshot(state, 0L), SAMPLE_SCREEN_NAMES, utc)
        assertEquals(Message(R.string.widget_with_others, listOf(Message(R.string.widget_running_of, listOf("実行中", 3, 10)), 1)), text.status)
        assertEquals(Message(R.string.widget_with_others, listOf(Message(R.string.widget_running_spoken, listOf("実行中", 3, 10)), 1)), text.statusSpoken)
    }

    @Test
    fun notConnectedComesFirst() {
        // 接続していなければ, 問題を選んでいても読まない
        assertEquals(WidgetState.NotConnected, widgetStateOf(false, problem, null))
    }

    @Test
    fun noProblemSelected() {
        assertEquals(WidgetState.NoProblem, widgetStateOf(true, null, null))
    }

    @Test
    fun noTrainingYet() {
        assertEquals(
            WidgetState.NoTraining(problem.id, problem.name),
            widgetStateOf(true, problem, ApiResult.Ok(emptyList())),
        )
    }

    @Test
    fun prefersRunningJobOverNewerFinishedOne() {
        val jobs = listOf(job("completed"), job("running", 12.0, 20.0))
        assertEquals(
            WidgetState.Job(problem.id, problem.name, "running", 12, 20),
            widgetStateOf(true, problem, ApiResult.Ok(jobs)),
        )
    }

    @Test
    fun usesNewestJobWhenNoneIsRunning() {
        val jobs = listOf(job("failed"), job("completed"))
        val state = widgetStateOf(true, problem, ApiResult.Ok(jobs)) as WidgetState.Job
        assertEquals("failed", state.state)
    }

    @Test
    fun dropsUnusableTotalEpoch() {
        val state = widgetStateOf(true, problem, ApiResult.Ok(listOf(job("running", 3.0, 0.0)))) as WidgetState.Job
        assertEquals(3, state.epoch)
        assertNull(state.epochTotal)
    }

    @Test
    fun classifiesFailures() {
        fun of(p: ApiProblem) = widgetStateOf(true, problem, ApiResult.Failed(p))
        assertEquals(WidgetState.Unreadable(problem.id, problem.name, needsReconnect = true), of(ApiProblem.Unauthorized))
        assertEquals(WidgetState.Unreadable(problem.id, problem.name, needsReconnect = false), of(ApiProblem.Unreachable))
        assertEquals(WidgetState.Unreadable(problem.id, problem.name, needsReconnect = false), of(ApiProblem.ServerError(502)))
        assertEquals(WidgetState.NotConnected, of(ApiProblem.NoConnection))
    }

    @Test
    fun runningTextShowsEpoch() {
        val snapshot = WidgetSnapshot(WidgetState.Job(problem.id, problem.name, "running", 12, 20), 0L)
        val text = widgetText(snapshot, SAMPLE_SCREEN_NAMES, zone = utc)
        assertEquals(Message(R.string.widget_problem, listOf("解約の引き止め")), text.problem)
        assertEquals(Message(R.string.widget_running_of, listOf("実行中", 12, 20)), text.status)
        assertEquals(Message(R.string.widget_updated, listOf("0:00")), text.updated)
    }

    @Test
    fun runningTextWithoutTotal() {
        val withCurrent = WidgetSnapshot(WidgetState.Job("a", "n", "running", 4, null), 0L)
        assertEquals(Message(R.string.widget_running_current, listOf("実行中", 4)), widgetText(withCurrent, SAMPLE_SCREEN_NAMES, utc).status)
        val none = WidgetSnapshot(WidgetState.Job("a", "n", "running", null, null, stateName = "実行中"), 0L)
        assertEquals(Message(R.string.value_text, listOf("実行中")), widgetText(none, SAMPLE_SCREEN_NAMES, utc).status)
    }

    /** 件数で数える学習. ML-Studio は 1 エポックの学習と同じ値 (1 / 1) も返す. */
    private val itemsJob = TrainingJob(
        job = "j1", state = "running", stateName = "実行中", epoch = EpochProgress(1.0, 1.0),
        progressUnit = "items", itemCount = ItemCount(300.0, 1200.0),
    )

    @Test
    fun runningTextShowsItemCount() {
        // 選んだ問題のジョブと, 問題を選んでいないときの実行中の 1 件のどちらも件数で出す
        val selected = widgetStateOf(true, problem, ApiResult.Ok(listOf(itemsJob)))
        val newest = runningWidgetState(ApiResult.Ok(RunningJobs(listOf(RunningJob("p1", "A", itemsJob)))))
        for (state in listOf(selected, newest)) {
            val text = widgetText(WidgetSnapshot(state, 0L), SAMPLE_SCREEN_NAMES, utc)
            assertEquals(Message(R.string.widget_running_items_of, listOf("実行中", "300", "1,200")), text.status)
            assertEquals(Message(R.string.widget_running_items_spoken, listOf("実行中", "300", "1,200")), text.statusSpoken)
        }
    }

    @Test
    fun itemCountWithoutTotalOrCount() {
        fun status(count: ItemCount?) = widgetStateOf(true, problem, ApiResult.Ok(listOf(itemsJob.copy(itemCount = count))))
            .let { widgetText(WidgetSnapshot(it, 0L), SAMPLE_SCREEN_NAMES, utc) }
        val current = status(ItemCount(300.0, null))
        assertEquals(Message(R.string.widget_running_items_current, listOf("実行中", "300")), current.status)
        assertEquals(current.status, current.statusSpoken)
        // 数え始める前は状態の名前だけにし, エポックの 1 / 1 を出さない
        assertEquals(Message(R.string.value_text, listOf("実行中")), status(null).status)
    }

    @Test
    fun finishedStatesHaveOwnSentences() {
        fun status(state: String?, name: String? = null) =
            widgetText(WidgetSnapshot(WidgetState.Job("a", "n", state, null, null, stateName = name), 0L), SAMPLE_SCREEN_NAMES, utc).status
        // 動いている間と知らない状態は ML-Studio が返した状態の名前. 名前が無ければ値のまま, 値も無ければ「-」
        assertEquals(Message(R.string.value_text, listOf("終了処理中")), status("finishing", "終了処理中"))
        assertEquals(Message(R.string.notification_training_completed), status("completed"))
        assertEquals(Message(R.string.notification_training_stopped), status("stopped"))
        assertEquals(Message(R.string.notification_training_failed), status("failed"))
        assertEquals(Message(R.string.value_text, listOf("未完了")), status("somethingNew", "未完了"))
        assertEquals(Message(R.string.value_text, listOf("somethingNew")), status("somethingNew"))
        assertEquals(Message(R.string.value_none), status(null))
    }

    @Test
    fun spokenEpochAvoidsSlash() {
        val snapshot = WidgetSnapshot(WidgetState.Job("a", "n", "running", 12, 20), 0L)
        assertEquals(Message(R.string.widget_running_spoken, listOf("実行中", 12, 20)), widgetText(snapshot, SAMPLE_SCREEN_NAMES, utc).statusSpoken)
    }

    @Test
    fun keepsPreviousStateWhenReadingFails() {
        val previous = WidgetSnapshot(WidgetState.Job(problem.id, problem.name, "running", 5, 20), 1_000L)
        val failed = WidgetState.Unreadable(problem.id, problem.name, needsReconnect = false)
        val merged = mergeSnapshot(previous, failed, 9_000L)
        assertEquals(previous.state, merged.state)
        assertEquals(1_000L, merged.updatedAtMillis)
        assertEquals(WidgetFailure.Unreadable, merged.failure)
        assertEquals(Message(R.string.widget_notice_unreadable), widgetText(merged, SAMPLE_SCREEN_NAMES, utc).notice)
        assertEquals(WidgetFailure.Reconnect, mergeSnapshot(previous, failed.copy(needsReconnect = true), 9_000L).failure)
    }

    @Test
    fun doesNotKeepStateOfAnotherProblem() {
        val previous = WidgetSnapshot(WidgetState.Job("other", "別の問題", "running", 5, 20), 1_000L)
        val failed = WidgetState.Unreadable(problem.id, problem.name, needsReconnect = false)
        assertEquals(WidgetSnapshot(failed, 9_000L), mergeSnapshot(previous, failed, 9_000L))
    }

    @Test
    fun successClearsFailure() {
        val previous = WidgetSnapshot(WidgetState.NoProblem, 1_000L, WidgetFailure.Unreadable)
        val fresh = WidgetState.NoTraining(problem.id, problem.name)
        assertEquals(WidgetSnapshot(fresh, 9_000L), mergeSnapshot(previous, fresh, 9_000L))
    }

    @Test
    fun shortSentencesForStatesWithoutJob() {
        fun text(state: WidgetState) = widgetText(WidgetSnapshot(state, 0L), SAMPLE_SCREEN_NAMES, utc)
        assertNull(text(WidgetState.NotConnected).problem)
        assertEquals(Message(R.string.widget_not_connected), text(WidgetState.NotConnected).status)
        assertEquals(Message(R.string.widget_no_problem), text(WidgetState.NoProblem).status)
        assertEquals(Message(R.string.widget_no_training), text(WidgetState.NoTraining("a", "n")).status)
        assertEquals(Message(R.string.widget_reconnect), text(WidgetState.Unreadable("a", "n", true)).status)
        assertEquals(Message(R.string.widget_unreadable), text(WidgetState.Unreadable("a", "n", false)).status)
    }

    @Test
    fun neverUpdated() {
        val text = widgetText(null, SAMPLE_SCREEN_NAMES, zone = utc)
        assertEquals(Message(R.string.widget_never_updated), text.status)
        assertNull(text.problem)
    }

    @Test
    fun formatsUpdatedTimeInZone() {
        val snapshot = WidgetSnapshot(WidgetState.NoProblem, 1_700_000_000_000L) // 2023-11-14 22:13:20 UTC
        assertEquals(
            Message(R.string.widget_updated, listOf("7:13")),
            widgetText(snapshot, SAMPLE_SCREEN_NAMES, ZoneId.of("Asia/Tokyo")).updated,
        )
    }

    @Test
    fun sizeFollowsCells() {
        // LocalSize が取る値は 2 つの目安だけ (Responsive)
        assertEquals(WidgetSize.Small, widgetSizeOf(110.dp, 40.dp))
        assertEquals(WidgetSize.Regular, widgetSizeOf(180.dp, 100.dp))
    }

    @Test
    fun compactStatusIsOneShortLine() {
        val running = widgetText(WidgetSnapshot(WidgetState.Job("a", "n", "running", 12, 20), 0L), SAMPLE_SCREEN_NAMES, utc)
        assertEquals(Message(R.string.widget_running_of, listOf("実行中", 12, 20)), running.compactStatus)
        val done = widgetText(WidgetSnapshot(WidgetState.Job("a", "n", "completed", null, null), 0L), SAMPLE_SCREEN_NAMES, utc)
        assertEquals(Message(R.string.notification_training_completed), done.compactStatus)
        fun compact(state: WidgetState) = widgetText(WidgetSnapshot(state, 0L), SAMPLE_SCREEN_NAMES, utc).compactStatus
        assertEquals(Message(R.string.widget_not_connected_compact), compact(WidgetState.NotConnected))
        assertEquals(Message(R.string.widget_no_problem_compact), compact(WidgetState.NoProblem))
        assertEquals(Message(R.string.widget_no_training_compact), compact(WidgetState.NoTraining("a", "n")))
        assertEquals(Message(R.string.widget_reconnect_compact), compact(WidgetState.Unreadable("a", "n", true)))
        assertEquals(Message(R.string.widget_unreadable_compact), compact(WidgetState.Unreadable("a", "n", false)))
        assertEquals(Message(R.string.widget_never_updated), widgetText(null, SAMPLE_SCREEN_NAMES, utc).compactStatus)
    }

    @Test
    fun spokenPartsKeepProblemNameInEverySize() {
        val snapshot = WidgetSnapshot(WidgetState.Job(problem.id, problem.name, "running", 12, 20), 0L)
        val text = widgetText(snapshot, SAMPLE_SCREEN_NAMES, utc)
        val problemLine = Message(R.string.widget_problem, listOf("解約の引き止め"))
        val spokenStatus = Message(R.string.widget_running_spoken, listOf("実行中", 12, 20))
        val open = Message(R.string.widget_open_spoken)
        assertEquals(
            listOf(problemLine, spokenStatus, Message(R.string.widget_updated, listOf("0:00")), open),
            spokenParts(text, WidgetSize.Regular),
        )
        assertEquals(listOf(problemLine, spokenStatus, open), spokenParts(text, WidgetSize.Small))
    }

    @Test
    fun smallSpokenPartsKeepFailureNotice() {
        val previous = WidgetSnapshot(WidgetState.Job(problem.id, problem.name, "running", 5, 20), 1_000L)
        val failed = WidgetState.Unreadable(problem.id, problem.name, needsReconnect = false)
        val text = widgetText(mergeSnapshot(previous, failed, 9_000L), SAMPLE_SCREEN_NAMES, utc)
        assertEquals(true, Message(R.string.widget_notice_unreadable) in spokenParts(text, WidgetSize.Small))
    }
}
