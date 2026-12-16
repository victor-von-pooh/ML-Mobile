package io.github.victor_von_pooh.mlmobile.ui.problems

import androidx.annotation.StringRes
import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.data.ProgressState
import io.github.victor_von_pooh.mlmobile.data.ScreenNames
import io.github.victor_von_pooh.mlmobile.data.Stage
import io.github.victor_von_pooh.mlmobile.data.StageProgress
import io.github.victor_von_pooh.mlmobile.ui.common.Message
import io.github.victor_von_pooh.mlmobile.ui.common.nameMessage

// 段階と状態から画面の文への振り分け. 文でなく名前か strings.xml の番号 (Message) を返す
// (JVM の単体テストで振り分けを確認できるようにするため. ui/common/ApiMessages.kt と同じ考え).
// 段階と状態の名前は ML-Studio が返す名前の表 (ScreenNames) から出し, アプリには写しを持たない.

/** 段階の名前. ML-Studio が返す名前の表 ([ScreenNames.STAGES]) から出す. 表に無ければキーのまま. */
fun stageName(stage: Stage, names: ScreenNames): String = names.name(ScreenNames.STAGES, stage.key)

/**
 * 状態の名前. ML-Studio が返す名前の表 ([ScreenNames.STATES]) から出す. 表に無い状態はキーのまま.
 * アプリにとって未知の値 ([ProgressState.Unknown]) は表に無いので「不明」にする.
 */
fun stateName(state: ProgressState, names: ScreenNames): Message {
    val value = state.value ?: return Message(R.string.state_unknown)
    return nameMessage(names.name(ScreenNames.STATES, value))
}

/** 段階の進捗 [progress] の欄に表示する値. 読めない段階 (null) は「-」. */
fun progressValue(progress: StageProgress?, names: ScreenNames): Message =
    if (progress == null) Message(R.string.value_none) else stateName(progress.progressState, names)

/**
 * 段階の行を開いたときに表示する詳細.
 *
 * @property state 状態の名前 (行の状態の欄と同じ. 読めない段階は「-」)
 * @property reason 状態の理由の全文. ML-Studio が返した `summary` をそのまま写す. 返っていなければ null
 * @property noReason [reason] が null のときに表示する文
 * @property back 戻る段階. 応答の `back` が段階を指しているときだけ入る (前提が不足か古いときに ML-Studio が返す)
 */
data class StageDetail(
    val state: Message,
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
fun stageDetail(progress: StageProgress?, names: ScreenNames): StageDetail =
    StageDetail(
        state = progressValue(progress, names),
        reason = progress?.summary?.takeUnless { it.isBlank() },
        noReason = if (progress == null) R.string.stage_detail_unreadable else R.string.stage_detail_no_reason,
        back = progress?.back?.let { key -> Stage.entries.firstOrNull { it.key == key } },
    )
