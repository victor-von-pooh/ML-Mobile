package io.github.victor_von_pooh.mlmobile.ui.results

import android.content.Context
import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.data.InferenceResult
import io.github.victor_von_pooh.mlmobile.data.VerdictLevel
import io.github.victor_von_pooh.mlmobile.ui.common.Message
import io.github.victor_von_pooh.mlmobile.ui.share.resultShareText
import io.github.victor_von_pooh.mlmobile.ui.share.shareProblemName
import io.github.victor_von_pooh.mlmobile.ui.share.words

/**
 * 結果 [result] を他のアプリへ共有する文. 画面と同じ題 [title] (「12/10 22:53 の結果」), 問題, 種類, 推論した時刻の順に並べ,
 * その後に画面と同じ順で要約と学習の評価を並べる. 判定が赤で結論を隠している間 ([acknowledged] が偽) は要約を入れない ([resultShareText]).
 *
 * 画面と同じ振り分け ([bundleKindMessage], [fullTimeMessage], [verdictName]) で文にする.
 * 問題の名前は入れる (貼った先で何の問題の結果か分かるように. 名前が無く識別子で代えている問題は「-」). 結果の識別子は入れない (内部の識別子を共有の文に混ぜないため).
 */
fun resultShareTextOf(
    context: Context,
    result: InferenceResult,
    title: String,
    problemName: String?,
    problemId: String?,
    acknowledged: Boolean,
): String {
    fun Message.resolve(): String = context.getString(id, *args.toTypedArray())
    val brief = result.brief
    val verdict = result.experimentVerdict
    // 画面のバッジと同じ語 (「下回る」) の後に, 画面でバッジの次の行に出す理由の文を続ける
    val headline = verdict?.let {
        val word = context.getString(filterLevelLabel(it.levelType))
        val reason = when {
            usesReasonAsHeadline(it) -> it.reason
            it.levelType == VerdictLevel.None -> experimentGrayReason(it)
            else -> context.getString(experimentHeadlineId(it.levelType))
        }
        if (reason.isNullOrBlank()) word else context.getString(R.string.share_experiment_with_reason, word, reason)
    }
    val verdictText = brief?.takeIf { it.verdict != null || it.reason != null }?.let {
        val head = context.getString(verdictName(it.verdictType))
        head + reasonRest(head, it.reason)
    }
    return resultShareText(
        words = context.words(),
        title = title,
        problemName = shareProblemName(problemName, problemId),
        kind = bundleKindMessage(result.bundleKind).resolve(),
        time = formatFull(result.createdAt, context),
        experimentHeadline = headline,
        hasBrief = brief != null,
        decided = brief?.decided,
        verdictText = verdictText,
        next = brief?.next,
        holdBrief = holdsBrief(result) && !acknowledged,
    )
}

/** 時刻の文字を「2026/11/30 21:05」にする. 無いか読めなければ null. */
private fun formatFull(iso: String?, context: Context): String? {
    val message = fullTimeMessage(iso)
    return if (message.args.isEmpty()) null else context.getString(message.id, *message.args.toTypedArray())
}
