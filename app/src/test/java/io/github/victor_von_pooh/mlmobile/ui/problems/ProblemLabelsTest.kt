package io.github.victor_von_pooh.mlmobile.ui.problems

import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.data.Problem
import io.github.victor_von_pooh.mlmobile.data.ScreenNames
import io.github.victor_von_pooh.mlmobile.testing.SAMPLE_SCREEN_NAMES
import io.github.victor_von_pooh.mlmobile.ui.common.Message
import io.github.victor_von_pooh.mlmobile.ui.common.nameMessage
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
            listOf("問題の設定", "データの分析", "モデルの作成・選定", "学習・評価", "推論"),
            Stage.entries.map { stageName(it, SAMPLE_SCREEN_NAMES) },
        )
    }

    @Test
    fun showsKeyWhenStudioHasNoNames() {
        // 名前の表を返さない古い ML-Studio では, キーのまま出す
        assertEquals("problem", stageName(Stage.Problem, ScreenNames.EMPTY))
        assertEquals(nameMessage("done"), stateName(ProgressState.Done, ScreenNames.EMPTY))
    }

    @Test
    fun namesEveryState() {
        fun name(state: ProgressState) = stateName(state, SAMPLE_SCREEN_NAMES)
        assertEquals(nameMessage("不要"), name(ProgressState.Skip))
        assertEquals(nameMessage("前提が不足"), name(ProgressState.Blocked))
        assertEquals(nameMessage("実行中"), name(ProgressState.Running))
        assertEquals(nameMessage("古い"), name(ProgressState.Stale))
        assertEquals(nameMessage("途中"), name(ProgressState.Partial))
        assertEquals(nameMessage("済み"), name(ProgressState.Done))
        assertEquals(nameMessage("未着手"), name(ProgressState.None))
        assertEquals(Message(R.string.state_unknown), name(ProgressState.Unknown))
    }

    @Test
    fun showsDashForUnreadableStage() {
        assertEquals(Message(R.string.value_none), progressValue(null, SAMPLE_SCREEN_NAMES))
        assertEquals(nameMessage("済み"), progressValue(StageProgress("done"), SAMPLE_SCREEN_NAMES))
        assertEquals(Message(R.string.state_unknown), progressValue(StageProgress("paused"), SAMPLE_SCREEN_NAMES))
    }

    @Test
    fun detailKeepsFullReasonAndState() {
        val detail = stageDetail(StageProgress("stale", "データセットを書き出した後に問題の答えが変わりました", "data"), SAMPLE_SCREEN_NAMES)

        assertEquals(nameMessage("古い"), detail.state)
        assertEquals("データセットを書き出した後に問題の答えが変わりました", detail.reason)
        assertEquals(Stage.Data, detail.back)
    }

    @Test
    fun detailWithoutReasonUsesNoReasonText() {
        listOf(null, "", "  ").forEach { summary ->
            val detail = stageDetail(StageProgress("done", summary), SAMPLE_SCREEN_NAMES)
            assertNull(detail.reason)
            assertEquals(R.string.stage_detail_no_reason, detail.noReason)
            assertNull(detail.back)
        }
    }

    @Test
    fun detailOfUnreadableStageSaysSo() {
        val detail = stageDetail(null, SAMPLE_SCREEN_NAMES)

        assertEquals(Message(R.string.value_none), detail.state)
        assertNull(detail.reason)
        assertEquals(R.string.stage_detail_unreadable, detail.noReason)
    }

    @Test
    fun detailIgnoresUnknownBackKey() {
        assertNull(stageDetail(StageProgress("blocked", "x", "unknown_stage"), SAMPLE_SCREEN_NAMES).back)
        assertEquals(Message(R.string.state_unknown), stageDetail(StageProgress("paused", "x"), SAMPLE_SCREEN_NAMES).state)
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
