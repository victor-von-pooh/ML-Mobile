package io.github.victor_von_pooh.mlmobile.ui.common

import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.data.JobState
import io.github.victor_von_pooh.mlmobile.data.ProgressState
import io.github.victor_von_pooh.mlmobile.data.TrainingWarning
import io.github.victor_von_pooh.mlmobile.data.BriefLevel
import io.github.victor_von_pooh.mlmobile.data.VerdictLevel

/**
 * 画面の状態を 5 つの意味に分けたもの. 意味ごとに印の形と色が決まる.
 * 状態の語 (「済み」「失敗」など) は ML-Studio と同じままにし, この型は見た目だけを決める.
 */
enum class StatusMeaning {
    /** ✓ 緑. 済んだ, 良い (済み, 完了, 上回る, この結果: 良い). */
    Good,

    /** ● 主色. 動いている (実行中, 終了処理中). */
    Active,

    /** ▲ 黄. 手を入れる, 注意 (古い, 中断, 差がはっきりしない, この結果: 注意, 学習中の警告). */
    Caution,

    /** ✕ 赤. 失敗した, 悪い (失敗, 下回る, この結果: 失敗). 前提が不足は失敗ではないので含めない. */
    Alert,

    /** — 灰. 関係しない, まだ, 分からない (未着手, 前提が不足, 不要, 不明, 未完了, 判定できない, この結果: 判定できない). */
    Neutral,
}

/**
 * 段階の状態の意味. 未着手は灰にする (新しい問題で全ての段階が黄になると, 手を入れる所が分からなくなるため).
 * 前提が不足 ([ProgressState.Blocked]) も灰にする. 前の段階のものが無くてまだ始められない段階で, 失敗ではないため
 * (赤にすると, 問題の設定を書き出した直後のまだ触っていない段階が失敗したように見える. ML-Studio の段階の並びと同じ).
 * 途中 ([ProgressState.Partial]) も灰にし, 印の形だけを変える ([progressMarkIcon]). 未知の値 ([ProgressState.Unknown]) も灰.
 */
fun ProgressState.statusMeaning(): StatusMeaning =
    when (this) {
        ProgressState.Done -> StatusMeaning.Good
        ProgressState.Running -> StatusMeaning.Active
        ProgressState.Stale -> StatusMeaning.Caution
        ProgressState.Blocked, ProgressState.Partial, ProgressState.Skip, ProgressState.None, ProgressState.Unknown -> StatusMeaning.Neutral
    }

/**
 * 学習ジョブの状態の意味. 未完了 ([JobState.Unknown]) は, 動いているか分からないので灰にする.
 */
fun JobState.statusMeaning(): StatusMeaning =
    when (this) {
        JobState.Completed -> StatusMeaning.Good
        JobState.Running, JobState.Finishing -> StatusMeaning.Active
        JobState.Stopped -> StatusMeaning.Caution
        JobState.Failed -> StatusMeaning.Alert
        JobState.Unknown -> StatusMeaning.Neutral
    }

/** 「学習の評価」の判定 (比べる相手との差) の意味. 判定が無いときと判定できないときは灰. */
fun VerdictLevel.statusMeaning(): StatusMeaning =
    when (this) {
        VerdictLevel.Good -> StatusMeaning.Good
        VerdictLevel.Unclear -> StatusMeaning.Caution
        VerdictLevel.Bad -> StatusMeaning.Alert
        VerdictLevel.None -> StatusMeaning.Neutral
    }

/**
 * 「この結果」の判定の意味. 画面の語 (「この結果: 良い」「注意」「失敗」「判定できない」) と同じ分け方にする.
 * 色は判定の色 ([BriefLevel]) から決め, 判定のキーからは決めない. 黄 (差がはっきりしない) と灰 (判定できない) を
 * 混ぜないため (ML-Studio の docs/DESIGN.md の R33).
 */
fun BriefLevel.statusMeaning(): StatusMeaning =
    when (this) {
        BriefLevel.Good -> StatusMeaning.Good
        BriefLevel.Unclear -> StatusMeaning.Caution
        BriefLevel.Bad -> StatusMeaning.Alert
        BriefLevel.Unknown -> StatusMeaning.Neutral
    }

/** 学習中の警告の意味. 警告があれば黄. 警告が無ければ印を出さないので null. */
fun TrainingWarning.statusMeaning(): StatusMeaning? =
    when (this) {
        TrainingWarning.None -> null
        TrainingWarning.LossNotFinite, TrainingWarning.LossStalled -> StatusMeaning.Caution
    }

/** 印の画像. 色だけで伝えないよう, 意味ごとに形を変える (丸のチェック, 塗った丸, 三角, 丸の x, 丸の横線). */
@DrawableRes
internal fun statusMarkIcon(meaning: StatusMeaning): Int =
    when (meaning) {
        StatusMeaning.Good -> R.drawable.ic_verdict_good
        StatusMeaning.Active -> R.drawable.ic_status_active
        StatusMeaning.Caution -> R.drawable.ic_verdict_unclear
        StatusMeaning.Alert -> R.drawable.ic_verdict_bad
        StatusMeaning.Neutral -> R.drawable.ic_verdict_none
    }

/**
 * 緑, 黄, 赤の色のリソース. 主色と灰はテーマの色を使うので null.
 * リソースの値は, 明るい表示と暗い表示で別の値にする (`values-night/colors.xml`).
 */
@ColorRes
internal fun statusColorRes(meaning: StatusMeaning): Int? =
    when (meaning) {
        StatusMeaning.Good -> R.color.verdict_good
        StatusMeaning.Caution -> R.color.verdict_unclear
        StatusMeaning.Alert -> R.color.verdict_bad
        StatusMeaning.Active, StatusMeaning.Neutral -> null
    }

/** 印と文字の色. 主色は `primary`, 灰は `onSurfaceVariant` (テーマの色なので, 暗い表示に合わせて変わる). */
@Composable
fun statusColor(meaning: StatusMeaning): Color =
    statusColorRes(meaning)?.let { colorResource(it) }
        ?: when (meaning) {
            StatusMeaning.Active -> MaterialTheme.colorScheme.primary
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        }

/**
 * 手を入れる行の背景の色のリソース. 黄 (古い) は薄い黄, 灰 (前提が不足) は薄い灰.
 * それ以外の意味は手を入れる行にならないので null.
 * 灰の意味には全て背景を返すので, 手を入れる行 (highlighted) だけに使う.
 */
@ColorRes
internal fun statusRowBackgroundRes(meaning: StatusMeaning): Int? =
    when (meaning) {
        StatusMeaning.Caution -> R.color.status_row_caution
        StatusMeaning.Neutral -> R.color.status_row_neutral
        StatusMeaning.Good, StatusMeaning.Active, StatusMeaning.Alert -> null
    }

/**
 * 段階の状態の印の画像. 途中は左半分を塗った丸にし, 他は意味の印 ([statusMarkIcon]) にする.
 * 途中は, 段階のものはあるが答えることが残る状態で, 済みのチェックと未着手の横線の間の形にする (ML-Studio の段階の並びと同じ形).
 */
@DrawableRes
internal fun ProgressState.progressMarkIcon(): Int =
    if (this == ProgressState.Partial) R.drawable.ic_status_partial else statusMarkIcon(statusMeaning())

/** 画面のテストが途中の印を見つけるための目印. */
internal const val PARTIAL_MARK_TAG = "status_mark_Partial"

/** 手を入れる行の背景の色. 付けない意味では null. */
@Composable
fun statusRowBackground(meaning: StatusMeaning): Color? = statusRowBackgroundRes(meaning)?.let { colorResource(it) }

/** 画面のテストが印を見つけるための目印. 意味ごとに別の値にする. */
internal fun statusMarkTag(meaning: StatusMeaning): String = "status_mark_${meaning.name}"

/**
 * 色を付けた形だけの印. 読み上げない (隣に状態の語を必ず置き, 文字で伝えるため).
 * 段階の行のように印と文字を離して置く所で使う. 印と文字を並べるだけなら [StatusChip] を使う.
 */
@Composable
fun StatusMark(meaning: StatusMeaning, modifier: Modifier = Modifier) {
    StatusMark(meaning, statusMarkIcon(meaning), statusMarkTag(meaning), modifier)
}

/** 段階の状態 [state] の印. 色は意味の色で, 形は [progressMarkIcon] (途中だけ半分の丸) にする. */
@Composable
fun StatusMark(state: ProgressState, modifier: Modifier = Modifier) {
    val meaning = state.statusMeaning()
    val tag = if (state == ProgressState.Partial) PARTIAL_MARK_TAG else statusMarkTag(meaning)
    StatusMark(meaning, state.progressMarkIcon(), tag, modifier)
}

/** 印の本体. [icon] は印の画像, [tag] は画面のテストの目印. */
@Composable
private fun StatusMark(meaning: StatusMeaning, @DrawableRes icon: Int, tag: String, modifier: Modifier) {
    Icon(
        painter = painterResource(icon),
        // 印は読み上げない. contentDescription を null にすると, 読み上げで飛ばされる
        contentDescription = null,
        tint = statusColor(meaning),
        modifier = modifier.size(16.dp).testTag(tag),
    )
}

/**
 * 状態のチップ. 状態を印, 色, 文字の 3 つを組にして表す (色だけ, 印だけでは伝えないため).
 *
 * 枠と文字は状態の色にする. 読み上げは [text] だけを 1 つの単位で読む
 * (`mergeDescendants` で印と文字を 1 つにまとめ, 印は読ませない).
 *
 * @param text 状態の語 (「失敗」など). 判定のバッジでは「学習の評価: 下回る」の形
 * @param mergeSemantics 印と文字を 1 つの単位にまとめるか. タップできる欄 (学習のジョブのカード) の中に置くときは false にし,
 *   状態の語を欄の読み上げに含める (まとめると, 欄とは別の項目として読まれ, 欄の文から状態の語が抜けるため)
 */
@Composable
fun StatusChip(meaning: StatusMeaning, text: String, modifier: Modifier = Modifier, mergeSemantics: Boolean = true) {
    val color = statusColor(meaning)
    Row(
        modifier = modifier
            .then(if (mergeSemantics) Modifier.semantics(mergeDescendants = true) {} else Modifier)
            .border(width = 1.dp, color = color, shape = RoundedCornerShape(8.dp))
            // 文字を大きくしても切れないよう, 高さは固定せず最小だけ決める
            .heightIn(min = 28.dp)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        StatusMark(meaning)
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = color,
        )
    }
}
