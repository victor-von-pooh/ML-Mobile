package io.github.victor_von_pooh.mlmobile.ui.common

import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.data.JobState
import io.github.victor_von_pooh.mlmobile.data.ProgressState
import io.github.victor_von_pooh.mlmobile.data.TrainingWarning
import io.github.victor_von_pooh.mlmobile.data.BriefLevel
import io.github.victor_von_pooh.mlmobile.data.VerdictLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 状態の語から 5 つの意味への振り分けと, 意味ごとの印と色を確認する. */
class StatusMeaningTest {
    @Test
    fun stageStates() {
        assertEquals(StatusMeaning.Good, ProgressState.Done.statusMeaning())
        assertEquals(StatusMeaning.Active, ProgressState.Running.statusMeaning())
        assertEquals(StatusMeaning.Caution, ProgressState.Stale.statusMeaning())
        // 前提が不足は灰. まだ始めていない段階で, 失敗ではないため (ML-Studio の段階の並びと同じ)
        assertEquals(StatusMeaning.Neutral, ProgressState.Blocked.statusMeaning())
        // 未着手は灰. 新しい問題で全ての段階が黄にならないようにするため
        assertEquals(StatusMeaning.Neutral, ProgressState.None.statusMeaning())
        assertEquals(StatusMeaning.Neutral, ProgressState.Skip.statusMeaning())
        assertEquals(StatusMeaning.Neutral, ProgressState.Unknown.statusMeaning())
        // 途中は灰. 書き出した学習のプロジェクトで後ろの段階へ進めるので, 黄の古いほど急がない
        assertEquals(StatusMeaning.Neutral, ProgressState.Partial.statusMeaning())
    }

    @Test
    fun partialHasHalfFilledMark() {
        // 途中だけ半分の丸にし, 他の段階の状態は意味の印のまま
        assertEquals(R.drawable.ic_status_partial, ProgressState.Partial.progressMarkIcon())
        ProgressState.entries.filter { it != ProgressState.Partial }.forEach { state ->
            assertEquals(state.name, statusMarkIcon(state.statusMeaning()), state.progressMarkIcon())
        }
        assertEquals(false, StatusMeaning.entries.map(::statusMarkIcon).contains(R.drawable.ic_status_partial))
    }

    @Test
    fun jobStates() {
        assertEquals(StatusMeaning.Good, JobState.Completed.statusMeaning())
        assertEquals(StatusMeaning.Active, JobState.Running.statusMeaning())
        assertEquals(StatusMeaning.Active, JobState.Finishing.statusMeaning())
        assertEquals(StatusMeaning.Caution, JobState.Stopped.statusMeaning())
        assertEquals(StatusMeaning.Alert, JobState.Failed.statusMeaning())
        // 未完了は動いているか分からないので灰
        assertEquals(StatusMeaning.Neutral, JobState.Unknown.statusMeaning())
    }

    @Test
    fun verdictLevels() {
        assertEquals(StatusMeaning.Good, VerdictLevel.Good.statusMeaning())
        assertEquals(StatusMeaning.Caution, VerdictLevel.Unclear.statusMeaning())
        assertEquals(StatusMeaning.Alert, VerdictLevel.Bad.statusMeaning())
        assertEquals(StatusMeaning.Neutral, VerdictLevel.None.statusMeaning())
    }

    @Test
    fun resultVerdicts() {
        // 色は判定のキーでなく色 (level) から決める. 黄と灰を混ぜない
        assertEquals(StatusMeaning.Good, BriefLevel.Good.statusMeaning())
        assertEquals(StatusMeaning.Caution, BriefLevel.Unclear.statusMeaning())
        assertEquals(StatusMeaning.Alert, BriefLevel.Bad.statusMeaning())
        assertEquals(StatusMeaning.Neutral, BriefLevel.Unknown.statusMeaning())
    }

    @Test
    fun trainingWarnings() {
        assertNull(TrainingWarning.None.statusMeaning())
        assertEquals(StatusMeaning.Caution, TrainingWarning.LossNotFinite.statusMeaning())
        assertEquals(StatusMeaning.Caution, TrainingWarning.LossStalled.statusMeaning())
    }

    @Test
    fun everyMeaningHasItsOwnMark() {
        // 色だけで伝えないよう, 5 つの意味は全て別の形の印にする
        val marks = StatusMeaning.entries.map(::statusMarkIcon)
        assertEquals(StatusMeaning.entries.size, marks.toSet().size)
        assertEquals(R.drawable.ic_status_active, statusMarkIcon(StatusMeaning.Active))
    }

    @Test
    fun colorsComeFromResourcesOrTheme() {
        assertEquals(R.color.verdict_good, statusColorRes(StatusMeaning.Good))
        assertEquals(R.color.verdict_unclear, statusColorRes(StatusMeaning.Caution))
        assertEquals(R.color.verdict_bad, statusColorRes(StatusMeaning.Alert))
        assertNull(statusColorRes(StatusMeaning.Active))
        assertNull(statusColorRes(StatusMeaning.Neutral))
    }

    @Test
    fun onlyCautionAndNeutralHaveRowBackground() {
        // 手を入れる行は古い (黄) か前提が不足 (灰) だけ
        assertEquals(R.color.status_row_caution, statusRowBackgroundRes(StatusMeaning.Caution))
        assertEquals(R.color.status_row_neutral, statusRowBackgroundRes(StatusMeaning.Neutral))
        assertNull(statusRowBackgroundRes(StatusMeaning.Good))
        assertNull(statusRowBackgroundRes(StatusMeaning.Active))
        assertNull(statusRowBackgroundRes(StatusMeaning.Alert))
    }
}
