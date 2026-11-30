package io.github.victor_von_pooh.mlmobile.ui.training

import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.data.ApiProblem
import io.github.victor_von_pooh.mlmobile.data.CurveSeries
import io.github.victor_von_pooh.mlmobile.data.EpochProgress
import io.github.victor_von_pooh.mlmobile.data.JobState
import io.github.victor_von_pooh.mlmobile.ui.common.Message
import io.github.victor_von_pooh.mlmobile.ui.common.apiProblemMessage
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** ジョブの値から画面の文への振り分けを確かめる. */
class TrainingLabelsTest {
    @Test
    fun namesEveryState() {
        assertEquals(R.string.job_state_running, jobStateName(JobState.Running))
        assertEquals(R.string.job_state_finishing, jobStateName(JobState.Finishing))
        assertEquals(R.string.job_state_completed, jobStateName(JobState.Completed))
        assertEquals(R.string.job_state_stopped, jobStateName(JobState.Stopped))
        assertEquals(R.string.job_state_failed, jobStateName(JobState.Failed))
        assertEquals(R.string.job_state_unknown, jobStateName(JobState.Unknown))
    }

    @Test
    fun formatsEpoch() {
        assertEquals(Message(R.string.training_epoch_of, listOf(3, 20)), epochMessage(EpochProgress(3.0, 20.0)))
        assertEquals(Message(R.string.training_epoch_current, listOf(3)), epochMessage(EpochProgress(3.0, null)))
        assertEquals(Message(R.string.value_none), epochMessage(EpochProgress(null, 20.0)))
        assertEquals(Message(R.string.value_none), epochMessage(null))
    }

    @Test
    fun formatsDuration() {
        assertEquals(Message(R.string.value_none), durationMessage(null))
        assertEquals(Message(R.string.duration_seconds, listOf(0L)), durationMessage(-5.0))
        assertEquals(Message(R.string.duration_seconds, listOf(59L)), durationMessage(59.4))
        assertEquals(Message(R.string.duration_minutes, listOf(2L, 5L)), durationMessage(125.0))
        assertEquals(Message(R.string.duration_hours, listOf(1L, 1L)), durationMessage(3700.0))
    }

    @Test
    fun formatsTime() {
        val tokyo = ZoneId.of("Asia/Tokyo")
        // 時差付きは端末の時刻帯に直す
        assertEquals("11/30 21:05", formatTime("2026-11-30T12:05:00+00:00", tokyo))
        // 時差が無ければ書かれた時刻のまま
        assertEquals("11/30 21:05", formatTime("2026-11-30T21:05:00", tokyo))
        assertNull(formatTime(null, tokyo))
        assertNull(formatTime("", tokyo))
        assertNull(formatTime("きのう", tokyo))
    }

    @Test
    fun formatsAxisValues() {
        assertEquals("0", formatValue(0.0))
        assertEquals("120", formatValue(120.4))
        assertEquals("1.50", formatValue(1.5))
        assertEquals("0.312", formatValue(0.3123))
        assertEquals("1.50e-04", formatValue(0.00015))
        assertEquals("3", formatEpoch(3.0))
        assertEquals("2.5", formatEpoch(2.5))
    }

    @Test
    fun describesSeries() {
        val series = CurveSeries("train/loss", listOf(listOf(3.0, 0.31), listOf(1.0, 0.9)))

        assertEquals(
            Message(R.string.curve_series_description, listOf("train/loss", "1", "3", "0.900", "0.310")),
            curveSeriesMessage(series),
        )
        assertNull(curveSeriesMessage(CurveSeries("valid/loss")))
        // 点が 1 つなら値を 1 度だけ読む
        assertEquals(
            Message(R.string.curve_series_single, listOf("train/loss", "1", "0.900")),
            curveSeriesMessage(CurveSeries("train/loss", listOf(listOf(1.0, 0.9)))),
        )
    }

    @Test
    fun widensCollapsedRange() {
        assertEquals(1.0 to 3.0, widen(1.0, 3.0))
        assertEquals(-1.0 to 1.0, widen(0.0, 0.0))
        val (low, high) = widen(2.0, 2.0)
        assertEquals(1.8, low, 1e-9)
        assertEquals(2.2, high, 1e-9)
    }

    @Test
    fun sortsStopProblems() {
        assertEquals(Message(R.string.training_stop_conflict), stopProblemMessage(ApiProblem.UnexpectedStatus(409)))
        assertEquals(Message(R.string.training_stop_not_found), stopProblemMessage(ApiProblem.NotFound))
        // 他は読む操作と同じ文
        assertEquals(apiProblemMessage(ApiProblem.Unreachable), stopProblemMessage(ApiProblem.Unreachable))
        assertEquals(apiProblemMessage(ApiProblem.UnexpectedStatus(302)), stopProblemMessage(ApiProblem.UnexpectedStatus(302)))
    }
}
