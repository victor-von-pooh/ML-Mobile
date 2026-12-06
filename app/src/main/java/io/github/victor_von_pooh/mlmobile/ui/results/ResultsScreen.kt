package io.github.victor_von_pooh.mlmobile.ui.results

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.data.Brief
import io.github.victor_von_pooh.mlmobile.data.ExperimentVerdict
import io.github.victor_von_pooh.mlmobile.data.InferenceResult
import io.github.victor_von_pooh.mlmobile.data.VerdictLevel
import io.github.victor_von_pooh.mlmobile.ui.common.InfoRow
import io.github.victor_von_pooh.mlmobile.ui.common.Loadable
import io.github.victor_von_pooh.mlmobile.ui.common.LocalShowingSnapshot
import io.github.victor_von_pooh.mlmobile.ui.common.LoadableColumn
import io.github.victor_von_pooh.mlmobile.ui.common.Message
import io.github.victor_von_pooh.mlmobile.ui.common.formatTime
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * 結果の要約の画面 (下のタブ「結果」). ViewModel から状態を読み, 描くのは [ResultsContent] に任せる.
 *
 * 画面が見えるたび (初めて開いたとき, 他のタブから戻ったとき, アプリが前に戻ったとき) に再読み込みする
 * (Mac で推論した結果を, スワイプしなくても見られるようにするため).
 *
 * @param viewModel 結果の一覧を読む ViewModel
 * @param problemName 選んだ問題の名前
 * @param onOpenConnect ML-Studio との接続の画面を開くとき
 * @param acknowledged 「承知の上で結論を見る」をタップした結果の識別子の集まり (問題をまたぐ記憶は `MainViewModel` が持つ)
 * @param onAcknowledge 結果 (識別子) の「承知の上で結論を見る」をタップしたとき
 * @param onOpenDetail 結果 (識別子) の詳細の画面を開くとき
 * @param filter 一覧の絞り込み (持ち主は `MainViewModel`. タブを離れても回転しても保つため)
 * @param onFilterChange 絞り込みを替えるとき
 * @param scrollState 一覧のスクロール位置. 一覧と詳細が別の行き先でも, 幅が変わっても位置を保つため, 外から渡せる
 * @param selectedId 詳細を並べて表示しているときの, 右に表示している結果の識別子 (一覧で強調する). 並べないときは null
 * @param skipInitialRefresh この画面を作った直後の 1 回目の再読み込みを省くか. 広い幅で結果を選ぶと一覧の画面が作り直されるが,
 *   結果のタブの中の移り変わりなので再読み込みしたくない. その 1 回だけ省き, アプリが前に戻ったときなど後の再読み込みは行う
 */
@Composable
fun ResultsScreen(
    viewModel: ResultsViewModel,
    problemName: String,
    onOpenConnect: () -> Unit,
    acknowledged: Set<String>,
    onAcknowledge: (String) -> Unit,
    onOpenDetail: (String) -> Unit,
    modifier: Modifier = Modifier,
    filter: ResultsFilter = ResultsFilter(),
    onFilterChange: (ResultsFilter) -> Unit = {},
    scrollState: ScrollState = rememberScrollState(),
    selectedId: String? = null,
    skipInitialRefresh: Boolean = false,
) {
    // collectAsStateWithLifecycle は, 画面が見えている間だけ Flow の最新の値を Compose の状態として受け取る
    val state by viewModel.state.collectAsStateWithLifecycle()

    // ON_RESUME は画面が前に出て操作できるようになったとき. 他のタブから戻ったときにも起きる
    var skipNext by remember { mutableStateOf(skipInitialRefresh) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (skipNext) skipNext = false else viewModel.refresh()
    }

    ResultsContent(
        state = state,
        problemName = problemName,
        onRefresh = viewModel::refresh,
        onOpenConnect = onOpenConnect,
        modifier = modifier,
        acknowledged = acknowledged,
        onAcknowledge = onAcknowledge,
        onOpenDetail = onOpenDetail,
        filter = filter,
        onFilterChange = onFilterChange,
        scrollState = scrollState,
        selectedId = selectedId,
    )
}

/**
 * 結果の要約の画面の中身. 見出し, 問題の名前, 読めなかったときのカード, 結果のカードの順に並べる.
 * 結果が 1 つも無ければ, 推論の段階で推論するように案内する.
 *
 * @param state 結果の一覧を読む状態
 * @param problemName 選んだ問題の名前
 * @param onRefresh 再読み込みするとき (スワイプしたときと「再読み込み」)
 * @param onOpenConnect ML-Studio との接続の画面を開くとき
 * @param acknowledged 「承知の上で結論を見る」をタップした結果の識別子の集まり
 * @param onAcknowledge 結果 (識別子) の「承知の上で結論を見る」をタップしたとき
 * @param onOpenDetail 結果 (識別子) の「詳細を見る」をタップしたとき
 * @param filter 一覧の絞り込み. 最後に読めた一覧を表示している間も使える
 * @param onFilterChange 絞り込みを替えるとき
 * @param scrollState 一覧のスクロール位置
 * @param selectedId 右に詳細を表示している結果の識別子. そのカードに枠と「選択中」を付ける. 無ければ null
 */
@Composable
fun ResultsContent(
    state: Loadable<List<InferenceResult>>,
    problemName: String,
    onRefresh: () -> Unit,
    onOpenConnect: () -> Unit,
    modifier: Modifier = Modifier,
    acknowledged: Set<String> = emptySet(),
    onAcknowledge: (String) -> Unit = {},
    onOpenDetail: (String) -> Unit = {},
    filter: ResultsFilter = ResultsFilter(),
    onFilterChange: (ResultsFilter) -> Unit = {},
    scrollState: ScrollState = rememberScrollState(),
    selectedId: String? = null,
) {
    LoadableColumn(
        title = stringResource(R.string.results_title),
        state = state,
        onRefresh = onRefresh,
        onOpenConnect = onOpenConnect,
        modifier = modifier,
        scrollState = scrollState,
        snapshotNote = stringResource(R.string.results_snapshot_note),
        header = {
            Text(
                text = stringResource(R.string.main_selected_problem, problemName),
                style = MaterialTheme.typography.bodyLarge,
            )
        },
    ) { results ->
        if (results.isEmpty()) {
            Text(stringResource(R.string.results_empty))
        } else {
            val shown = filterResults(results, filter)
            ResultsFilterBar(
                results = results,
                shownCount = shown.size,
                filter = filter,
                onFilterChange = onFilterChange,
            )
            // 結果の数は多くないので, LazyColumn でなく並びのまま全てを描く (問題の一覧と同じ理由)
            // 結果の識別子 (id) は一覧の中で一意の前提. 承知の上で見た状態は id に付くので, 並びが変わっても結果に付いたまま
            shown.forEach { result ->
                ResultCard(
                    result = result,
                    acknowledged = result.id in acknowledged,
                    selected = result.id == selectedId,
                    onAcknowledge = { onAcknowledge(result.id) },
                    onOpenDetail = { onOpenDetail(result.id) },
                )
            }
        }
    }
}

/**
 * 結果 1 件のカード. パッケージの名前, パッケージの種類, 作成日時, 学習の評価 (元の実験の判定), 要約を表示する.
 * 要約が無い結果 (`brief` が null) は, 要約の欄を「-」にする.
 * 判定が赤の結果は, 要約を既定で隠して「承知の上で結論を見る」を表示する (操作の後に要約を表示する. 一覧のキャッシュを表示する間も同じ).
 * 最後に読めた一覧を表示している間 ([LocalShowingSnapshot]) は, 詳細へ移るボタンを表示しない
 * (詳細は一覧を読めたときのデータから表示するので, 一覧のキャッシュからは開けないため. 共有も詳細から行うので表示されない).
 */
@Composable
private fun ResultCard(
    result: InferenceResult,
    acknowledged: Boolean,
    onAcknowledge: () -> Unit,
    onOpenDetail: () -> Unit,
    selected: Boolean = false,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        // 右に詳細を表示しているカードは枠を太くする (色だけに頼らず「選択中」の文も表示する)
        border = if (selected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val name = result.bundle?.takeUnless { it.isBlank() }
            val noneSpoken = stringResource(R.string.value_none_spoken)
            Text(
                // 名前が空なら「-」を表示し, 読み上げでは「なし」と読ませる
                text = name ?: stringResource(R.string.value_none),
                style = MaterialTheme.typography.titleMedium,
                // 見出しにして, 読み上げの見出しの移動で結果のカードの間を飛べるようにする
                modifier = Modifier.semantics {
                    heading()
                    if (name == null) contentDescription = noneSpoken
                },
            )
            if (selected) {
                Text(
                    text = stringResource(R.string.results_selected),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            InfoRow(R.string.results_kind, bundleKindMessage(result.bundleKind))
            // 段に分けた問題の結果だけ, どの段の結果かを出す
            resultPartMessage(result)?.let { InfoRow(R.string.results_part, it) }
            InfoRow(R.string.results_created, timeMessage(result.createdAt))
            ResultJudgements(result, bundleName = name, acknowledged = acknowledged, onAcknowledge = onAcknowledge)
            // カードの全体をタップできるようにすると, 中の文字と「承知の上で結論を見る」が 1 つに束ねられて読み上げが崩れるので,
            // 詳細へは専用のボタンで移る (ボタンは Material 3 が 48dp 以上のタップできる大きさを保つ).
            // 読み上げにはパッケージの名前を添え, カードが複数あっても何の詳細か分かるようにする
            // 名前が無いカードは, 作成日時を添えて見分けられるようにする (時刻も無ければ「なし」)
            val showingSnapshot = LocalShowingSnapshot.current
            val openName = name ?: formatTime(result.createdAt)?.let { stringResource(R.string.results_open_detail_time, it) } ?: noneSpoken
            val openSpoken = stringResource(R.string.results_open_detail_spoken, openName)
            if (!showingSnapshot) {
                TextButton(onClick = onOpenDetail, modifier = Modifier.semantics { contentDescription = openSpoken }) {
                    Text(stringResource(R.string.results_open_detail))
                }
            }
        }
    }
}

/**
 * 元の実験の判定 (画面では「学習の評価」). 項目名, 色のマーク, 見出しの文を並べる.
 * 灰で理由があれば, 次の行に別の文で表示する.
 * 色だけに頼らないため, マークの形を色ごとに変え (赤は丸の x, 黄は三角, 緑は丸のチェック, 灰は丸の横線),
 * 見出しの文でも示す. 項目名「学習の評価」は見出し (heading) にし, TalkBack の見出し移動で止まれるようにする.
 * 色の名前は画面の文に含めない (ML-Provide と同じ).
 */
@Composable
internal fun ExperimentVerdictLine(verdict: ExperimentVerdict) {
    val level = verdict.levelType
    // 緑, 黄, 赤は段階の見出しを, 灰は常に「判定できません」を見出しにする
    val headline = if (usesReasonAsHeadline(verdict)) {
        verdict.reason.orEmpty()
    } else {
        stringResource(experimentHeadlineId(level))
    }
    Column {
        JudgementHeading(R.string.results_training)
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.semantics(mergeDescendants = true) { contentDescription = headline },
        ) {
            // マークは読み上げない (見出しの文で読むため). contentDescription を null にする
            Icon(
                painter = painterResource(experimentIcon(level)),
                contentDescription = null,
                tint = experimentColor(level),
                modifier = Modifier.size(20.dp),
            )
            Text(text = headline, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
        }
        // 灰の理由は見出しとは別の文として次の行に表示する
        experimentGrayReason(verdict)?.let {
            Text(text = it, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** 判定の段階ごとのマークの画像. */
private fun experimentIcon(level: VerdictLevel): Int =
    when (level) {
        VerdictLevel.Good -> R.drawable.ic_verdict_good
        VerdictLevel.Unclear -> R.drawable.ic_verdict_unclear
        VerdictLevel.Bad -> R.drawable.ic_verdict_bad
        VerdictLevel.None -> R.drawable.ic_verdict_none
    }

/** 判定の段階ごとのマークの色. 緑, 黄, 赤は色のリソース (明るい表示と暗い表示で別の値), 灰はテーマの色. */
@Composable
private fun experimentColor(level: VerdictLevel): Color =
    when (level) {
        VerdictLevel.Good -> colorResource(R.color.verdict_good)
        VerdictLevel.Unclear -> colorResource(R.color.verdict_unclear)
        VerdictLevel.Bad -> colorResource(R.color.verdict_bad)
        VerdictLevel.None -> MaterialTheme.colorScheme.onSurfaceVariant
    }

/**
 * 結論を出していない理由の見出しと本文. 結果のタブの隠した要約と, 写真の赤の結果で同じ文を使う.
 * 見出しと本文を 1 つの項目として読み上げる (結論を出していないことと, その理由を続けて伝えるため).
 * heading() は, 読み上げの見出し移動で止まれるようにする指定.
 */
@Composable
internal fun HeldNotice() {
    Column(modifier = Modifier.semantics(mergeDescendants = true) { heading() }) {
        Text(
            text = stringResource(R.string.results_held_title),
            style = MaterialTheme.typography.titleSmall,
        )
        Text(
            text = stringResource(R.string.results_held_body),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

/** 隠した要約の代わりに表示する欄. 隠した理由と「承知の上で結論を見る」を表示する. [bundleName] はパッケージの名前 (無ければ null), [onShow] はタップしたとき. */
@Composable
internal fun HeldBrief(bundleName: String?, onShow: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        HeldNotice()
        // カードが複数あっても何の結論か分かるよう, 読み上げにはパッケージの名前を添える (見た目の文字は変えない)
        val spokenName = bundleName ?: stringResource(R.string.value_none_spoken)
        val showSpoken = stringResource(R.string.results_held_show_spoken, spokenName)
        OutlinedButton(onClick = onShow, modifier = Modifier.semantics { contentDescription = showSpoken }) {
            Text(stringResource(R.string.results_held_show))
        }
    }
}

/**
 * 結果 1 件の要約と 2 つの判定を表示する. 順は ML-Provide の結果の画面と同じで, 決めたこと, この結果, 学習の評価, 次にすることの順.
 * 「この結果」は, 推論した結果が当てになるか (`brief`) の判定.
 * 「学習の評価」は, 元の実験が比べる相手を上回ったか (`experiment_verdict`) の判定.
 * どちらにも見出し (heading) を付けて分ける.
 * 判定が赤で結論を隠している間は, 学習の評価の次に隠した理由を表示する.
 */
@Composable
internal fun ResultJudgements(
    result: InferenceResult,
    bundleName: String?,
    acknowledged: Boolean,
    onAcknowledge: () -> Unit,
) {
    val brief = result.brief
    val training = result.experimentVerdict
    when {
        brief == null -> {
            InfoRow(R.string.results_brief, Message(R.string.value_none))
            training?.let { ExperimentVerdictLine(it) }
        }
        holdsBrief(result) && !acknowledged -> {
            training?.let { ExperimentVerdictLine(it) }
            HeldBrief(bundleName = bundleName, onShow = onAcknowledge)
        }
        else -> {
            BriefLine(R.string.results_decided, brief.decided?.let { AnnotatedString(it) })
            BriefLine(R.string.results_verdict, verdictText(brief), isHeading = true)
            training?.let { ExperimentVerdictLine(it) }
            BriefLine(R.string.results_next, brief.next?.let { AnnotatedString(it) })
        }
    }
}

/** 判定の項目名 (「この結果」「学習の評価」). 見出し (heading) にして, TalkBack の見出し移動で止まれるようにする. */
@Composable
private fun JudgementHeading(@StringRes label: Int) {
    Text(
        text = stringResource(label),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.semantics { heading() },
    )
}

/**
 * この結果の文. 判定の言葉 (当てになります など) だけを太字にして, 理由の続きを並べる (ML-Provide と同じ).
 * 判定も理由も無ければ null (「-」を表示する).
 */
@Composable
private fun verdictText(brief: Brief): AnnotatedString? {
    if (brief.verdict == null && brief.reason == null) return null
    val head = stringResource(verdictName(brief.verdictType))
    val rest = reasonRest(head, brief.reason)
    // buildAnnotatedString は, 部分ごとに文字の飾りを変えた 1 つの文を作る
    return buildAnnotatedString {
        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(head) }
        append(rest)
    }
}

/**
 * 要約の 1 行. 項目の名前を上に小さく, 値をその下に表示する (値は長い文なので, 横に並べない).
 * [isHeading] が true なら項目名を見出し (heading) にし, 値は別の文として読み上げる.
 * false なら項目名と値を 1 つに連結して読み上げる.
 * 値が無ければ「-」を表示し, 読み上げでは「なし」と読ませる.
 */
@Composable
private fun BriefLine(@StringRes label: Int, value: AnnotatedString?, isHeading: Boolean = false) {
    val labelText = stringResource(label)
    val none = stringResource(R.string.value_none_spoken)
    val spoken = when {
        isHeading -> value?.text ?: none
        value == null -> stringResource(R.string.value_spoken_none, labelText)
        else -> stringResource(R.string.value_spoken, labelText, value.text)
    }
    Column {
        if (isHeading) {
            JudgementHeading(label)
        } else {
            Text(
                text = labelText,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.clearAndSetSemantics {},
            )
        }
        Text(
            text = value ?: AnnotatedString(stringResource(R.string.value_none)),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.semantics { contentDescription = spoken },
        )
    }
}

/** Android Studio で見た目を確認するためのプレビュー. アプリには表示されない. */
@Preview(showBackground = true)
@Composable
private fun ResultsContentPreview() {
    val results = listOf(
        InferenceResult(
            id = "r2", bundle = "解約の予測", kind = "image", createdAt = "2026-12-01T09:30:00+09:00",
            brief = Brief(
                decided = "解約しそうな顧客を見分けます",
                verdict = "reliable",
                reason = "当てになります. 検証の正解率は 91% です",
                next = "新しい顧客で試してください",
            ),
            experimentVerdictJson = buildJsonObject { put("level", "good"); put("reason", "比べる相手を上回りました") },
        ),
        InferenceResult(
            id = "r1", bundle = "既製の分類", kind = "ready", createdAt = "2026-11-30T21:05:00+09:00",
            brief = Brief(decided = "a", verdict = "unreliable", reason = "当てになりません", next = "b"),
            experimentVerdictJson = buildJsonObject { put("level", "bad"); put("reason", "比べる相手を明らかに下回りました") },
        ),
    )
    MLMobileTheme {
        ResultsContent(
            state = Loadable(value = results),
            problemName = "解約の引き止め",
            onRefresh = {},
            onOpenConnect = {},
        )
    }
}
