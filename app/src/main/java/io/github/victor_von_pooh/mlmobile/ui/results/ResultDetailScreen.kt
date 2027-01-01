package io.github.victor_von_pooh.mlmobile.ui.results

import io.github.victor_von_pooh.mlmobile.ui.common.LocalScreenNames
import io.github.victor_von_pooh.mlmobile.ui.common.messageText
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import io.github.victor_von_pooh.mlmobile.ui.common.LocalProblemParts
import io.github.victor_von_pooh.mlmobile.ui.common.StatusMark
import io.github.victor_von_pooh.mlmobile.ui.common.StatusMeaning
import io.github.victor_von_pooh.mlmobile.ui.common.statusColor
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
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
import io.github.victor_von_pooh.mlmobile.data.BriefLevel
import io.github.victor_von_pooh.mlmobile.ui.common.InfoRow
import io.github.victor_von_pooh.mlmobile.ui.common.Loadable
import io.github.victor_von_pooh.mlmobile.ui.common.Message
import io.github.victor_von_pooh.mlmobile.ui.common.ProblemPanel
import io.github.victor_von_pooh.mlmobile.ui.common.ScreenHeading
import io.github.victor_von_pooh.mlmobile.ui.common.StatusChip
import io.github.victor_von_pooh.mlmobile.ui.common.formatTime
import io.github.victor_von_pooh.mlmobile.ui.common.resolve
import io.github.victor_von_pooh.mlmobile.ui.common.statusMeaning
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
 * @param onOpenCurve 「元の学習の loss 曲線」をタップしたとき (ジョブの識別子)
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
 * 詳細の画面の中身. 上の帯 (戻る矢印, 題, 共有), 問題の名前, 結果の中身の順に並べる.
 * 題は一覧のカードと同じ「12/5 12:51 の結果」. 結果がまだ無いときは「結果の詳細」.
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
 * @param onOpenCurve 「元の学習の loss 曲線」をタップしたとき (ジョブの識別子). 行は結果がジョブの識別子を持つときだけ表示する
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
    // 題は一覧と同じ (同じ分の結果があれば手がかりを添える). 一覧に無い結果も, 足してから同じ数え方で決める
    val parts = LocalProblemParts.current
    val title = result?.let { found ->
        remember(state.value, found, parts) { resultTitleMessage(found, state.value.orEmpty(), parts) }.resolve(LocalContext.current)
    }
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
            .testTag(RESULT_DETAIL_TAG),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        DetailTopBar(
            title = title ?: stringResource(R.string.results_detail_title),
            showBack = showBack,
            onBack = onBack,
            // 一覧と並べているとき, 結果を選び替えたことを読み上げで伝える (右の欄の題が替わるため)
            announce = !showBack,
            share = if (result != null && title != null) {
                {
                    val context = LocalContext.current
                    val names = LocalScreenNames.current
                    // 隠している間も共有はできる. その間の文は結論を省く (resultShareTextOf).
                    // 読み上げは「12/10 22:53 の結果を共有する」(題をそのまま渡すと「の結果」が重なるため, 時刻だけを渡す)
                    ShareButton(
                        bundleName = formatTime(result.createdAt),
                        textProvider = { resultShareTextOf(context, result, title, problemName, problemId, acknowledged, names) },
                    )
                }
            } else {
                null
            },
        )
        Text(
            text = stringResource(R.string.main_selected_problem, problemName),
            style = MaterialTheme.typography.bodyLarge,
        )
        when {
            result != null && title != null -> ResultDetailCard(
                result = result,
                title = title,
                acknowledged = acknowledged,
                onAcknowledge = onAcknowledge,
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

/** 画面のテストが詳細の画面を見つけるための目印. 題が結果ごとに変わるため. */
internal const val RESULT_DETAIL_TAG = "result_detail"

/** 黄の判定のバッジのすぐ後に出す, 理由の文の頭の文字 (画面のテストが探す). */
internal const val CAUTION_HEAD_TAG = "result_caution_head"

/**
 * 詳細の上の帯. 左に戻る矢印 ([showBack] のときだけ), 題, 右に共有のボタンを並べる.
 * 題は見出し (heading) にする. [announce] が真 (一覧と並べている) なら, 題が替わったことを読み上げで伝える.
 * 戻る矢印は読み上げでは「結果の一覧へ戻る」. IconButton は 48dp のタップできる大きさを保つ.
 */
@Composable
private fun DetailTopBar(
    title: String,
    showBack: Boolean,
    onBack: () -> Unit,
    announce: Boolean,
    share: (@Composable () -> Unit)?,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (showBack) {
            IconButton(onClick = onBack) {
                Icon(
                    painter = painterResource(R.drawable.ic_arrow_back),
                    contentDescription = stringResource(R.string.results_back),
                )
            }
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier
                .weight(1f)
                .semantics {
                    heading()
                    if (announce) liveRegion = LiveRegionMode.Polite
                },
        )
        share?.invoke()
    }
}

/**
 * 詳細の中身. 結論と当てにできる理由を先に読めるよう, 次の順に並べる.
 * 1. 「この結果」と「学習の評価」のバッジ (状態のチップ) と, 学習の評価の理由の文
 * 2. 「結論」の大きな 1 文と補足. 箱で囲まずに大きく出す
 * 3. 区切り線と見出しで分けた, 当てにできる理由 (当てにならないときは見出しに黄の印)
 * 4. 「元の学習の loss 曲線」と「詳しく」の 48dp の行
 * 赤の学習の評価で要約を隠している間と, 要約が無い結果は, 2 と 3 の代わりに一覧と同じ判定の行を出す.
 * 題 [title] は一覧のカードと同じ (作成日時から作る. 作り方は [resultTitleMessage] を見る).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ResultDetailCard(
    result: InferenceResult,
    title: String,
    acknowledged: Boolean,
    onAcknowledge: () -> Unit,
    onOpenCurve: (String) -> Unit,
) {
    val brief = result.brief
    val showsConclusion = brief != null && !(holdsBrief(result) && !acknowledged)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val training = result.experimentVerdict
        // FlowRow は, 横に収まらないときだけ次の行へ回す並び (文字を大きくしても横にはみ出さないため)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (showsConclusion && brief != null) {
                // 学習の評価のバッジと同じく見出しにする (読み上げの見出しの移動で止まれるように)
                StatusChip(
                    meaning = brief.levelType.statusMeaning(),
                    text = messageText(verdictLabel(brief.levelType, LocalScreenNames.current)),
                    modifier = Modifier.semantics { heading() },
                )
                // 黄はバッジのすぐ後に理由の文の頭 (「差がはっきりしない」) を出す. 「注意」だけでは何に注意するかが分からないため
                cautionHead(brief.levelType, LocalScreenNames.current)?.let { head ->
                    Text(
                        text = head,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = statusColor(StatusMeaning.Caution),
                        modifier = Modifier.align(Alignment.CenterVertically).testTag(CAUTION_HEAD_TAG),
                    )
                }
            }
            training?.let { ExperimentBadge(it) }
        }
        training?.let { experimentReasonText(it) }?.let { Text(text = it, style = MaterialTheme.typography.bodyMedium) }
        if (showsConclusion && brief != null) {
            ConclusionBlock(brief)
            ReasonsSection(brief)
        } else {
            // 要約が無いか, 赤で隠している間は一覧と同じ判定の行 (隠している間は「承知の上で結論を見る」).
            // 学習の評価は上のバッジで出したので重ねない
            ResultJudgements(
                result,
                bundleName = title,
                acknowledged = acknowledged,
                onAcknowledge = onAcknowledge,
                showsTraining = false,
            )
        }
        Column {
            HorizontalDivider()
            // ジョブの識別子が無い結果 (古い推論パッケージなど) では表示しない
            result.job?.let { job ->
                LinkRow(stringResource(R.string.results_curve_row)) { onOpenCurve(job) }
                HorizontalDivider()
            }
            MoreSection(result, title, acknowledged, onAcknowledge, showsConclusion)
            HorizontalDivider()
        }
    }
}

/** 結論. 「結論」, 大きな 1 文, 補足の 1 文. 判定のバッジは上のバッジの行で出す. */
@Composable
private fun ConclusionBlock(brief: Brief) {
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

/**
 * 理由. 区切り線の下に見出しと箇条を置く. 見出しは判定の色で変える (ML-Provide の結論の画面にある理由のカードと同じ 4 つ.
 * 緑でないときは, 見出しの前に判定の色の印 (黄, 赤, 灰) を付ける).
 * 箇条が無ければ (古い ML-Studio) 理由の文を 1 つの箇条にする.
 */
@Composable
private fun ReasonsSection(brief: Brief) {
    val points = brief.points.filter { it.isNotBlank() }.ifEmpty { listOfNotNull(brief.reason?.takeUnless { it.isBlank() }) }
    if (points.isEmpty()) return
    val level = brief.levelType
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        HorizontalDivider()
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // 印は読み上げない (見出しの文で伝わるため)
            if (level != BriefLevel.Good) StatusMark(level.statusMeaning())
            Text(
                text = reasonsHeading(level, LocalScreenNames.current),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() },
            )
        }
        points.forEach { point ->
            Row {
                // 箇条の印は飾りなので読み上げない
                Text(text = "・", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.clearAndSetSemantics {})
                Text(text = point, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/** タップして別の画面を開く 1 行. 行の全体をタップでき, 高さは 48dp 以上. */
@Composable
private fun LinkRow(text: String, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 4.dp),
    ) {
        Text(text = text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Text(text = "›", style = MaterialTheme.typography.titleMedium, modifier = Modifier.clearAndSetSemantics {})
    }
}

/**
 * 「詳しく」の 48dp の行. 既定で閉じ, 開くと種類, 段, 作成日時, 識別子, 要約の 3 行 (学習の評価は頭のバッジで出す), 学習の評価の数字を出す. 共有は上の帯に置く.
 * 開いた状態は画面の回転で残す (rememberSaveable). 結果ごとに閉じた状態から始める.
 * [showsConclusion] が偽 (要約を上の判定の行で出している) のときは, 要約の行を重ねて出さない.
 */
@Composable
private fun MoreSection(
    result: InferenceResult,
    name: String,
    acknowledged: Boolean,
    onAcknowledge: () -> Unit,
    showsConclusion: Boolean,
) {
    var open by rememberSaveable(result.id) { mutableStateOf(false) }
    val openState = stringResource(if (open) R.string.stage_detail_opened else R.string.stage_detail_closed)
    Column {
        Column {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable(role = Role.Button) { open = !open }
                    .semantics { stateDescription = openState }
                    .padding(horizontal = 4.dp),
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
                    modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    InfoRow(R.string.results_kind, bundleKindMessage(result))
                    resultPartMessage(result, LocalProblemParts.current)?.let { InfoRow(R.string.results_part, it) }
                    // 題は月日と時刻だけなので, 年を含む作成日時はここに出す
                    InfoRow(R.string.results_created, fullTimeMessage(result.createdAt))
                    InfoRow(R.string.results_id, Message(R.string.value_text, listOf(result.id)), wrapValue = true)
                    if (showsConclusion) {
                        // 学習の評価は頭のバッジで出したので, ここでは重ねない (見出しが 2 つあると読み上げで同じ判定を 2 度聞くため)
                        ResultJudgements(
                            result,
                            bundleName = name,
                            acknowledged = acknowledged,
                            onAcknowledge = onAcknowledge,
                            showsTraining = false,
                        )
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
        id = "r1", bundle = "学習済みの分類", kind = "ready", kindName = "学習済みのモデル", createdAt = "2026-11-30T21:05:00+09:00",
        brief = Brief(decided = "a", verdict = "unreliable", reason = "当てにならない", next = "b"),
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
