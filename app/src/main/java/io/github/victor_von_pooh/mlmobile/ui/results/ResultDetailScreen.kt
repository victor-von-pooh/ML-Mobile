package io.github.victor_von_pooh.mlmobile.ui.results

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.data.Brief
import io.github.victor_von_pooh.mlmobile.data.InferenceResult
import io.github.victor_von_pooh.mlmobile.ui.common.InfoRow
import io.github.victor_von_pooh.mlmobile.ui.common.Message
import io.github.victor_von_pooh.mlmobile.ui.common.ScreenHeading
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * 結果 1 件の詳細の画面. 結果のタブの一覧と同じ [ResultsViewModel] から結果を探して出す
 * (一覧と「承知の上で結論を見る」の状態を分けないため. 詳細で見ると一覧でも出し, 逆も同じ.
 * 結果のタブを離れると両方まとめて隠し直す).
 *
 * 通信はしない. 一覧が読み直されて結果が消えたときは, 見つからない旨を出す.
 *
 * @param viewModel 結果のタブの ViewModel
 * @param resultId 出す結果の識別子
 * @param problemName 選んだ問題の名前
 * @param onBack 結果の一覧へ戻るとき
 */
@Composable
fun ResultDetailScreen(
    viewModel: ResultsViewModel,
    resultId: String,
    problemName: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val acknowledged by viewModel.acknowledged.collectAsStateWithLifecycle()
    ResultDetailContent(
        result = findResult(state.value, resultId),
        problemName = problemName,
        acknowledged = resultId in acknowledged,
        onAcknowledge = { viewModel.acknowledge(resultId) },
        onBack = onBack,
        modifier = modifier,
    )
}

/**
 * 詳細の画面の中身. 戻るボタン, 見出し, 問題の名前, 結果の札の順に並べる.
 * 札には一式の名前と種類, 作った時刻 (年つき), 結果の識別子, 元の実験の判定, 要約の全ての行を出す.
 * 判定が赤で要約を隠しているときは, 一覧と同じく「承知の上で結論を見る」を出す.
 *
 * @param result 出す結果. 一覧に見つからなければ null
 * @param acknowledged 赤の結論を見ると決めたか
 * @param onAcknowledge 「承知の上で結論を見る」を押したとき
 * @param onBack 結果の一覧へ戻るとき
 */
@Composable
fun ResultDetailContent(
    result: InferenceResult?,
    problemName: String,
    acknowledged: Boolean,
    onAcknowledge: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // 画面の左上の戻るボタン. システムの戻る操作と同じ. TextButton は 48dp 以上の押せる大きさを保つ
        TextButton(onClick = onBack) { Text(stringResource(R.string.results_back)) }
        ScreenHeading(stringResource(R.string.results_detail_title))
        Text(
            text = stringResource(R.string.main_selected_problem, problemName),
            style = MaterialTheme.typography.bodyLarge,
        )
        if (result == null) {
            Text(stringResource(R.string.results_not_found))
        } else {
            ResultDetailCard(result, acknowledged, onAcknowledge)
        }
    }
}

/** 詳細の札. 一覧の札と同じ部品を使い, 時刻に年を足し, 識別子の行を足す. */
@Composable
private fun ResultDetailCard(result: InferenceResult, acknowledged: Boolean, onAcknowledge: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val name = result.bundle?.takeUnless { it.isBlank() }
            val noneSpoken = stringResource(R.string.value_none_spoken)
            Text(
                text = name ?: stringResource(R.string.value_none),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics {
                    heading()
                    if (name == null) contentDescription = noneSpoken
                },
            )
            InfoRow(R.string.results_kind, bundleKindMessage(result.bundleKind))
            InfoRow(R.string.results_created, fullTimeMessage(result.createdAt))
            InfoRow(R.string.results_id, Message(R.string.training_time, listOf(result.id)))
            result.experimentVerdict?.let { ExperimentVerdictLine(it) }
            val brief = result.brief
            when {
                brief == null -> InfoRow(R.string.results_brief, Message(R.string.value_none))
                holdsBrief(result) && !acknowledged -> HeldBrief(bundleName = name, onShow = onAcknowledge)
                else -> BriefLines(brief)
            }
        }
    }
}

/** Android Studio で見た目を確かめるための下書き. アプリには出ない. */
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
            result = result,
            problemName = "解約の引き止め",
            acknowledged = false,
            onAcknowledge = {},
            onBack = {},
        )
    }
}
