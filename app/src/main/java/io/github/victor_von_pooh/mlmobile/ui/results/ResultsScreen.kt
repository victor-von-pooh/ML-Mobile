package io.github.victor_von_pooh.mlmobile.ui.results

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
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
import io.github.victor_von_pooh.mlmobile.data.InferenceResult
import io.github.victor_von_pooh.mlmobile.ui.common.InfoRow
import io.github.victor_von_pooh.mlmobile.ui.common.Loadable
import io.github.victor_von_pooh.mlmobile.ui.common.LoadableColumn
import io.github.victor_von_pooh.mlmobile.ui.common.Message
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme

/**
 * 結果の要約の画面 (下のタブ「結果」). ViewModel から様子を読み, 描くのは [ResultsContent] に任せる.
 *
 * 画面が見えるたび (初めて開いたとき, 他のタブから戻ったとき, アプリが前に戻ったとき) に読み直す
 * (Mac で推論した結果を, 引かずに見られるようにするため).
 *
 * @param viewModel 結果の一覧を読む ViewModel
 * @param problemName 選んだ問題の名前
 * @param onOpenConnect ML-Studio との接続の画面を開くとき
 */
@Composable
fun ResultsScreen(
    viewModel: ResultsViewModel,
    problemName: String,
    onOpenConnect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // collectAsStateWithLifecycle は, 画面が見えている間だけ Flow の最新の値を Compose の状態として受け取る
    val state by viewModel.state.collectAsStateWithLifecycle()

    // ON_RESUME は画面が前に出て操作できるようになったとき. 他のタブから戻ったときにも起きる
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refresh() }

    ResultsContent(
        state = state,
        problemName = problemName,
        onRefresh = viewModel::refresh,
        onOpenConnect = onOpenConnect,
        modifier = modifier,
    )
}

/**
 * 結果の要約の画面の中身. 見出し, 問題の名前, 読めなかったときの札, 結果の札の順に並べる.
 * 結果が 1 つも無ければ, 推論の段階で推論するように案内する.
 *
 * @param state 結果の一覧を読む様子
 * @param problemName 選んだ問題の名前
 * @param onRefresh 読み直すとき (引いたときと「もう一度読む」)
 * @param onOpenConnect ML-Studio との接続の画面を開くとき
 */
@Composable
fun ResultsContent(
    state: Loadable<List<InferenceResult>>,
    problemName: String,
    onRefresh: () -> Unit,
    onOpenConnect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LoadableColumn(
        title = stringResource(R.string.results_title),
        state = state,
        onRefresh = onRefresh,
        onOpenConnect = onOpenConnect,
        modifier = modifier,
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
            // 結果の数は多くないので, LazyColumn でなく並びのまま全てを描く (問題の一覧と同じ理由)
            results.forEach { ResultCard(it) }
        }
    }
}

/**
 * 結果 1 件の札. 一式の名前, 一式の種類, 作った時刻, 要約を出す.
 * 要約が無い結果 (`brief` が null) は, 要約の欄を「-」にする.
 */
@Composable
private fun ResultCard(result: InferenceResult) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val name = result.bundle?.takeUnless { it.isBlank() }
            val noneSpoken = stringResource(R.string.value_none_spoken)
            Text(
                // 名前が空なら「-」を出し, 読み上げでは「なし」と読ませる
                text = name ?: stringResource(R.string.value_none),
                style = MaterialTheme.typography.titleMedium,
                modifier = if (name == null) Modifier.semantics { contentDescription = noneSpoken } else Modifier,
            )
            InfoRow(R.string.results_kind, bundleKindMessage(result.bundleKind))
            InfoRow(R.string.results_created, timeMessage(result.createdAt))
            val brief = result.brief
            if (brief == null) {
                InfoRow(R.string.results_brief, Message(R.string.value_none))
            } else {
                BriefLines(brief)
            }
        }
    }
}

/** 要約の 3 行 (決めたこと, 確かさ, 次の手). ML-Provide の結果の画面の要約と同じ順. */
@Composable
private fun BriefLines(brief: Brief) {
    BriefLine(R.string.results_decided, brief.decided?.let { AnnotatedString(it) })
    BriefLine(R.string.results_verdict, verdictText(brief))
    BriefLine(R.string.results_next, brief.next?.let { AnnotatedString(it) })
}

/**
 * 確かさの文. 確かさの言葉だけを太字にして, 理由の続きを並べる (ML-Provide と同じ).
 * 確かさも理由も無ければ null (「-」を出す).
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
 * 要約の 1 行. 項目の名前を上に小さく, 値をその下に出す (値は長い文なので, 横に並べない).
 * 値が無ければ「-」を出し, 読み上げでは「なし」と読ませる.
 */
@Composable
private fun BriefLine(@StringRes label: Int, value: AnnotatedString?) {
    val labelText = stringResource(label)
    // 読み上げでは項目の名前と値を 1 つにつなげて読む (InfoRow と同じ)
    val spoken = if (value == null) {
        stringResource(R.string.value_spoken_none, labelText)
    } else {
        stringResource(R.string.value_spoken, labelText, value.text)
    }
    Column {
        Text(
            text = labelText,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.clearAndSetSemantics {},
        )
        Text(
            text = value ?: AnnotatedString(stringResource(R.string.value_none)),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.semantics { contentDescription = spoken },
        )
    }
}

/** Android Studio で見た目を確かめるための下書き. アプリには出ない. */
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
        ),
        InferenceResult(id = "r1", bundle = "既製の分類", kind = "ready", createdAt = "2026-11-30T21:05:00+09:00"),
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
