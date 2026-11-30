package io.github.victor_von_pooh.mlmobile.widget

import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.data.ApiProblem
import io.github.victor_von_pooh.mlmobile.data.ApiResult
import io.github.victor_von_pooh.mlmobile.data.EpochProgress
import io.github.victor_von_pooh.mlmobile.data.TrainingJob
import io.github.victor_von_pooh.mlmobile.ui.common.Message
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** ウィジェットに出す様子の決め方と, 3 行の文の振り分けを確かめる. */
class WidgetStateTest {
    private val problem = WidgetProblem("a1b2c3d4e5f6", "解約の引き止め")
    private val utc = ZoneId.of("UTC")

    private fun job(state: String?, current: Double? = null, total: Double? = null) =
        TrainingJob(job = "j1", state = state, epoch = EpochProgress(current, total))

    @Test
    fun notConnectedComesFirst() {
        // つないでいなければ, 問題を選んでいても読まない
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
        val text = widgetText(snapshot, hideName = false, zone = utc)
        assertEquals(Message(R.string.widget_problem, listOf("解約の引き止め")), text.problem)
        assertEquals(Message(R.string.widget_running_of, listOf(12, 20)), text.status)
        assertEquals(Message(R.string.widget_updated, listOf("0:00")), text.updated)
    }

    @Test
    fun runningTextWithoutTotal() {
        val withCurrent = WidgetSnapshot(WidgetState.Job("a", "n", "running", 4, null), 0L)
        assertEquals(Message(R.string.widget_running_current, listOf(4)), widgetText(withCurrent, false, utc).status)
        val none = WidgetSnapshot(WidgetState.Job("a", "n", "running", null, null), 0L)
        assertEquals(Message(R.string.widget_running), widgetText(none, false, utc).status)
    }

    @Test
    fun finishedStatesHaveOwnSentences() {
        fun status(state: String?) = widgetText(WidgetSnapshot(WidgetState.Job("a", "n", state, null, null), 0L), false, utc).status
        assertEquals(Message(R.string.widget_finishing), status("finishing"))
        assertEquals(Message(R.string.widget_completed), status("completed"))
        assertEquals(Message(R.string.widget_stopped), status("stopped"))
        assertEquals(Message(R.string.widget_failed), status("failed"))
        assertEquals(Message(R.string.widget_unknown), status("somethingNew"))
        assertEquals(Message(R.string.widget_unknown), status(null))
    }

    @Test
    fun hidesProblemNameWhileLocked() {
        val snapshot = WidgetSnapshot(WidgetState.Job(problem.id, problem.name, "running", 1, 2), 0L)
        val text = widgetText(snapshot, hideName = true, zone = utc)
        assertEquals(Message(R.string.widget_problem_hidden), text.problem)
        // 隠す文に名前が入らない
        assertEquals(emptyList<Any>(), text.problem?.args)
    }

    @Test
    fun shortSentencesForStatesWithoutJob() {
        fun text(state: WidgetState) = widgetText(WidgetSnapshot(state, 0L), false, utc)
        assertNull(text(WidgetState.NotConnected).problem)
        assertEquals(Message(R.string.widget_not_connected), text(WidgetState.NotConnected).status)
        assertEquals(Message(R.string.widget_no_problem), text(WidgetState.NoProblem).status)
        assertEquals(Message(R.string.widget_no_training), text(WidgetState.NoTraining("a", "n")).status)
        assertEquals(Message(R.string.widget_reconnect), text(WidgetState.Unreadable("a", "n", true)).status)
        assertEquals(Message(R.string.widget_unreadable), text(WidgetState.Unreadable("a", "n", false)).status)
    }

    @Test
    fun neverUpdated() {
        val text = widgetText(null, hideName = false, zone = utc)
        assertEquals(Message(R.string.widget_never_updated), text.status)
        assertNull(text.problem)
    }

    @Test
    fun formatsUpdatedTimeInZone() {
        val snapshot = WidgetSnapshot(WidgetState.NoProblem, 1_700_000_000_000L) // 2023-11-14 22:13:20 UTC
        assertEquals(
            Message(R.string.widget_updated, listOf("7:13")),
            widgetText(snapshot, false, ZoneId.of("Asia/Tokyo")).updated,
        )
    }
}
