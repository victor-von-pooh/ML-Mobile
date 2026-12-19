package io.github.victor_von_pooh.mlmobile.ui.results

import io.github.victor_von_pooh.mlmobile.data.ScreenNames
import io.github.victor_von_pooh.mlmobile.ui.common.nameMessage
import androidx.annotation.StringRes
import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.data.ExperimentVerdict
import io.github.victor_von_pooh.mlmobile.data.InferenceResult
import io.github.victor_von_pooh.mlmobile.data.PhotoBundle
import io.github.victor_von_pooh.mlmobile.data.VerdictLevel
import io.github.victor_von_pooh.mlmobile.data.BriefLevel
import io.github.victor_von_pooh.mlmobile.ui.common.Message
import io.github.victor_von_pooh.mlmobile.ui.common.formatFullTime
import io.github.victor_von_pooh.mlmobile.ui.common.formatTime
import io.github.victor_von_pooh.mlmobile.ui.common.partTitleMessage
import io.github.victor_von_pooh.mlmobile.ui.common.studioName
import io.github.victor_von_pooh.mlmobile.ui.common.parseInstant

// 結果の値から画面の文への振り分け. 文でなく strings.xml の番号 (Message) を返す
// (JVM の単体テストで振り分けを確認できるようにするため. ui/training/TrainingLabels.kt と同じ考え).

/**
 * パッケージの種類の名前. 名前 [kindName] は ML-Studio が返すものを出し, アプリには写しを持たない
 * (ML-Studio と推論の段階の画面と同じ語にするため). 名前を返さない古い ML-Studio には種類の符号 [kind] をそのまま,
 * 種類も無ければ「不明」を出す.
 */
fun bundleKindMessage(kindName: String?, kind: String?): Message = studioName(kindName, kind, R.string.kind_unknown)

/** 結果 [result] のパッケージの種類の名前 ([bundleKindMessage]). */
fun bundleKindMessage(result: InferenceResult): Message = bundleKindMessage(result.kindName, result.kind)

/** 写真で推論するパッケージ [bundle] の種類の名前 ([bundleKindMessage]). */
fun bundleKindMessage(bundle: PhotoBundle): Message = bundleKindMessage(bundle.kindName, bundle.kind)

/**
 * ML-Studio が判定の色で引く名前の表 ([ScreenNames.LEVEL_VERDICTS] など) を返すか.
 * 返さない古い ML-Studio では, 判定のキーで引く前の表 ([ScreenNames.VERDICTS] など) を使う
 * (v1 の中で表のキーの意味を変えないため. ML-Studio の docs/DESIGN.md の 11 の節).
 */
private fun ScreenNames.hasLevelTables(): Boolean = tables.containsKey(ScreenNames.LEVEL_VERDICTS)

/**
 * 判定の色 [level] に当たる, 前の表の判定のキー. 灰は前の表に無いので null.
 * 古い ML-Studio では色を判定のキーから決めるので ([BriefLevel.of]), 黄は unknown に戻る.
 */
private fun verdictKey(level: BriefLevel): String? = when (level) {
    BriefLevel.Good -> "reliable"
    BriefLevel.Bad -> "unreliable"
    BriefLevel.Unclear -> "unknown"
    BriefLevel.Unknown -> null
}

/** 名前の表 [table] のキー [key] の名前. 無いか空なら null. */
private fun ScreenNames.nameOrNull(table: String, key: String?): String? =
    key?.let { tables[table]?.get(it) }?.takeUnless { it.isBlank() }

/**
 * 判定の言葉 (当てになる など). 判定の色 [level] から, ML-Studio が返す名前の表 ([ScreenNames.LEVEL_VERDICT_HEADS]) で引く.
 * 表に無ければ色の値のまま. 灰の理由の文は頭の言葉を持たないので, 灰はバッジの語 (「判定できない」.
 * [ScreenNames.LEVEL_BADGES]) を言葉にする. 結果のカードの「この結果」の行にはバッジが無く,
 * この言葉がその行で判定を伝える唯一の語になるため.
 * 色で引く表を返さない古い ML-Studio では, 前の表 ([ScreenNames.VERDICT_HEADS]) を判定のキーで引く.
 */
fun verdictHead(level: BriefLevel, names: ScreenNames): Message {
    val levelTables = names.hasLevelTables()
    if (level == BriefLevel.Unknown) {
        val badge = if (levelTables) names.nameOrNull(ScreenNames.LEVEL_BADGES, level.value) else null
        return badge?.let(::nameMessage) ?: Message(R.string.verdict_unrecognized)
    }
    return if (levelTables) {
        nameMessage(names.name(ScreenNames.LEVEL_VERDICT_HEADS, level.value))
    } else {
        val key = verdictKey(level) ?: level.value
        nameMessage(names.name(ScreenNames.VERDICT_HEADS, key))
    }
}

/**
 * 黄のときに, 判定のバッジのすぐ後に出す理由の文の頭 (「差がはっきりしない」). バッジの「注意」だけでは
 * 何に注意するかが分からないため (ML-Studio の docs/DESIGN.md の R33). 黄でなければ null.
 * 色で引く表を返さない古い ML-Studio でも null (前の表の言葉は黄と灰を分けないため).
 */
fun cautionHead(level: BriefLevel, names: ScreenNames): String? =
    if (level == BriefLevel.Unclear && names.hasLevelTables()) {
        names.nameOrNull(ScreenNames.LEVEL_VERDICT_HEADS, level.value)
    } else {
        null
    }

/**
 * 判定のバッジの文 (「この結果: 良い」). ML-Provide の結論のカードと同じく, この結果の判定の色 [level] から決める.
 * 名前は ML-Studio が返す名前の表 ([ScreenNames.LEVEL_VERDICTS]) から出す. その表を返さない古い ML-Studio では,
 * 前の表 ([ScreenNames.VERDICTS]) を判定のキーで引く. どちらにも無ければ, 学習の評価と同じバッジの語
 * ([ScreenNames.LEVEL_BADGES]) で「この結果: <語>」にする. それも無ければ, 灰は「この結果: 判定できない」, 他は値のまま.
 */
fun verdictLabel(level: BriefLevel, names: ScreenNames): Message {
    val named = if (names.hasLevelTables()) {
        names.nameOrNull(ScreenNames.LEVEL_VERDICTS, level.value)
    } else {
        names.nameOrNull(ScreenNames.VERDICTS, verdictKey(level))
    }
    named?.let { return nameMessage(it) }
    val badge = names.nameOrNull(ScreenNames.LEVEL_BADGES, level.value)
    return when {
        badge != null -> Message(R.string.results_label, listOf(badge))
        level == BriefLevel.Unknown -> Message(R.string.results_label_unrecognized)
        else -> nameMessage(level.value)
    }
}

/**
 * 理由の見出し. 判定の色 [level] から, ML-Studio が返す名前の表 ([ScreenNames.LEVEL_REASON_HEADINGS]) で引く.
 * その表を返さない古い ML-Studio では, 前の表 ([ScreenNames.REASON_HEADINGS]) を判定のキーで引く
 * (灰は前の表に無いので, 前のアプリと同じく当てにならないときの見出し). 表に無ければ値のまま.
 */
fun reasonsHeading(level: BriefLevel, names: ScreenNames): String =
    if (names.hasLevelTables()) {
        names.name(ScreenNames.LEVEL_REASON_HEADINGS, level.value)
    } else {
        names.name(ScreenNames.REASON_HEADINGS, verdictKey(level) ?: "unreliable")
    }

/**
 * 学習の評価の段階の短い名前 (上回る など). バッジと絞り込みのチップが使う.
 * ML-Studio が返す名前の表 ([ScreenNames.LEVELS]) から出す. 表に無ければ値のまま. 判定が無い灰は `unknown` の名前にする.
 */
fun levelName(level: VerdictLevel, names: ScreenNames): String =
    names.name(ScreenNames.LEVELS, level.value ?: LEVEL_UNKNOWN)

/** 判定が無い灰の, 名前の表のキー. */
private const val LEVEL_UNKNOWN = "unknown"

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
            time == null || part != null -> part ?: bundleKindMessage(result)
            (perMinute[time] ?: 0) > 1 -> bundleKindMessage(result)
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
 * 緑, 黄, 赤の理由の文は判定の言葉から始まる (「当てになる。…」). 画面は言葉だけを太字にして続きを並べるので, 頭の言葉を除く.
 * 灰 ([level] が [BriefLevel.Unknown]) の理由の文は頭の言葉を持たないので, 言葉 (「判定できない」) の後ろに「。」を付けて続ける.
 * 頭が言葉と違えば, 言葉の後ろに理由をそのまま続けるため先頭に空白を追加する.
 * 理由が無いか空なら空の文字 (言葉だけを表示する).
 */
fun reasonRest(head: String, reason: String?, level: BriefLevel? = null): String {
    if (reason.isNullOrBlank()) return ""
    // removePrefix は, その文字で始まっていればその部分を取り除く
    return when {
        reason.startsWith(head) -> reason.removePrefix(head)
        level == BriefLevel.Unknown -> "。$reason"
        else -> " $reason"
    }
}

/**
 * 学習の評価のバッジの次の行に出す文. ML-Studio が判定ごとに返す見出し ([ExperimentVerdict.reason]. 灰では判定できない理由) を出す.
 * 見出しが無ければ null (行を出さない). そのときは, バッジの段階の名前 ([levelName]) だけで判定を伝える.
 */
fun experimentReason(verdict: ExperimentVerdict): String? = verdict.reason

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
