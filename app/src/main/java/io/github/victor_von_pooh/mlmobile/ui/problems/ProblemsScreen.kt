package io.github.victor_von_pooh.mlmobile.ui.problems

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.data.Problem
import io.github.victor_von_pooh.mlmobile.data.Stage
import io.github.victor_von_pooh.mlmobile.data.StageProgress
import io.github.victor_von_pooh.mlmobile.ui.common.Loadable
import io.github.victor_von_pooh.mlmobile.ui.common.LoadableColumn
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme

/**
 * 問題の一覧と進みの画面 (下のタブ「問題」). ViewModel から様子を読み, 描くのは [ProblemsContent] に任せる.
 *
 * 画面が見えるたび (初めて開いたとき, 他のタブから戻ったとき, アプリが前に戻ったとき) に読み直す
 * (Mac で進めた段階を, 引かずに見られるようにするため). 読み直しの間も前に読めた一覧は残る.
 *
 * @param viewModel 一覧を読む ViewModel
 * @param selectedId 選んだ問題の識別子. 選んでいなければ null
 * @param onSelect 問題を押したとき
 * @param onLoaded 一覧を読めたとき (選んだ問題の名前を新しくするため)
 * @param onOpenConnect ML-Studio との接続の画面を開くとき
 */
@Composable
fun ProblemsScreen(
    viewModel: ProblemsViewModel,
    selectedId: String?,
    onSelect: (Problem) -> Unit,
    onLoaded: (List<Problem>) -> Unit,
    onOpenConnect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // LifecycleEventEffect は, 画面の寿命 (Lifecycle) の出来事が起きるたびに中の処理を動かす.
    // ON_RESUME は画面が前に出て操作できるようになったとき. タブの画面は行き先ごとに寿命を持つので,
    // 他のタブから戻ったときにも起きる
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refresh()
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val currentOnLoaded by rememberUpdatedState(onLoaded)
    // 読めた一覧が替わるたびに 1 度だけ知らせる. 描く処理の中で直に呼ぶと描き直しのたびに呼ぶので, LaunchedEffect に出す
    LaunchedEffect(state.value) {
        state.value?.let { currentOnLoaded(it) }
    }
    ProblemsContent(
        state = state,
        selectedId = selectedId,
        onRefresh = viewModel::refresh,
        onSelect = onSelect,
        onOpenConnect = onOpenConnect,
        modifier = modifier,
    )
}

/**
 * 問題の一覧と進みの画面の中身. 見出し, 読めなかったときの札, 問題ごとの札の順に並べる.
 *
 * @param state 読む様子
 * @param selectedId 選んだ問題の識別子. その問題の札に印を付ける
 * @param onRefresh 読み直すとき
 * @param onSelect 問題の札を押したとき
 * @param onOpenConnect ML-Studio との接続の画面を開くとき
 */
@Composable
fun ProblemsContent(
    state: Loadable<List<Problem>>,
    selectedId: String?,
    onRefresh: () -> Unit,
    onSelect: (Problem) -> Unit,
    onOpenConnect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LoadableColumn(
        title = stringResource(R.string.problems_title),
        state = state,
        onRefresh = onRefresh,
        onOpenConnect = onOpenConnect,
        modifier = modifier,
    ) { problems ->
        if (problems.isEmpty()) {
            Text(stringResource(R.string.problems_empty))
        } else {
            Text(
                text = stringResource(R.string.problems_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // 問題の数は多くないので, LazyColumn でなく並びのまま全てを描く
            // (外側の入れ物が引いて読み直すために縦にスクロールするので, 中に別のスクロールを入れ子にしないため)
            problems.forEach { problem ->
                ProblemCard(
                    problem = problem,
                    selected = problem.id == selectedId,
                    onClick = { onSelect(problem) },
                )
            }
        }
    }
}

/**
 * 問題 1 つの札. 名前と 5 つの段階の状態を出し, 押すとその問題を選ぶ.
 *
 * 押せる札 (`Card(onClick = ...)`) は中の文を 1 つにまとめて読み上げる. 段階の名前の直後に値を置くので,
 * 読めない段階も「データの分析, -」のように欄の名前とつないで読む.
 */
@Composable
private fun ProblemCard(problem: Problem, selected: Boolean, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        // semantics の selected は, 読み上げで「選択済み」と伝え, 画面のテストで選んだ札を見分ける印
        modifier = Modifier
            .fillMaxWidth()
            .semantics { this.selected = selected },
        // 選んだ札は枠を太くして見て分かるようにする (色だけに頼らず「選択中」の文も出す)
        border = if (selected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = problem.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    // weight(1f) は, 並びの残りの幅を全てこの部品に渡す (「選択中」を右の端に寄せるため)
                    modifier = Modifier.weight(1f),
                )
                if (selected) {
                    Text(
                        text = stringResource(R.string.problems_selected),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            // Stage.entries は enum の値を書いた順に並べた物
            Stage.entries.forEach { stage ->
                StageRow(stage = stage, progress = problem.progressOf(stage))
            }
        }
    }
}

/** 1 つの段階の行. 段階の名前と状態の名前を 1 行に並べ, 状態の短い文があればその下に出す. */
@Composable
private fun StageRow(stage: Stage, progress: StageProgress?) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row {
            Text(
                text = stringResource(stageName(stage)),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = stringResource(progressValue(progress)),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
            )
        }
        val summary = progress?.summary.orEmpty()
        if (summary.isNotBlank()) {
            Text(
                text = summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Android Studio で見た目を確かめるための下書き. アプリには出ない. */
@Preview(showBackground = true)
@Composable
private fun ProblemsContentPreview() {
    val problem = Problem(
        id = "a1b2c3d4e5f6",
        name = "解約の引き止め",
        progress = mapOf(
            "problem" to StageProgress("done", "学習のプロジェクトを書き出しました"),
            "data" to StageProgress("stale", "データセットを書き出した後に問題の答えが変わりました"),
            "model" to StageProgress("none"),
            "train" to null,
            "infer" to StageProgress("blocked", "学習した一式がありません"),
        ),
    )
    MLMobileTheme {
        ProblemsContent(
            state = Loadable(value = listOf(problem)),
            selectedId = problem.id,
            onRefresh = {},
            onSelect = {},
            onOpenConnect = {},
        )
    }
}
