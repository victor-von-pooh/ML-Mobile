package io.github.victor_von_pooh.mlmobile.ui.training

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.data.Curve
import io.github.victor_von_pooh.mlmobile.data.CurveSeries
import io.github.victor_von_pooh.mlmobile.data.EpochProgress
import io.github.victor_von_pooh.mlmobile.data.TrainingJob
import io.github.victor_von_pooh.mlmobile.ui.common.InfoRow
import io.github.victor_von_pooh.mlmobile.ui.common.Loadable
import io.github.victor_von_pooh.mlmobile.ui.common.LocalShowingSnapshot
import io.github.victor_von_pooh.mlmobile.ui.common.LoadableColumn
import io.github.victor_von_pooh.mlmobile.ui.common.Message
import io.github.victor_von_pooh.mlmobile.ui.common.ProblemPanel
import io.github.victor_von_pooh.mlmobile.ui.common.formatTime
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * 学習の進み具合の画面 (下のタブ「学習」). ViewModel から様子を読み, 描くのは [TrainingContent] に任せる.
 *
 * 画面が見えるたび (初めて開いたとき, 他のタブから戻ったとき, アプリが前に戻ったとき) に読み直す
 * (Mac で進んだ学習を, 引かずに見られるようにするため). 曲線を見せているジョブがあれば, その曲線も同時に読み直す.
 *
 * @param viewModel ジョブの一覧を読んで, 止める操作を受ける ViewModel
 * @param problemName 選んだ問題の名前
 * @param curveViewModelFactory ジョブ (識別子) の曲線の ViewModel の作り方. 画面のテストでは決まった曲線を返す物を渡す
 * @param onOpenConnect ML-Studio との接続の画面を開くとき
 * @param sideBySide ジョブの一覧と曲線を左右に並べるか (広い画面)
 */
@Composable
fun TrainingScreen(
    viewModel: TrainingViewModel,
    problemName: String,
    curveViewModelFactory: (String) -> ViewModelProvider.Factory,
    onOpenConnect: () -> Unit,
    modifier: Modifier = Modifier,
    sideBySide: Boolean = false,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val selectedJob by viewModel.selectedJob.collectAsStateWithLifecycle()
    val stop by viewModel.stop.collectAsStateWithLifecycle()

    // 曲線の ViewModel は, 曲線を見せているジョブごとに作る (key が違えば別の物になる). 選んでいなければ作らない.
    // viewModel() を if の中で呼んでもよい (Compose は呼ぶ位置ごとに覚えるため)
    val curveViewModel: CurveViewModel? = selectedJob?.let { job ->
        viewModel(key = "curve-$job", factory = curveViewModelFactory(job))
    }
    val curveState by (curveViewModel?.state ?: EMPTY_CURVE).collectAsStateWithLifecycle()
    // ジョブを選んだとき (と選び直したとき) にその曲線を読む
    LaunchedEffect(curveViewModel) { curveViewModel?.refresh() }

    // 一覧と曲線を一緒に読み直す
    val refreshAll: () -> Unit = {
        viewModel.refresh()
        curveViewModel?.refresh()
    }
    // ON_RESUME は画面が前に出て操作できるようになったとき. 他のタブから戻ったときにも起きる
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refreshAll() }

    TrainingContent(
        state = state,
        problemName = problemName,
        selectedJob = selectedJob,
        curve = curveState,
        stop = stop,
        onRefresh = refreshAll,
        onRefreshCurve = { curveViewModel?.refresh() },
        onSelect = viewModel::toggleSelect,
        onStop = viewModel::stop,
        onDismissStopProblem = viewModel::dismissStopProblem,
        onOpenConnect = onOpenConnect,
        modifier = modifier,
        sideBySide = sideBySide,
    )
}

/**
 * 学習の進み具合の画面の中身. 見出し, 問題の名前, 読めなかったときの札, ジョブの札, 選んだジョブの曲線の順に並べる.
 *
 * 学習を止める操作は, 「学習を止める」を押すと確認の窓を出し, 窓の「止める」を押したときだけ [onStop] を呼ぶ
 * (押し間違いを戻せるようにするため).
 *
 * 最後に読めた一覧を出している間 ([LocalShowingSnapshot]) は, 「学習を止める」を出さず (今の様子が分からないまま
 * 止める頼みを送らないため), 曲線も出さない (曲線は保存しないため. 2 列のときの右の欄も空にする). 札は押せず「選択中」も出さない.
 *
 * @param state ジョブの一覧を読む様子
 * @param problemName 選んだ問題の名前
 * @param selectedJob 曲線を見せているジョブの識別子. 無ければ null
 * @param curve 選んだジョブの曲線を読む様子
 * @param stop 止める操作の様子
 * @param onRefresh 一覧を読み直すとき
 * @param onRefreshCurve 曲線を読み直すとき
 * @param onSelect ジョブの札を押したとき
 * @param onStop 確認の窓で「止める」を押したとき
 * @param onDismissStopProblem 止める操作の失敗の表示を閉じるとき
 * @param onOpenConnect ML-Studio との接続の画面を開くとき
 * @param sideBySide ジョブの札を左の欄に, 選んだジョブの曲線を右の欄に並べるか. 並べないときは曲線を札の下に出す
 */
@Composable
fun TrainingContent(
    state: Loadable<List<TrainingJob>>,
    problemName: String,
    selectedJob: String?,
    curve: Loadable<Curve>,
    stop: StopState,
    onRefresh: () -> Unit,
    onRefreshCurve: () -> Unit,
    onSelect: (String) -> Unit,
    onStop: (String) -> Unit,
    onDismissStopProblem: () -> Unit,
    onOpenConnect: () -> Unit,
    modifier: Modifier = Modifier,
    sideBySide: Boolean = false,
) {
    // 確認の窓を出しているジョブの識別子. 画面を回しても窓を残すため rememberSaveable に置く
    var confirmJob by rememberSaveable { mutableStateOf<String?>(null) }
    // 曲線の見え方 (拡大, 隠した系列, 値の表示). 縦向きと横向きで曲線を置く場所が違うので, 置き場所より上で覚える.
    // ここに置かないと, 向きを替えたときに見え方が初めに戻る. ジョブを替えたときは初めに戻す
    var curveView by rememberSaveable(selectedJob, stateSaver = CurveView.Saver) { mutableStateOf(CurveView()) }

    // 札の欄 (見出しから札まで). 並べないときは, 選んだジョブの曲線も札の下に続ける
    val jobsColumn: @Composable (Modifier) -> Unit = { columnModifier ->
        LoadableColumn(
            title = stringResource(R.string.training_title),
            state = state,
            onRefresh = onRefresh,
            onOpenConnect = onOpenConnect,
            modifier = columnModifier,
            snapshotNote = stringResource(R.string.training_snapshot_note),
            header = {
                Text(
                    text = stringResource(R.string.main_selected_problem, problemName),
                    style = MaterialTheme.typography.bodyLarge,
                )
            },
        ) { jobs ->
            stop.problem?.let { problem ->
                ProblemPanel(
                    problem = problem,
                    message = stopProblemMessage(problem),
                    onRetry = {
                        onDismissStopProblem()
                        onRefresh()
                    },
                    onOpenConnect = onOpenConnect,
                )
            }
            val showingSnapshot = LocalShowingSnapshot.current
            if (jobs.isEmpty()) {
                Text(stringResource(R.string.training_empty))
            } else {
                if (!showingSnapshot) {
                    Text(
                        text = stringResource(R.string.training_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                // ジョブの数は多くないので, LazyColumn でなく並びのまま全てを描く (問題の一覧と同じ理由)
                jobs.forEach { job ->
                    JobCard(
                        job = job,
                        selected = job.job == selectedJob,
                        stopping = stop.stopping == job.job,
                        stopRequested = stop.requestedJob == job.job,
                        onClick = { onSelect(job.job) },
                        onStop = { confirmJob = job.job },
                    )
                }
                if (!showingSnapshot && !sideBySide && selectedJob != null && jobs.any { it.job == selectedJob }) {
                    CurveSection(
                        view = curveView,
                        onViewChange = { change -> curveView = change(curveView) },
                        state = curve,
                        totalEpochs = jobs.firstOrNull { it.job == selectedJob }?.epoch?.total,
                        onRefresh = onRefreshCurve,
                        onOpenConnect = onOpenConnect,
                    )
                }
            }
        }
    }

    if (sideBySide) {
        // 広い画面では左に札, 右に曲線を置く. 左右は別々に流せ, 札を選ぶ前も左右の幅を変えない
        // (選んだ途端に札の置き場所が動かないため). 読み上げは左から右の順 (札を選んでから曲線へ進む)
        Row(modifier = modifier.fillMaxSize()) {
            Box(modifier = Modifier.weight(1f).fillMaxHeight().semantics { isTraversalGroup = true; traversalIndex = 0f }) {
                jobsColumn(Modifier)
            }
            VerticalDivider()
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .semantics { isTraversalGroup = true; traversalIndex = 1f }
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
            ) {
                val jobs = state.value.orEmpty()
                if (selectedJob != null && jobs.any { it.job == selectedJob }) {
                    CurveSection(
                        view = curveView,
                        onViewChange = { change -> curveView = change(curveView) },
                        state = curve,
                        totalEpochs = jobs.firstOrNull { it.job == selectedJob }?.epoch?.total,
                        onRefresh = onRefreshCurve,
                        onOpenConnect = onOpenConnect,
                    )
                } else if (jobs.isNotEmpty()) {
                    // 札が 1 つも無いときは案内を出さない (選ぶ札が無いため)
                    Text(stringResource(R.string.training_pick_curve), style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    } else {
        jobsColumn(modifier)
    }

    confirmJob?.let { job ->
        // AlertDialog は確認の窓. 窓の外を押したり「戻る」を押したりしたら onDismissRequest が呼ばれる
        AlertDialog(
            onDismissRequest = { confirmJob = null },
            title = { Text(stringResource(R.string.training_stop_confirm_title)) },
            text = { Text(stringResource(R.string.training_stop_confirm_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmJob = null
                        onStop(job)
                    },
                ) { Text(stringResource(R.string.training_stop_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmJob = null }) { Text(stringResource(R.string.common_dismiss)) }
            },
        )
    }
}

/**
 * ジョブ 1 つの札. 状態, エポックと進みの棒, 開始の時刻を出し, 動いているジョブには経過時間と残り時間を,
 * 終わったジョブには終わった時刻と掛かった時間を出す. 札の上の部分を押すと曲線を見せる.
 * 実行中のジョブには「学習を止める」を出す.
 *
 * 札全体を押せる物にすると, 中の止めるボタンと押す所が重なるので, 上の部分だけを押せる物 (`selectable`) にする.
 * `selectable` は選んだ印 (読み上げの「選択済み」) も付ける.
 *
 * @param stopping このジョブに止める頼みを送っている途中か
 * @param stopRequested このジョブに止める頼みが通ったか
 */
@Composable
private fun JobCard(
    job: TrainingJob,
    selected: Boolean,
    stopping: Boolean,
    stopRequested: Boolean,
    onClick: () -> Unit,
    onStop: () -> Unit,
) {
    // 控えを出している間は, 札を押せず, 止める操作も出さない
    val showingSnapshot = LocalShowingSnapshot.current
    Card(
        modifier = Modifier.fillMaxWidth(),
        // 選んだ札は枠を太くして見て分かるようにする (色だけに頼らず「選択中」の文も出す)
        border = if (selected && !showingSnapshot) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
    ) {
        Column(modifier = Modifier.padding(bottom = 8.dp)) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .selectable(selected = selected, enabled = !showingSnapshot, role = Role.Button, onClick = onClick)
                    .padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row {
                    Text(
                        text = stringResource(jobStateName(job.jobState)),
                        style = MaterialTheme.typography.titleMedium,
                        // 状態が変わったこと (実行中から完了など) を読み上げで知らせる.
                        // 札の他の欄 (エポックなど) は変わるたびに読み上げない
                        modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                    )
                    if (selected && !showingSnapshot) {
                        Text(
                            text = stringResource(R.string.training_selected),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                InfoRow(R.string.training_epoch, epochMessage(job.epoch))
                // 進みの棒. 全体のエポック数が分かるときだけ出す. 数は上の行が読むので, 棒は進みの文だけを読む
                val fraction = epochFraction(job.epoch)
                val progressText = epochProgressMessage(job.epoch)
                if (fraction != null && progressText != null) {
                    val described = stringResource(progressText.id, *progressText.args.toTypedArray())
                    LinearProgressIndicator(
                        progress = { fraction },
                        modifier = Modifier.fillMaxWidth().semantics { stateDescription = described },
                    )
                }
                val started = formatTime(job.startedAt)
                InfoRow(
                    R.string.training_started,
                    if (started != null) Message(R.string.training_time, listOf(started)) else Message(R.string.value_none),
                )
                if (job.isFinished) {
                    val finished = formatTime(job.finishedAt)
                    InfoRow(
                        R.string.training_finished,
                        if (finished != null) Message(R.string.training_time, listOf(finished)) else Message(R.string.value_none),
                    )
                    InfoRow(R.string.training_taken, durationMessage(takenSec(job)))
                } else {
                    // 経過時間は 1 分ごとに進める. 最後に読めた一覧を出している間は, 読めた時点の値のまま止める
                    val loadedAt = remember(job.elapsedSec, showingSnapshot) { System.currentTimeMillis() }
                    val now by produceState(loadedAt, showingSnapshot, loadedAt) {
                        value = System.currentTimeMillis()
                        while (!showingSnapshot) {
                            delay(ELAPSED_TICK_MS)
                            value = System.currentTimeMillis()
                        }
                    }
                    val elapsed = if (showingSnapshot) job.elapsedSec else liveElapsedSec(job.elapsedSec, loadedAt, now)
                    InfoRow(R.string.training_elapsed, elapsedMessage(elapsed))
                    InfoRow(R.string.training_remaining, durationMessage(job.remainingSec))
                }
            }
            if (job.canStop && !showingSnapshot) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = onStop,
                        // 頼みを送っている間と, 頼みが通った後は押せなくする (重ねて送らないため)
                        enabled = !stopping && !stopRequested,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(if (stopping) R.string.training_stopping else R.string.training_stop))
                    }
                    // 頼みが通ったことを読み上げで知らせる. 後から出る文でなく, 常に在る入れ物に liveRegion を付ける
                    Column(modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                        if (stopRequested) {
                            Text(
                                text = stringResource(R.string.training_stop_requested),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 選んだジョブの損失の曲線の区画. 見出し, 読めなかったときの札, グラフの順に並べる.
 * 初めて読む間は「読んでいます…」を出し, 読み直す間は前のグラフを残す.
 *
 * @param view 曲線の見え方
 * @param onViewChange 見え方を変えるとき
 */
@Composable
private fun CurveSection(
    view: CurveView,
    onViewChange: ((CurveView) -> CurveView) -> Unit,
    state: Loadable<Curve>,
    totalEpochs: Double?,
    onRefresh: () -> Unit,
    onOpenConnect: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text = stringResource(R.string.curve_title),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.semantics { heading() },
        )
        state.problem?.let { ProblemPanel(problem = it, onRetry = onRefresh, onOpenConnect = onOpenConnect) }
        val curve = state.value
        if (curve != null) {
            CurveChart(curve, view = view, onViewChange = onViewChange, totalEpochs = totalEpochs)
        } else {
            Column(modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                if (state.loading) Text(stringResource(R.string.common_loading))
            }
        }
    }
}

/** 動いているジョブの経過時間を進める間隔 (ミリ秒). 経過時間は分の単位で出すので 1 分. */
private const val ELAPSED_TICK_MS = 60_000L

/** 曲線を見せるジョブを選んでいないときに, 曲線の様子として読む空の流れ. */
private val EMPTY_CURVE = MutableStateFlow(Loadable<Curve>())

/** Android Studio で見た目を確かめるための下書き. アプリには出ない. */
@Preview(showBackground = true)
@Composable
private fun TrainingContentPreview() {
    val jobs = listOf(
        TrainingJob(
            job = "job-2", state = "running", startedAt = "2026-11-30T21:05:00+09:00",
            epoch = EpochProgress(3.0, 20.0), elapsedSec = 125.0, remainingSec = 700.0,
        ),
        TrainingJob(job = "job-1", state = "completed", epoch = EpochProgress(10.0, 10.0), elapsedSec = 600.0),
    )
    val curve = Curve(
        series = listOf(
            CurveSeries("train/loss", listOf(listOf(1.0, 0.9), listOf(2.0, 0.6), listOf(3.0, 0.45))),
            CurveSeries("valid/loss", listOf(listOf(1.0, 0.8), listOf(2.0, 0.65), listOf(3.0, 0.55))),
        ),
    )
    MLMobileTheme {
        TrainingContent(
            state = Loadable(value = jobs),
            problemName = "解約の引き止め",
            selectedJob = "job-2",
            curve = Loadable(value = curve),
            stop = StopState(),
            onRefresh = {}, onRefreshCurve = {}, onSelect = {}, onStop = {}, onDismissStopProblem = {}, onOpenConnect = {},
        )
    }
}
