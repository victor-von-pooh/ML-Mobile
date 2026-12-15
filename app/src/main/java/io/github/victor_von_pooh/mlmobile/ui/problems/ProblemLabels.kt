package io.github.victor_von_pooh.mlmobile.ui.problems

import androidx.annotation.StringRes
import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.data.ProgressState
import io.github.victor_von_pooh.mlmobile.data.Stage
import io.github.victor_von_pooh.mlmobile.data.StageProgress

// 段階と状態から画面の文への振り分け. 文でなく strings.xml の番号を返す
// (JVM の単体テストで振り分けを確認できるようにするため. ui/common/ApiMessages.kt と同じ考え).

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

/** 状態の名前. ML-Studio の段階の状態の名前と同じ語 (未知の値は「不明」). */
@StringRes
fun stateName(state: ProgressState): Int =
    when (state) {
        ProgressState.Skip -> R.string.state_skip
        ProgressState.Blocked -> R.string.state_blocked
        ProgressState.Running -> R.string.state_running
        ProgressState.Stale -> R.string.state_stale
        ProgressState.Partial -> R.string.state_partial
        ProgressState.Done -> R.string.state_done
        ProgressState.None -> R.string.state_none
        ProgressState.Unknown -> R.string.state_unknown
    }

/** 段階の進捗 [progress] の欄に表示する値. 読めない段階 (null) は「-」. */
@StringRes
fun progressValue(progress: StageProgress?): Int =
    if (progress == null) R.string.value_none else stateName(progress.progressState)

/**
 * 段階の行を開いたときに表示する詳細.
 *
 * @property state 状態の名前 (行の状態の欄と同じ. 読めない段階は「-」)
 * @property reason 状態の理由の全文. ML-Studio が返した `summary` をそのまま写す. 返っていなければ null
 * @property noReason [reason] が null のときに表示する文
 * @property back 戻る段階. 応答の `back` が段階を指しているときだけ入る (前提が不足か古いときに ML-Studio が返す)
 */
data class StageDetail(
    @StringRes val state: Int,
    val reason: String?,
    @StringRes val noReason: Int,
    val back: Stage?,
)

/**
 * 段階の進捗 [progress] から, 行を開いたときの詳細を作る.
 *
 * ML-Studio の画面での手順は, 応答の `summary` だけを表示し, アプリでは作らない
 * (ML-Studio の画面の作りが変わっても食い違わないため).
 */
fun stageDetail(progress: StageProgress?): StageDetail =
    StageDetail(
        state = progressValue(progress),
        reason = progress?.summary?.takeUnless { it.isBlank() },
        noReason = if (progress == null) R.string.stage_detail_unreadable else R.string.stage_detail_no_reason,
        back = progress?.back?.let { key -> Stage.entries.firstOrNull { it.key == key } },
    )
