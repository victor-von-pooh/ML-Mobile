package io.github.victor_von_pooh.mlmobile.ui.problems

import androidx.annotation.StringRes
import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.data.ProgressState
import io.github.victor_von_pooh.mlmobile.data.Stage
import io.github.victor_von_pooh.mlmobile.data.StageProgress

// 段階と状態から画面の文への振り分け. 文でなく strings.xml の番号を返す
// (JVM の単体テストで振り分けを確かめられるようにするため. ui/common/ApiMessages.kt と同じ考え).

/** 段階の名前. ML-Studio の段階の名前と同じ語. */
@StringRes
fun stageName(stage: Stage): Int =
    when (stage) {
        Stage.Problem -> R.string.stage_problem
        Stage.Data -> R.string.stage_data
        Stage.Model -> R.string.stage_model
        Stage.Train -> R.string.stage_train
        Stage.Infer -> R.string.stage_infer
    }

/** 状態の名前. ML-Studio の段階の状態の名前と同じ語 (知らない値は「分からない」). */
@StringRes
fun stateName(state: ProgressState): Int =
    when (state) {
        ProgressState.Skip -> R.string.state_skip
        ProgressState.Blocked -> R.string.state_blocked
        ProgressState.Running -> R.string.state_running
        ProgressState.Stale -> R.string.state_stale
        ProgressState.Done -> R.string.state_done
        ProgressState.None -> R.string.state_none
        ProgressState.Unknown -> R.string.state_unknown
    }

/** 段階の進み [progress] の欄に出す値. 読めない段階 (null) は「-」. */
@StringRes
fun progressValue(progress: StageProgress?): Int =
    if (progress == null) R.string.value_none else stateName(progress.progressState)
