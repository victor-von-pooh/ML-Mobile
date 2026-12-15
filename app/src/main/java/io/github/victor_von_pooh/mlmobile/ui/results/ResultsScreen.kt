package io.github.victor_von_pooh.mlmobile.ui.results

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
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
import io.github.victor_von_pooh.mlmobile.ui.common.LoadableColumn
import io.github.victor_von_pooh.mlmobile.ui.common.LocalProblemParts
import io.github.victor_von_pooh.mlmobile.ui.common.LocalShowingSnapshot
import io.github.victor_von_pooh.mlmobile.ui.common.Message
import io.github.victor_von_pooh.mlmobile.ui.common.StatusChip
import io.github.victor_von_pooh.mlmobile.ui.common.resolve
import io.github.victor_von_pooh.mlmobile.ui.common.statusMeaning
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
        // 題は上の帯に出す (MainTopBar). タブの頭に題の行を置かず, 中身を上に寄せるため
        title = null,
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
            // 題は絞り込む前の一覧で 1 回だけ作る (絞り込みで題が変わらないように. 再コンポーズのたびに全件を見直さないように)
            // 段の呼び名の順は, 選んだ問題の段の並びから決める
            val parts = LocalProblemParts.current
            val titles = remember(results, parts) { resultTitles(results, parts) }
            val context = LocalContext.current
            shown.forEach { result ->
                ResultCard(
                    result = result,
                    title = (titles[result.id] ?: resultTitleMessage(result, results, parts)).resolve(context),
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
 * 結果 1 件のカード. 上から次の順に並べる.
 * 1 行目は題 [title] (作成日時から作る. 作り方は [resultTitles] を見る) と種類の小さなカード, 2 行目は学習の評価 (元の実験の判定) のバッジ.
 * その下に要約を表示する. 要約の「この結果」は一番強く出す (一覧で一番知りたい答えのため).
 * 要約が無い結果 (`brief` が null) は, 要約の欄を「-」にする.
 * 判定が赤の結果は, 要約を既定で隠して「承知の上で結論を見る」を表示する (操作の後に要約を表示する. 一覧のキャッシュを表示する間も同じ).
 * 隠している間は「承知の上で結論を見る」と「詳細を見る」を同じ行に並べ, カードの高さを詰める.
 * 最後に読めた一覧を表示している間 ([LocalShowingSnapshot]) は, 詳細へ移るボタンを表示しない
 * (詳細は一覧を読めたときのデータから表示するので, 一覧のキャッシュからは開けないため. 共有も詳細から行うので表示されない).
 */
@Composable
private fun ResultCard(
    result: InferenceResult,
    title: String,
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
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    // 見出しにして, TalkBack の見出しの移動で結果のカードの間を行き来できるようにする.
                    // weight(1f) で残りの幅を取り, 長い題は種類のカードを押し出さずに折り返す
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                val kindName = bundleKindMessage(result).resolve(LocalContext.current)
                // 読み上げは「推論パッケージの種類 画像」とし, 項目の名前を添える (見た目は種類の語だけ)
                KindTag(text = kindName, spoken = stringResource(R.string.value_spoken, stringResource(R.string.results_kind), kindName))
            }
            if (selected) {
                Text(
                    text = stringResource(R.string.results_selected),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            result.experimentVerdict?.let { ExperimentVerdictLine(it) }
            // 段に分けた問題の結果だけ, どの段の結果かを出す
            resultPartMessage(result, LocalProblemParts.current)?.let { InfoRow(R.string.results_part, it) }
            // カードの全体をタップできるようにすると, 中の文字と「承知の上で結論を見る」が 1 つに束ねられて読み上げが崩れるので,
            // 詳細へは専用のボタンで移る (ボタンは Material 3 が 48dp 以上のタップできる大きさを保つ).
            // 読み上げには題を添え, カードが複数あっても何の詳細か分かるようにする (同じ分の結果は題に段か種類が入る)
            val showingSnapshot = LocalShowingSnapshot.current
            val openSpoken = stringResource(R.string.results_open_detail_spoken, title)
            val openButton: @Composable () -> Unit = {
                TextButton(onClick = onOpenDetail, modifier = Modifier.semantics { contentDescription = openSpoken }) {
                    Text(stringResource(R.string.results_open_detail))
                }
            }
            // 結論を隠しているか (ResultJudgements が隠した欄を出す条件と同じ)
            val held = holdsBrief(result) && !acknowledged
            ResultJudgements(
                result,
                bundleName = title,
                acknowledged = acknowledged,
                onAcknowledge = onAcknowledge,
                showsTraining = false,
                heldTrailing = if (showingSnapshot) null else openButton,
            )
            // 結論を隠している間は「詳細を見る」を「承知の上で結論を見る」の行に置いたので, ここには出さない
            if (!showingSnapshot && !held) openButton()
        }
    }
}

/**
 * 元の実験の判定 (画面では「学習の評価」). 「学習の評価: 下回る」のバッジ (状態のチップ) と, 理由の文を並べる.
 * バッジは印, 色, 文字の組. 色と印で良し悪しが分かり, 何の判定かは「学習の評価」の文字で分かる. 理由の文はバッジの外に置く.
 * バッジは見出し (heading) にし, TalkBack の見出し移動で止まれるようにする. 色の名前は画面の文に含めない (ML-Provide と同じ).
 */
@Composable
internal fun ExperimentVerdictLine(verdict: ExperimentVerdict) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ExperimentBadge(verdict)
        experimentReasonText(verdict)?.let { Text(text = it, style = MaterialTheme.typography.bodyMedium) }
    }
}

/** 「学習の評価: 下回る」のバッジ (状態のチップ). 見出し (heading) にし, TalkBack の見出しの移動で止まれるようにする. */
@Composable
internal fun ExperimentBadge(verdict: ExperimentVerdict) {
    val level = verdict.levelType
    StatusChip(
        meaning = level.statusMeaning(),
        text = stringResource(R.string.results_training_badge, stringResource(filterLevelLabel(level))),
        modifier = Modifier.semantics { heading() },
    )
}

/**
 * 学習の評価の理由の文. 緑, 黄, 赤は判定の理由 (無ければ既定の文) を, 灰は判定の理由があるときだけ返す
 * (判定できないことはバッジで伝わるため). 出さないときは null.
 */
@Composable
internal fun experimentReasonText(verdict: ExperimentVerdict): String? {
    val level = verdict.levelType
    return when {
        usesReasonAsHeadline(verdict) -> verdict.reason
        level == VerdictLevel.None -> experimentGrayReason(verdict)
        else -> stringResource(experimentHeadlineId(level))
    }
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

/**
 * 隠した要約の代わりに表示する欄. 隠した理由と「承知の上で結論を見る」を表示する. [bundleName] は結果の題 (無ければ null), [onShow] はタップしたとき.
 * [trailing] は「承知の上で結論を見る」と同じ行の右に並べるボタン (結果のカードの「詳細を見る」). 狭い幅では次の行へ回す.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HeldBrief(bundleName: String?, onShow: () -> Unit, trailing: (@Composable () -> Unit)? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        HeldNotice()
        // カードが複数あっても何の結論か分かるよう, 読み上げにはパッケージの名前を添える (見た目の文字は変えない)
        val spokenName = bundleName ?: stringResource(R.string.value_none_spoken)
        val showSpoken = stringResource(R.string.results_held_show_spoken, spokenName)
        // FlowRow は, 横に収まらないときだけ次の行へ回す並び (文字を大きくしても横にはみ出さないため)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedButton(onClick = onShow, modifier = Modifier.semantics { contentDescription = showSpoken }) {
                Text(stringResource(R.string.results_held_show))
            }
            trailing?.invoke()
        }
    }
}

/**
 * 結果 1 件の要約と 2 つの判定を表示する. 順は ML-Provide の結果の画面と同じで, 決めたこと, この結果, 学習の評価, 次にすること の順.
 * 「この結果」は, 推論した結果が当てになるか (`brief`) の判定. 一番強く出す (判定の言葉を太字にし, 文字を他の行より大きくする).
 * 「学習の評価」は, 元の実験が比べる相手を上回ったか (`experiment_verdict`) の判定.
 * どちらにも見出し (heading) を付けて分ける.
 * 判定が赤で結論を隠している間は, 学習の評価の次に隠した理由を表示する.
 *
 * @param showsTraining 学習の評価をここに出すか. 結果のカードは 2 行目に自分で出すので false を渡す
 * @param heldTrailing 結論を隠している間に「承知の上で結論を見る」の右に並べるボタン
 */
@Composable
internal fun ResultJudgements(
    result: InferenceResult,
    bundleName: String?,
    acknowledged: Boolean,
    onAcknowledge: () -> Unit,
    showsTraining: Boolean = true,
    heldTrailing: (@Composable () -> Unit)? = null,
) {
    val brief = result.brief
    val training = result.experimentVerdict?.takeIf { showsTraining }
    when {
        brief == null -> {
            InfoRow(R.string.results_brief, Message(R.string.value_none))
            training?.let { ExperimentVerdictLine(it) }
        }
        holdsBrief(result) && !acknowledged -> {
            training?.let { ExperimentVerdictLine(it) }
            HeldBrief(bundleName = bundleName, onShow = onAcknowledge, trailing = heldTrailing)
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
            // 見出しにした「この結果」は, 一覧で一番知りたい答えなので他の行より大きくする
            style = if (isHeading) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium,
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
            id = "r2", bundle = "解約の予測", kind = "image", kindName = "画像", createdAt = "2026-12-01T09:30:00+09:00",
            brief = Brief(
                decided = "解約しそうな顧客を見分けます",
                verdict = "reliable",
                reason = "当てになります。検証の accuracy は 91% です",
                next = "新しい顧客で試してください",
            ),
            experimentVerdictJson = buildJsonObject { put("level", "good"); put("reason", "比べる相手を上回りました") },
        ),
        InferenceResult(
            id = "r1", bundle = "既製の分類", kind = "ready", kindName = "既製のモデル", createdAt = "2026-11-30T21:05:00+09:00",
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
