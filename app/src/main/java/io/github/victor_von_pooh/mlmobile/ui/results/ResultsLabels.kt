package io.github.victor_von_pooh.mlmobile.ui.results

import androidx.annotation.StringRes
import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.data.BundleKind
import io.github.victor_von_pooh.mlmobile.data.ExperimentVerdict
import io.github.victor_von_pooh.mlmobile.data.InferenceResult
import io.github.victor_von_pooh.mlmobile.data.VerdictLevel
import io.github.victor_von_pooh.mlmobile.data.Verdict
import io.github.victor_von_pooh.mlmobile.ui.common.Message
import io.github.victor_von_pooh.mlmobile.ui.common.formatFullTime
import io.github.victor_von_pooh.mlmobile.ui.common.formatTime
import io.github.victor_von_pooh.mlmobile.ui.common.partTitleMessage
import io.github.victor_von_pooh.mlmobile.ui.common.parseInstant

// 結果の値から画面の文への振り分け. 文でなく strings.xml の番号 (Message) を返す
// (JVM の単体テストで振り分けを確認できるようにするため. ui/training/TrainingLabels.kt と同じ考え).

/** パッケージの種類の名前. ML-Provide の画面と同じ語. 種類が無いか未知の値なら「不明」. */
fun bundleKindMessage(kind: BundleKind): Message =
    when (kind) {
        BundleKind.Table -> Message(R.string.kind_table)
        BundleKind.Timeseries -> Message(R.string.kind_timeseries)
        BundleKind.Image -> Message(R.string.kind_image)
        BundleKind.Text -> Message(R.string.kind_text)
        BundleKind.PointCloud -> Message(R.string.kind_point_cloud)
        BundleKind.Audio -> Message(R.string.kind_audio)
        BundleKind.Items -> Message(R.string.kind_items)
        BundleKind.Noise -> Message(R.string.kind_noise)
        BundleKind.Ready -> Message(R.string.kind_ready)
        BundleKind.Rank -> Message(R.string.kind_rank)
        BundleKind.Group -> Message(R.string.kind_group)
        BundleKind.Anomaly -> Message(R.string.kind_anomaly)
        BundleKind.Uplift -> Message(R.string.kind_uplift)
        BundleKind.Price -> Message(R.string.kind_price)
        BundleKind.Demand -> Message(R.string.kind_demand)
        BundleKind.Unrecognized -> Message(R.string.kind_unknown)
    }

/**
 * 判定の言葉. ML-Provide の結果の画面と同じ語. 判定の値が無いときと未知の値は「判定できません」にする
 * (判定のバッジの「この結果: 判定できない」と同じ意味にするため).
 */
@StringRes
fun verdictName(verdict: Verdict): Int =
    when (verdict) {
        Verdict.Reliable -> R.string.verdict_reliable
        Verdict.Unreliable -> R.string.verdict_unreliable
        Verdict.Unknown -> R.string.verdict_unknown
        Verdict.Unrecognized -> R.string.verdict_unrecognized
    }

/**
 * 結果 [result] の題. 作成日時から「12/10 22:53 の結果」にする.
 * ユーザーが結果を見分けたいのは「いつの結果か」なので, パッケージの名前 (内部の実験の場所を含む) は題に使わない.
 * 手がかりの添え方は [resultTitles] と同じ. [others] に [result] が無くても (通知から一覧に無い結果を開いたときなど),
 * [result] を一覧の先頭 (新しい側) に足してから決めるので, 一覧と同じ数え方になる.
 *
 * 引数に [Message] を入れ子で持つので, 文にするときは [resolve] を使う.
 */
fun resultTitleMessage(result: InferenceResult, others: List<InferenceResult>, parts: List<String> = emptyList()): Message {
    val list = if (others.any { it.id == result.id }) others else listOf(result) + others
    return resultTitles(list, parts).getValue(result.id)
}

/**
 * 一覧 [results] の全ての結果の題を, 結果の識別子ごとに返す. 一覧の全体を 1 回だけ見る (画面は一覧が変わったときだけ作り直す).
 *
 * 同じ分に作られた結果は時刻だけでは見分けられないので, 括弧で手がかりを添える (「12/10 22:53 の結果 (1 段目「天気」)」).
 * 段に分けた問題の結果は, 段の呼び名 ([partTitleMessage]. つないだ最終の答えなら「全てをつないだ最終の答え」) を常に添える.
 * 段の呼び名の順は, 問題の段の並び [parts] から決める.
 * 段の無い結果は, 同じ一覧に同じ時刻の結果が他にあるときだけ, 種類 (「画像」など) を添える.
 * 時刻が無いか読めない結果は「作成日時の分からない結果 (画像)」のように, 段か種類を題にする.
 * それでも同じ題が残る結果 (同じ分の同じ種類など) は, 手がかりに作成の順の通し番号を添える (「(画像 1)」「(画像 2)」).
 * 作成日時 (秒まで) の古い方から 1, 2, … と数える. 日時は時差を直した実際の時刻で比べる (時差の無い時刻は端末の時差で読む).
 * 作成日時が同じ, または読めないときは, 一覧 (新しい順) の後ろを古い方とする.
 * 読めない日時と null は, 読めた日時より新しい側 (最後の番号) に置く.
 * 作成日時が読める結果は, 新しい結果が増えても番号が変わらない. 古い結果が一覧から消えると, 番号は詰まる.
 */
fun resultTitles(results: List<InferenceResult>, parts: List<String> = emptyList()): Map<String, Message> {
    val perMinute = results.groupingBy { formatTime(it.createdAt) }.eachCount()
    val titleParts = results.associate { result ->
        val time = formatTime(result.createdAt)
        val part = resultPartClue(result, parts)
        val clue = when {
            time == null || part != null -> part ?: bundleKindMessage(result.bundleKind)
            (perMinute[time] ?: 0) > 1 -> bundleKindMessage(result.bundleKind)
            else -> null
        }
        result.id to TitleParts(time, clue)
    }
    // 同じ題が残る組に, 古い方から番号を振る.
    // 一覧を逆にして (古い側が先) から, 日時が読める結果 -> 読めない結果の順に, 時刻で安定に並べ替える.
    // 安定なので, 時刻が同じか読めない結果は一覧の後ろが先になる
    val numbers = mutableMapOf<String, Int>()
    results.asReversed().groupBy { titleParts.getValue(it.id) }.values
        .filter { it.size > 1 }
        .forEach { same ->
            same.sortedWith(compareBy<InferenceResult> { parseInstant(it.createdAt) == null }.thenBy { parseInstant(it.createdAt) })
                .forEachIndexed { index, result -> numbers[result.id] = index + 1 }
        }
    return titleParts.mapValues { (id, title) ->
        val clue = title.clue?.let { clue -> numbers[id]?.let { Message(R.string.results_title_clue_number, listOf(clue, it)) } ?: clue }
        when {
            // 時刻の無い結果は, 必ず段か種類の手がかりを持つ
            title.time == null -> Message(R.string.results_title_no_time, listOfNotNull(clue))
            clue != null -> Message(R.string.results_title_with_clue, listOf(title.time, clue))
            else -> Message(R.string.results_card_title, listOf(title.time))
        }
    }
}

/** 題の材料. 時刻 ([formatTime] の文字. 無ければ null) と, 括弧に添える手がかり (無ければ null). */
private data class TitleParts(val time: String?, val clue: Message?)

/** 題に添える段の手がかり (段の呼び名「1 段目「天気」」か「全てをつないだ最終の答え」). 段の無い結果は null. */
private fun resultPartClue(result: InferenceResult, parts: List<String>): Message? {
    val part = result.part
    return when {
        result.chain != null -> Message(R.string.results_chain_value)
        part != null -> partTitleMessage(parts, part)
        else -> null
    }
}

/** 時刻の文字 [iso] を, 年を含む「2026/11/30 21:05」の文にする (詳細の画面用). 無いか読めなければ「-」. */
fun fullTimeMessage(iso: String?): Message {
    val time = formatFullTime(iso) ?: return Message(R.string.value_none)
    return Message(R.string.training_time, listOf(time))
}

/** 結果の一覧 [results] から識別子 [id] の結果を探す. 一覧が読めていないか, 再読み込みで消えていれば null. */
fun findResult(results: List<InferenceResult>?, id: String): InferenceResult? =
    results?.firstOrNull { it.id == id }

/**
 * [reason] から, 判定の言葉 [head] より後ろの文字列を返す.
 *
 * 理由の文は判定の言葉から始まる (「当てになります. …」). 画面は言葉だけを太字にして続きを並べるので,
 * 頭の言葉を除く. ML-Provide は判定の言葉を常体 (「当てになる。…」) で返すので, 常体の形 ([PLAIN_HEADS]) でも除く.
 * 頭が言葉と違えば, 言葉の後ろに理由をそのまま続けるため先頭に空白を追加する.
 * 理由が無いか空なら空の文字 (言葉だけを表示する).
 */
fun reasonRest(head: String, reason: String?): String {
    if (reason.isNullOrBlank()) return ""
    // startsWith は「その文字で始まるか」, removePrefix は始まっていればその部分を取り除く
    val prefix = listOfNotNull(head, PLAIN_HEADS[head]).firstOrNull { reason.startsWith(it) }
    return if (prefix != null) reason.removePrefix(prefix) else " $reason"
}

/** 判定の言葉 (この画面の「です・ます」) と, ML-Provide が理由の頭に付ける常体の言葉の対応 */
private val PLAIN_HEADS =
    mapOf(
        "当てになります" to "当てになる",
        "当てになりません" to "当てにならない",
        "確認できません" to "確認できない",
    )

/**
 * 判定のバッジの次の行に出す, 既定の理由の文の番号. ML-Provide の画面と同じ文.
 * 緑, 黄, 赤は判定の理由 ([ExperimentVerdict.reason]) があればそれを使い, 無いときだけこの文を使う ([usesReasonAsHeadline]).
 * 灰 (判定が無いか判定できない) では使わない. 判定できないことはバッジで伝え, 理由があれば [experimentGrayReason] で次の行に出す.
 */
@StringRes
fun experimentHeadlineId(level: VerdictLevel): Int =
    when (level) {
        VerdictLevel.Good -> R.string.experiment_headline_good
        VerdictLevel.Unclear -> R.string.experiment_headline_unclear
        VerdictLevel.Bad -> R.string.experiment_headline_bad
        VerdictLevel.None -> R.string.experiment_headline_none
    }

/** 理由の文に判定の理由 ([ExperimentVerdict.reason]) を使うか. 緑, 黄, 赤で理由があれば使う. 灰は使わない. */
fun usesReasonAsHeadline(verdict: ExperimentVerdict): Boolean =
    verdict.levelType != VerdictLevel.None && verdict.reason != null

/** 灰のとき, バッジの次の行に表示する理由. 灰以外と, 理由が無い灰は null. */
fun experimentGrayReason(verdict: ExperimentVerdict): String? =
    if (verdict.levelType == VerdictLevel.None) verdict.reason else null

/**
 * 要約の全体 (決めたこと, この結果, 次にすること) を既定で隠すか. 判定が赤で, 隠す要約があるときだけ true.
 * 要約が無い結果は隠すものが無いので偽 (見るための操作も表示しない). 緑, 黄, 灰も隠さない.
 */
fun holdsBrief(result: InferenceResult): Boolean =
    result.experimentVerdict?.levelType == VerdictLevel.Bad && result.brief != null

/**
 * 段に分けた問題の結果が, どの段の結果かの文. 段をつないだ結果は「段をつないだ最終の答え」,
 * 段の推論パッケージを単独で使った結果は段の呼び名 (「1 段目「天気」」. 題の手がかりと同じ [partTitleMessage]. 順は問題の段の並び [parts] から決める).
 * 段の分からない結果 (段が 1 つの問題, 古い ML-Studio) は null (行を出さない).
 */
fun resultPartMessage(result: InferenceResult, parts: List<String> = emptyList()): Message? {
    val part = result.part
    return when {
        result.chain != null -> Message(R.string.results_chain_value)
        part != null -> partTitleMessage(parts, part)
        else -> null
    }
}
