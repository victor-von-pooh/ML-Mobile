package io.github.victor_von_pooh.mlmobile.ui.results

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.data.Brief
import io.github.victor_von_pooh.mlmobile.data.InferenceResult
import io.github.victor_von_pooh.mlmobile.data.Verdict
import io.github.victor_von_pooh.mlmobile.ui.common.InfoRow
import io.github.victor_von_pooh.mlmobile.ui.common.Loadable
import io.github.victor_von_pooh.mlmobile.ui.common.Message
import io.github.victor_von_pooh.mlmobile.ui.common.ProblemPanel
import io.github.victor_von_pooh.mlmobile.ui.common.ScreenHeading
import io.github.victor_von_pooh.mlmobile.ui.common.formatTime
import io.github.victor_von_pooh.mlmobile.ui.common.resolve
import io.github.victor_von_pooh.mlmobile.ui.share.ShareButton
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * 結果 1 件の詳細の画面. 結果のタブの一覧と同じ [ResultsViewModel] の一覧から結果を探して表示する
 * (一覧と同じ読み込みを使い, 通信を増やさないため).
 *
 * 詳細だけが戻った場合 (アプリが止められて開き直したときなど) は一覧がまだ読まれていないので,
 * 一覧が無ければここで読む. 読んでいる間, 読めなかったとき, 読めたのに結果が無いときを分けて表示する.
 *
 * @param viewModel 結果のタブの ViewModel
 * @param resultId 表示する結果の識別子
 * @param problemName 選んだ問題の名前
 * @param problemId 選んだ問題の識別子 (共有の文に識別子を入れないための比べ用)
 * @param acknowledged 「承知の上で結論を見る」をタップした結果の識別子の集まり
 * @param onAcknowledge 結果 (識別子) の「承知の上で結論を見る」をタップしたとき
 * @param onBack 結果の一覧へ戻るとき
 * @param onOpenConnect ML-Studio との接続の画面を開くとき
 * @param showBack 「結果の一覧へ戻る」を表示するか. 一覧と並べて表示する広い画面では, 一覧が横に見えているので表示しない
 * @param onOpenCurve 「元の学習の loss の曲線」をタップしたとき (ジョブの識別子)
 */
@Composable
fun ResultDetailScreen(
    viewModel: ResultsViewModel,
    resultId: String,
    problemName: String,
    problemId: String?,
    acknowledged: Set<String>,
    onAcknowledge: (String) -> Unit,
    onBack: () -> Unit,
    onOpenConnect: () -> Unit,
    modifier: Modifier = Modifier,
    showBack: Boolean = true,
    onOpenCurve: (String) -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val details by viewModel.details.collectAsStateWithLifecycle()
    // 一覧がまだ読めていなければ読む (読んでいる途中なら ViewModel 側が重ねて読まない)
    LaunchedEffect(Unit) { if (viewModel.state.value.value == null) viewModel.refresh() }
    // 結論の 1 文と理由の箇条は詳細の経路にだけあるので, 開くたびに読む (読めなければ一覧の値で出す)
    LaunchedEffect(resultId) { viewModel.loadDetail(resultId) }
    ResultDetailContent(
        state = state,
        resultId = resultId,
        detail = details[resultId],
        problemName = problemName,
        problemId = problemId,
        acknowledged = resultId in acknowledged,
        onAcknowledge = { onAcknowledge(resultId) },
        onBack = onBack,
        onRefresh = viewModel::refresh,
        onOpenConnect = onOpenConnect,
        modifier = modifier,
        showBack = showBack,
        onOpenCurve = onOpenCurve,
    )
}

/**
 * 詳細の画面の中身. 見出し, 戻るボタン, 問題の名前, 結果のカードの順に並べる (読み上げが見出しから始まるように,
 * 見出しを最初に置く).
 * カードにはパッケージの名前と種類, 作成日時 (年つき), 結果の識別子, 学習の評価, 要約の全ての行を表示する.
 * 判定が赤で要約を隠しているときは, 一覧と同じく「承知の上で結論を見る」を表示する.
 *
 * 一覧がまだ無いときは, 読んでいる間は「ML-Studio から読み込んでいます…」, 読めなかったときは理由と「再読み込み」を表示する.
 * 一覧が読めたのに結果が無いときだけ, 見つからない旨を表示する.
 *
 * @param state 結果の一覧を読む状態
 * @param resultId 表示する結果の識別子
 * @param acknowledged 赤の結論を見ると決めたか
 * @param onAcknowledge 「承知の上で結論を見る」をタップしたとき
 * @param onBack 結果の一覧へ戻るとき
 * @param onRefresh 再読み込みするとき
 * @param onOpenConnect ML-Studio との接続の画面を開くとき
 * @param showBack 「結果の一覧へ戻る」を表示するか
 * @param onOpenCurve 「元の学習の loss の曲線」をタップしたとき (ジョブの識別子). 行は結果がジョブの識別子を持つときだけ表示する
 * @param detail 詳細の経路で読めた結果. 無ければ一覧の結果で出す
 */
@Composable
fun ResultDetailContent(
    state: Loadable<List<InferenceResult>>,
    resultId: String,
    problemName: String,
    acknowledged: Boolean,
    onAcknowledge: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    problemId: String? = null,
    onRefresh: () -> Unit = {},
    onOpenConnect: () -> Unit = {},
    showBack: Boolean = true,
    onOpenCurve: (String) -> Unit = {},
    detail: InferenceResult? = null,
) {
    val result = detail?.takeIf { it.id == resultId } ?: findResult(state.value, resultId)
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        ScreenHeading(stringResource(R.string.results_detail_title))
        // システムの戻る操作と同じ. TextButton は 48dp 以上のタップできる大きさを保つ
        if (showBack) TextButton(onClick = onBack) { Text(stringResource(R.string.results_back)) }
        Text(
            text = stringResource(R.string.main_selected_problem, problemName),
            style = MaterialTheme.typography.bodyLarge,
        )
        when {
            result != null -> ResultDetailCard(
                result = result,
                // 題は一覧と同じ (同じ分の結果があれば手がかりを添える). 一覧に無い結果も, 足してから同じ数え方で決める
                title = remember(state.value, result) { resultTitleMessage(result, state.value.orEmpty()) }
                    .resolve(LocalContext.current),
                problemName = problemName,
                problemId = problemId,
                acknowledged = acknowledged,
                onAcknowledge = onAcknowledge,
                announce = !showBack,
                onOpenCurve = onOpenCurve,
            )
            // 一覧が読めていない: 読み込み中か読めなかったか. 結果が無いと言い切らない
            state.value == null && state.problem != null ->
                ProblemPanel(problem = state.problem, onRetry = onRefresh, onOpenConnect = onOpenConnect)
            state.value == null ->
                // 常に在る入れ物に liveRegion を付け, 読み込みの状態を伝える (一覧と同じ)
                Column(modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp))
                        Text(stringResource(R.string.common_loading))
                    }
                }
            else -> Text(stringResource(if (showBack) R.string.results_not_found else R.string.results_not_found_side))
        }
    }
}

/**
 * 詳細の中身. ML-Provide の分類の結果の画面と同じ並び (ラベル, 結論, 理由の箇条, 元の学習の曲線, 詳しく) で表示する.
 * 赤の学習の評価で要約を隠している間と, 要約が無い結果は, 結論と理由のカードの代わりに一覧と同じ判定の行を出す.
 * 題 [title] は一覧のカードと同じ (作成日時から作る. 作り方は [resultTitleMessage] を見る). [announce] は一覧と並べているか.
 */
@Composable
private fun ResultDetailCard(
    result: InferenceResult,
    title: String,
    problemName: String,
    problemId: String?,
    acknowledged: Boolean,
    onAcknowledge: () -> Unit,
    announce: Boolean,
    onOpenCurve: (String) -> Unit,
) {
    val name = title
    val brief = result.brief
    val showsConclusion = brief != null && !(holdsBrief(result) && !acknowledged)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = name,
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.semantics {
                        heading()
                        // 一覧と並べているとき, 結果を選び替えたことを読み上げで伝える (右の欄の題が替わるため)
                        if (announce) liveRegion = LiveRegionMode.Polite
                    },
                )
                if (showsConclusion && brief != null) {
                    ConclusionBlock(brief)
                } else {
                    // 要約が無いか, 赤で隠している間は一覧と同じ判定の行 (隠している間は「承知の上で結論を見る」)
                    ResultJudgements(result, bundleName = name, acknowledged = acknowledged, onAcknowledge = onAcknowledge)
                }
            }
        }
        if (showsConclusion && brief != null) ReasonsCard(brief)
        // ジョブの識別子が無い結果 (古い推論パッケージなど) では表示しない
        result.job?.let { job -> LinkRow(stringResource(R.string.results_curve_row)) { onOpenCurve(job) } }
        MoreSection(result, name, problemName, problemId, acknowledged, onAcknowledge, showsConclusion)
    }
}

/** 判定のラベルの文と色. ML-Provide の結論のカードと同じく, この結果の判定から決める. */
private fun verdictLabel(verdict: Verdict): Pair<Int, Int> =
    when (verdict) {
        Verdict.Reliable -> R.string.results_label_reliable to R.color.verdict_good
        Verdict.Unreliable -> R.string.results_label_unreliable to R.color.verdict_bad
        Verdict.Unknown, Verdict.Unrecognized -> R.string.results_label_unknown to R.color.verdict_unclear
    }

/** 結論のカードの中身. 判定のラベル (色と文字), 「結論」, 大きな 1 文, 補足の 1 文. */
@Composable
private fun ConclusionBlock(brief: Brief) {
    val (label, color) = verdictLabel(brief.verdictType)
    val tint = colorResource(color)
    Text(
        text = stringResource(label),
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.Bold,
        color = tint,
        modifier = Modifier
            .border(1.dp, tint, RoundedCornerShape(50))
            .background(tint.copy(alpha = 0.08f), RoundedCornerShape(50))
            .padding(horizontal = 12.dp, vertical = 2.dp),
    )
    Text(
        text = stringResource(R.string.results_conclusion),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    // 古い ML-Studio と一覧の値では結論の 1 文が無いので, 決めたことを出す (ML-Provide の古い API の扱いと同じ)
    val headline = brief.headline?.takeUnless { it.isBlank() } ?: brief.decided
    Text(
        text = headline ?: stringResource(R.string.value_none),
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.Bold,
    )
    brief.headlineNote?.takeUnless { it.isBlank() }?.let {
        Text(text = it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** 理由のカード. 見出しは判定で変え, 中身は理由の箇条. 箇条が無ければ (古い ML-Studio) 理由の文を 1 つの箇条にする. */
@Composable
private fun ReasonsCard(brief: Brief) {
    val points = brief.points.filter { it.isNotBlank() }.ifEmpty { listOfNotNull(brief.reason?.takeUnless { it.isBlank() }) }
    if (points.isEmpty()) return
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = stringResource(
                    if (brief.verdictType == Verdict.Reliable) R.string.results_reasons_reliable else R.string.results_reasons_unreliable,
                ),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() },
            )
            points.forEach { point ->
                Row {
                    // 箇条の印は飾りなので読み上げない
                    Text(text = "・", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.clearAndSetSemantics {})
                    Text(text = point, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

/** タップして別の画面を開く 1 行のカード. 行の全体をタップでき, 高さは 48dp 以上. */
@Composable
private fun LinkRow(text: String, onClick: () -> Unit) {
    Card(onClick = onClick, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 16.dp),
        ) {
            Text(text = text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text(text = "›", style = MaterialTheme.typography.titleMedium, modifier = Modifier.clearAndSetSemantics {})
        }
    }
}

/**
 * 「詳しく」. 既定で閉じ, 開くと種類, 段, 作成日時, 識別子, 要約の 4 行, 学習の評価の数字, 共有を出す.
 * 開いた状態は画面の回転で残す (rememberSaveable). 結果ごとに閉じた状態から始める.
 * [showsConclusion] が偽 (要約を上の判定の行で出している) のときは, 要約の行を重ねて出さない.
 */
@Composable
private fun MoreSection(
    result: InferenceResult,
    name: String,
    problemName: String,
    problemId: String?,
    acknowledged: Boolean,
    onAcknowledge: () -> Unit,
    showsConclusion: Boolean,
) {
    var open by rememberSaveable(result.id) { mutableStateOf(false) }
    val openState = stringResource(if (open) R.string.stage_detail_opened else R.string.stage_detail_closed)
    Card(modifier = Modifier.fillMaxWidth()) {
        Column {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable(role = Role.Button) { open = !open }
                    .semantics { stateDescription = openState }
                    .padding(horizontal = 16.dp),
            ) {
                Text(
                    text = stringResource(R.string.results_more),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = stringResource(if (open) R.string.stage_detail_mark_open else R.string.stage_detail_mark_closed),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.clearAndSetSemantics {},
                )
            }
            if (open) {
                Column(
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    InfoRow(R.string.results_kind, bundleKindMessage(result.bundleKind))
                    resultPartMessage(result)?.let { InfoRow(R.string.results_part, it) }
                    // 題は月日と時刻だけなので, 年を含む作成日時はここに出す
                    InfoRow(R.string.results_created, fullTimeMessage(result.createdAt))
                    InfoRow(R.string.results_id, Message(R.string.value_text, listOf(result.id)), wrapValue = true)
                    if (showsConclusion) {
                        ResultJudgements(result, bundleName = name, acknowledged = acknowledged, onAcknowledge = onAcknowledge)
                    }
                    result.experimentVerdict?.text?.let { text ->
                        Column {
                            Text(
                                text = stringResource(R.string.results_experiment_text),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(text = text, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    // 隠している間も共有はできる. その間の文は結論を省く (resultShareTextOf)
                    val context = LocalContext.current
                    // 読み上げは「12/10 22:53 の結果を共有する」(題をそのまま渡すと「の結果」が重なるため, 時刻だけを渡す)
                    ShareButton(bundleName = formatTime(result.createdAt), textProvider = { resultShareTextOf(context, result, name, problemName, problemId, acknowledged) })
                }
            }
        }
    }
}

/** Android Studio で見た目を確認するためのプレビュー. アプリには表示されない. */
@Preview(showBackground = true)
@Composable
private fun ResultDetailContentPreview() {
    val result = InferenceResult(
        id = "r1", bundle = "既製の分類", kind = "ready", createdAt = "2026-11-30T21:05:00+09:00",
        brief = Brief(decided = "a", verdict = "unreliable", reason = "当てになりません", next = "b"),
        experimentVerdictJson = buildJsonObject { put("level", "bad"); put("reason", "比べる相手を明らかに下回りました") },
    )
    MLMobileTheme {
        ResultDetailContent(
            state = Loadable(value = listOf(result)),
            resultId = result.id,
            problemName = "解約の引き止め",
            acknowledged = false,
            onAcknowledge = {},
            onBack = {},
        )
    }
}
