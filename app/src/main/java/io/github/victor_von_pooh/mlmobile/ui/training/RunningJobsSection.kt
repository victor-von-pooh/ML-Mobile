package io.github.victor_von_pooh.mlmobile.ui.training

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.data.EpochProgress
import io.github.victor_von_pooh.mlmobile.data.RunningJob
import io.github.victor_von_pooh.mlmobile.data.isNetworkError
import io.github.victor_von_pooh.mlmobile.data.TrainingJob
import io.github.victor_von_pooh.mlmobile.ui.common.InfoRow
import io.github.victor_von_pooh.mlmobile.ui.common.Message
import io.github.victor_von_pooh.mlmobile.ui.common.Loadable
import io.github.victor_von_pooh.mlmobile.ui.common.LocalShowingSnapshot
import io.github.victor_von_pooh.mlmobile.ui.common.ProblemPanel
import io.github.victor_von_pooh.mlmobile.ui.common.OfflineBanner
import io.github.victor_von_pooh.mlmobile.ui.common.SnapshotBanner
import io.github.victor_von_pooh.mlmobile.ui.common.SnapshotSubject
import io.github.victor_von_pooh.mlmobile.ui.common.partTitleMessage
import io.github.victor_von_pooh.mlmobile.ui.notification.TrainingNotificationPrompt
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme
import androidx.compose.ui.tooling.preview.Preview

/**
 * 学習のタブにある「実行中の学習」の欄. 全ての問題で実行中の学習を読む ViewModel と, 動いているジョブの経過時間を進める時計を持つ.
 * 描くのは [RunningJobsContent] に任せる.
 *
 * 再読み込みは呼ぶ側が [RunningJobsViewModel.refresh] で行う (学習のタブのスワイプの操作と画面が見えたときに合わせるため).
 *
 * @param viewModel 実行中の学習を読む ViewModel
 * @param onOpen 1 件をタップしたとき
 * @param onOpenConnect ML-Studio との接続の画面を開くとき
 * @param notificationPrompt 動いている学習の下に出す通知の案内. 既定は [TrainingNotificationPrompt]
 */
@Composable
fun RunningJobsSection(
    viewModel: RunningJobsViewModel,
    onOpen: (RunningJob) -> Unit,
    onOpenConnect: () -> Unit,
    modifier: Modifier = Modifier,
    notificationPrompt: @Composable () -> Unit = { TrainingNotificationPrompt() },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val failed by viewModel.failed.collectAsStateWithLifecycle()
    val truncated by viewModel.truncated.collectAsStateWithLifecycle()
    val nowMs by rememberElapsedClock(state.value?.map { it.job }, state.loadedAtMs)
    RunningJobsContent(
        state = state,
        failed = failed,
        truncated = truncated,
        nowMs = nowMs,
        onOpen = onOpen,
        onRetry = viewModel::refresh,
        onOpenConnect = onOpenConnect,
        modifier = modifier,
        notificationPrompt = notificationPrompt,
    )
}

/**
 * 実行中の学習の欄の中身. 見出し, 読めなかったときのカード, 1 件ずつのカードの順に並べる.
 *
 * 実行中の学習が無ければ「実行中の学習はありません」を表示する. 最後に読めた一覧を表示している間は ([Loadable.snapshot]),
 * 帯を添え, カードをタップできなくする (曲線は保存しないため).
 *
 * @param state 実行中の学習を読む状態
 * @param failed ジョブの一覧を読めなかった問題の数
 * @param truncated 一覧が 50 件で打ち切られているか. 真ならカードの下に案内を表示する
 * @param nowMs 今の時刻 (端末が起きてからのミリ秒). 動いているジョブの経過時間を [Loadable.loadedAtMs] から数える
 * @param onOpen カードをタップしたとき
 * @param onRetry 再読み込みするとき
 * @param notificationPrompt 通知の案内. 動いている学習のカードがあるときだけ, カードの下に置く
 *   (通知が役に立つ場面で求め, 学習が無いときや最後に読めた一覧を表示している間は出さないため)
 */
@Composable
fun RunningJobsContent(
    state: Loadable<List<RunningJob>>,
    failed: Int,
    nowMs: Long,
    onOpen: (RunningJob) -> Unit,
    onRetry: () -> Unit,
    onOpenConnect: () -> Unit,
    modifier: Modifier = Modifier,
    truncated: Boolean = false,
    notificationPrompt: @Composable () -> Unit = {},
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text = stringResource(R.string.running_title),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.semantics { heading() },
        )
        val value = state.value
        val snapshot = state.snapshot
        val showingSnapshot = value == null && snapshot != null
        // ML-Studio に接続できないときは, エラーのカードと帯を 1 つの帯にまとめる (LoadableColumn と同じ)
        val offline = state.problem?.isNetworkError == true
        val snapshotNote = stringResource(R.string.running_snapshot_note)
        if (offline) {
            OfflineBanner(
                onRetry = onRetry,
                savedAt = snapshot?.savedAt?.takeIf { showingSnapshot },
                note = snapshotNote.takeIf { showingSnapshot },
                // 実行中の学習の欄は学習のタブにあるので, 帯の文を「進捗」にそろえる
                subject = SnapshotSubject.Progress,
            )
        } else {
            state.problem?.let { ProblemPanel(problem = it, onRetry = onRetry, onOpenConnect = onOpenConnect) }
        }
        when {
            value != null -> {
                if (failed > 0) {
                    Text(
                        text = stringResource(R.string.running_failed, failed),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                RunningJobCards(value, state.loadedAtMs, nowMs, onOpen)
                if (value.isNotEmpty()) notificationPrompt()
                if (truncated) {
                    Text(
                        text = stringResource(R.string.running_truncated),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            snapshot != null -> {
                if (!offline) SnapshotBanner(snapshot.savedAt, note = snapshotNote, subject = SnapshotSubject.Progress)
                CompositionLocalProvider(LocalShowingSnapshot provides true) {
                    RunningJobCards(snapshot.value, null, nowMs, onOpen)
                }
            }
            else -> {
                // 読み込み中を読み上げで伝える. 常に在る入れ物に liveRegion を付ける
                Column(modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                    if (state.loading) Text(stringResource(R.string.common_loading))
                }
            }
        }
    }
}

/** 実行中の学習のカードの並び. 無ければ「実行中の学習はありません」. */
@Composable
private fun RunningJobCards(
    items: List<RunningJob>,
    loadedAtMs: Long?,
    nowMs: Long,
    onOpen: (RunningJob) -> Unit,
) {
    if (items.isEmpty()) {
        Text(stringResource(R.string.running_empty))
        return
    }
    if (!LocalShowingSnapshot.current) {
        Text(
            // 件数で数える学習には曲線が無いので, 混じっているときは「曲線を表示します」と言い切らない
            text = stringResource(if (items.any { it.job.countsItems }) R.string.running_hint_items else R.string.running_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    items.forEach { running ->
        key(running.job.job) {
            RunningJobCard(running, loadedAtMs, nowMs, onClick = { onOpen(running) })
        }
    }
}

/**
 * 実行中の学習 1 件のカード. 問題の名前, 状態, 進み具合 (エポックか終えた件数) と進捗バー, 経過時間を表示する. 語と部品は学習のジョブのカードと同じ.
 * 上の部分 (問題の名前から進み具合まで) をタップできる欄 (`clickable`) にする. 「選択中」の状態を持たないので, `selectable` でなく `clickable` を使う. 経過時間は毎分変わるので, タップできる欄の外に置く.
 */
@Composable
private fun RunningJobCard(running: RunningJob, loadedAtMs: Long?, nowMs: Long, onClick: () -> Unit) {
    val showingSnapshot = LocalShowingSnapshot.current
    val job: TrainingJob = running.job
    val openLabel = stringResource(if (job.countsItems) R.string.running_open_problem else R.string.running_open_curve)
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(bottom = 8.dp)) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = !showingSnapshot, onClickLabel = openLabel, role = Role.Button, onClick = onClick)
                    .padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // 同じ部品にまとめた中に contentDescription を持つ要素が 1 つでもあると, TalkBack は子の Text を読み上げない.
                // 経過時間の行が contentDescription を持つので, 問題の名前と状態にも contentDescription を付ける
                val stateName = jobStateName(job).let { stringResource(it.id, *it.args.toTypedArray()) }
                Row {
                    Text(
                        text = running.problemName,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f).semantics { contentDescription = running.problemName },
                    )
                    Text(
                        text = stateName,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.semantics { contentDescription = stateName },
                    )
                }
                TrainingWarningRow(job.trainingWarning)
                // 全ての問題の学習を並べるので, 段の並びを持たない. 段は順の無い呼び名 (「「傘」の段」) で出す
                job.part?.let { InfoRow(R.string.training_part, partTitleMessage(emptyList(), it)) }
                progressRow(job)?.let { InfoRow(it.label, it.value) }
                val fraction = progressFraction(job)
                val progressText = progressBarMessage(fraction)
                if (fraction != null && progressText != null) {
                    val described = stringResource(progressText.id, *progressText.args.toTypedArray())
                    LinearProgressIndicator(
                        progress = { fraction },
                        modifier = Modifier.fillMaxWidth().semantics { stateDescription = described },
                    )
                }
            }
            val elapsed = if (showingSnapshot || loadedAtMs == null) {
                job.elapsedSec
            } else {
                liveElapsedSec(job.elapsedSec, loadedAtMs, nowMs)
            }
            Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                InfoRow(R.string.training_elapsed, elapsedMessage(elapsed))
            }
        }
    }
}

/** Android Studio で見た目を確認するためのプレビュー. アプリには表示されない. */
@Preview(showBackground = true)
@Composable
private fun RunningJobsContentPreview() {
    val items = listOf(
        RunningJob("p1", "解約の引き止め", TrainingJob("j1", "running", stateName = "実行中", epoch = EpochProgress(3.0, 20.0), elapsedSec = 125.0)),
        RunningJob("p2", "図形の仕分け", TrainingJob("j2", "finishing", stateName = "終了処理中", epoch = EpochProgress(10.0, 10.0), elapsedSec = 900.0)),
    )
    MLMobileTheme {
        RunningJobsContent(Loadable(value = items), failed = 0, nowMs = 0L, onOpen = {}, onRetry = {}, onOpenConnect = {})
    }
}
