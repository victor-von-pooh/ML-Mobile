package io.github.victor_von_pooh.mlmobile.ui.problems

import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.data.Problem
import io.github.victor_von_pooh.mlmobile.data.ProgressState
import io.github.victor_von_pooh.mlmobile.data.Stage
import io.github.victor_von_pooh.mlmobile.data.StageProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 段階と状態から画面の文への振り分けを確認する. */
class ProblemLabelsTest {
    @Test
    fun namesEveryStage() {
        assertEquals(
            listOf(R.string.stage_problem, R.string.stage_data, R.string.stage_model, R.string.stage_train, R.string.stage_infer),
            Stage.entries.map(::stageName),
        )
    }

    @Test
    fun namesEveryState() {
        assertEquals(R.string.state_skip, stateName(ProgressState.Skip))
        assertEquals(R.string.state_blocked, stateName(ProgressState.Blocked))
        assertEquals(R.string.state_running, stateName(ProgressState.Running))
        assertEquals(R.string.state_stale, stateName(ProgressState.Stale))
        assertEquals(R.string.state_partial, stateName(ProgressState.Partial))
        assertEquals(R.string.state_done, stateName(ProgressState.Done))
        assertEquals(R.string.state_none, stateName(ProgressState.None))
        assertEquals(R.string.state_unknown, stateName(ProgressState.Unknown))
    }

    @Test
    fun showsDashForUnreadableStage() {
        assertEquals(R.string.value_none, progressValue(null))
        assertEquals(R.string.state_done, progressValue(StageProgress("done")))
        assertEquals(R.string.state_unknown, progressValue(StageProgress("paused")))
    }

    @Test
    fun detailKeepsFullReasonAndState() {
        val detail = stageDetail(StageProgress("stale", "データセットを書き出した後に問題の答えが変わりました", "data"))

        assertEquals(R.string.state_stale, detail.state)
        assertEquals("データセットを書き出した後に問題の答えが変わりました", detail.reason)
        assertEquals(Stage.Data, detail.back)
    }

    @Test
    fun detailWithoutReasonUsesNoReasonText() {
        listOf(null, "", "  ").forEach { summary ->
            val detail = stageDetail(StageProgress("done", summary))
            assertNull(detail.reason)
            assertEquals(R.string.stage_detail_no_reason, detail.noReason)
            assertNull(detail.back)
        }
    }

    @Test
    fun detailOfUnreadableStageSaysSo() {
        val detail = stageDetail(null)

        assertEquals(R.string.value_none, detail.state)
        assertNull(detail.reason)
        assertEquals(R.string.stage_detail_unreadable, detail.noReason)
    }

    @Test
    fun detailIgnoresUnknownBackKey() {
        assertNull(stageDetail(StageProgress("blocked", "x", "unknown_stage")).back)
        assertEquals(R.string.state_unknown, stageDetail(StageProgress("paused", "x")).state)
    }

    @Test
    fun picksFirstStaleOrBlockedStage() {
        fun problem(vararg states: Pair<String, String?>) =
            Problem(id = "a", name = "a", progress = states.associate { (k, v) -> k to v?.let { StageProgress(it) } })

        // 古いと前提が不足のうち, 段階の順で先頭のもの
        assertEquals(Stage.Data, firstActionStage(problem("problem" to "done", "data" to "stale", "model" to "blocked")))
        assertEquals(Stage.Problem, firstActionStage(problem("problem" to "blocked", "data" to "stale")))
        // 未着手, 実行中, 読めない段階には付けない
        assertNull(firstActionStage(problem("problem" to "none", "data" to "running", "model" to null, "train" to "skip")))
    }
}
