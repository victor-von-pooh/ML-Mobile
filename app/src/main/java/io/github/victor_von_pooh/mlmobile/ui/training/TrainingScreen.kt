package io.github.victor_von_pooh.mlmobile.ui.training

import io.github.victor_von_pooh.mlmobile.ui.common.LocalScreenNames
import android.os.SystemClock
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.ProgressIndicatorDefaults
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import io.github.victor_von_pooh.mlmobile.data.JobState
import io.github.victor_von_pooh.mlmobile.ui.common.DangerOutlinedButton
import io.github.victor_von_pooh.mlmobile.ui.common.DangerTextButton
import io.github.victor_von_pooh.mlmobile.ui.common.LocalProblemParts
import io.github.victor_von_pooh.mlmobile.ui.common.StatusChip
import io.github.victor_von_pooh.mlmobile.ui.common.partTitleMessage
import io.github.victor_von_pooh.mlmobile.ui.common.statusColor
import io.github.victor_von_pooh.mlmobile.ui.common.statusMeaning
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.runtime.State
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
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
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.data.Curve
import io.github.victor_von_pooh.mlmobile.data.CurveSeries
import io.github.victor_von_pooh.mlmobile.data.EpochProgress
import io.github.victor_von_pooh.mlmobile.data.RunningJob
import io.github.victor_von_pooh.mlmobile.data.TrainingJob
import io.github.victor_von_pooh.mlmobile.data.isRunningNow
import io.github.victor_von_pooh.mlmobile.ui.common.InfoRow
import io.github.victor_von_pooh.mlmobile.ui.common.Loadable
import io.github.victor_von_pooh.mlmobile.ui.common.LocalShowingSnapshot
import io.github.victor_von_pooh.mlmobile.ui.common.LoadableColumn
import io.github.victor_von_pooh.mlmobile.ui.common.Message
import io.github.victor_von_pooh.mlmobile.ui.common.ProblemPanel
import io.github.victor_von_pooh.mlmobile.ui.common.SnapshotSubject
import io.github.victor_von_pooh.mlmobile.ui.common.formatTime
import io.github.victor_von_pooh.mlmobile.ui.common.resolve
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * 学習の進捗の画面 (下のタブ「学習」). ViewModel から状態を読み, 描くのは [TrainingContent] に任せる.
 *
 * 画面が見えるたび (初めて開いたとき, 他のタブから戻ったとき, アプリが前に戻ったとき) に再読み込みする
 * (Mac で進んだ学習を, スワイプしなくても見られるようにするため). 曲線を見せているジョブがあれば, その曲線も同時に再読み込みする.
 *
 * @param viewModel ジョブの一覧を読んで, 止める操作を受ける ViewModel
 * @param problemName 選んだ問題の名前
 * @param curveViewModelFactory ジョブ (識別子) の曲線の ViewModel の作り方. 画面のテストでは決まった曲線を返すものを渡す
 * @param onOpenConnect ML-Studio との接続の画面を開くとき
 * @param sideBySide ジョブの一覧と曲線を左右に並べるか (広い画面)
 * @param runningJobs 全ての問題の実行中の学習を読む ViewModel. あれば, タブの頭に「実行中の学習」の欄を表示し,
 *   一覧と一緒に再読み込みする. 無ければ欄を表示しない
 * @param onOpenRunning 「実行中の学習」の 1 件をタップしたとき
 * @param clock 経過時間を進める時計 (ミリ秒). [TrainingViewModel] と同じ時計を渡す. 画面のテストでは, 時刻を自由に進められる時計を渡す
 * @param autoRefreshMs 動いている学習がある間に自動で再読み込みする間隔 (ミリ秒). いつ動かすかは [needsAutoRefresh] で決める. null なら自動で再読み込みしない
 *   (読み込みの回数を数えて, 経過時間が時計だけで進むことを確認する画面のテストで使う)
 */
@Composable
fun TrainingScreen(
    viewModel: TrainingViewModel,
    problemName: String,
    curveViewModelFactory: (String) -> ViewModelProvider.Factory,
    onOpenConnect: () -> Unit,
    modifier: Modifier = Modifier,
    sideBySide: Boolean = false,
    runningJobs: RunningJobsViewModel? = null,
    onOpenRunning: (RunningJob) -> Unit = {},
    clock: () -> Long = SystemClock::elapsedRealtime,
    autoRefreshMs: Long? = AUTO_REFRESH_MS,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val selectedJob by viewModel.selectedJob.collectAsStateWithLifecycle()
    val stop by viewModel.stop.collectAsStateWithLifecycle()
    val rerun by viewModel.rerun.collectAsStateWithLifecycle()
    // 止める要求とやり直しの要求の応答を受け取ったら, 実行中の学習の欄も再読み込みする (ジョブの一覧は ViewModel が再読み込みする).
    // 欄のカードの増減を, 次の再読み込みを待たずに反映するため
    LaunchedEffect(stop.requestedJob, stop.problem, rerun.startedFrom, rerun.problem) {
        if (stop.requestedJob != null || stop.problem != null || rerun.startedFrom != null || rerun.problem != null) {
            runningJobs?.refresh()
        }
    }
    val resultJob by viewModel.resultJob.collectAsStateWithLifecycle()

    // 曲線の ViewModel は曲線を見せているジョブごとに作る (key が違えば別のものになる). 選んでいなければ作らない.
    // viewModel() を if の中で呼んでもよい (Compose は呼ぶ位置ごとに状態を保持するため)
    val curveViewModel: CurveViewModel? = selectedJob?.let { job ->
        viewModel(key = "curve-$job", factory = curveViewModelFactory(job))
    }
    val curveState by (curveViewModel?.state ?: EMPTY_CURVE).collectAsStateWithLifecycle()
    // ジョブを選んだとき (と選び直したとき) にその曲線を読む
    LaunchedEffect(curveViewModel) { curveViewModel?.refresh() }

    // 比べる相手のジョブ. 回転では残し, 別のジョブを開くか, 問題を替えて ViewModel が変わったら外す
    var compareJob by rememberSaveable(viewModel, selectedJob) { mutableStateOf<String?>(null) }
    val compareViewModel: CurveViewModel? = compareJob?.let { job ->
        viewModel(key = "curve-$job", factory = curveViewModelFactory(job))
    }
    val compareState by (compareViewModel?.state ?: EMPTY_CURVE).collectAsStateWithLifecycle()
    LaunchedEffect(compareViewModel) { compareViewModel?.refresh() }
    // 曲線を開いていないのに相手だけが戻ったとき (プロセスが終わった後など) は外す
    LaunchedEffect(selectedJob, compareJob) { if (selectedJob == null && compareJob != null) compareJob = null }

    // 一覧と曲線を一緒に再読み込みする
    val refreshAll: () -> Unit = {
        viewModel.refresh()
        curveViewModel?.refresh()
        compareViewModel?.refresh()
        runningJobs?.refresh()
    }
    // ON_RESUME は画面が前に出て操作できるようになったとき. 他のタブから戻ったときにも起きる
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refreshAll() }

    // 動いている学習がある間は, 画面が見えている間だけ決まった間隔で再読み込みする (Mac で学習が終わったら, スワイプせずにカードを変えるため)
    val runningState by (runningJobs?.state ?: EMPTY_RUNNING).collectAsStateWithLifecycle()
    AutoRefreshEffect(
        active = needsAutoRefresh(state, runningJobs?.let { runningState }),
        intervalMs = autoRefreshMs,
    ) {
        viewModel.refresh()
        runningJobs?.refresh()
        // 曲線は表示しているジョブが動いているときだけ読む (終わった学習の曲線は変わらず, 点が多いため). 件数で数える学習には曲線が無い
        if (state.value?.find { it.job == selectedJob }?.let { it.isRunningNow && !it.countsItems } == true) curveViewModel?.refresh()
    }
    // 曲線を表示しているジョブが終わったら, 曲線をもう 1 回だけ読み直す (終わる直前に読んだ曲線には, 最後の点が無いことがあるため).
    // 一覧に無いときは null にし, 前の値を残す (読み込みの失敗などで「終わった」と取り違えないため)
    val selectedRunning = state.value?.find { it.job == selectedJob }?.isRunningNow
    val wasRunning = remember(selectedJob) { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(selectedJob, selectedRunning) {
        if (wasRunning.value == true && selectedRunning == false) curveViewModel?.refreshAgain()
        if (selectedRunning != null) wasRunning.value = selectedRunning
    }

    // 動いているジョブの経過時間を進める時計. 画面で 1 つだけ持つ
    val nowMs by rememberElapsedClock(state.value, state.loadedAtMs, clock)

    TrainingContent(
        state = state,
        problemName = problemName,
        selectedJob = selectedJob,
        resultJob = resultJob,
        nowMs = nowMs,
        curve = curveState,
        stop = stop,
        onRefresh = refreshAll,
        onRefreshCurve = {
            curveViewModel?.refresh()
            compareViewModel?.refresh()
        },
        compareJob = compareJob,
        compareCurve = compareState,
        onCompare = { compareJob = it },
        onRefreshCompare = { compareViewModel?.refresh() },
        onSelect = viewModel::toggleSelect,
        onStop = viewModel::stop,
        onDismissStopProblem = viewModel::dismissStopProblem,
        rerun = rerun,
        onRerun = viewModel::rerun,
        onDismissRerunProblem = viewModel::dismissRerunProblem,
        onOpenConnect = onOpenConnect,
        modifier = modifier,
        sideBySide = sideBySide,
        runningSection = runningJobs?.let { running ->
            { RunningJobsSection(viewModel = running, onOpen = onOpenRunning, onOpenConnect = onOpenConnect) }
        },
    )
}

/**
 * 学習の進み具合の画面の中身. 見出し, 問題の名前, 読めなかったときのカード, ジョブのカード, 選んだジョブの曲線の順に並べる.
 *
 * 学習を止める操作は「学習を止める」をタップすると確認ダイアログを表示し, ダイアログの「止める」をタップしたときだけ
 * [onStop] を呼ぶ (誤タップで学習を止めないため). 同じ設定でやり直す操作も, 確認ダイアログの「やり直す」を
 * タップしたときだけ [onRerun] を呼ぶ (誤タップで学習を開始しないため).
 *
 * 最後に読めた一覧を表示している間 ([LocalShowingSnapshot]) は, 「学習を止める」と「同じ設定でやり直す」を表示せず
 * (今の状態が分からないまま要求を送らないため), 曲線も表示しない (曲線は保存しないため. 2 列のときの右の欄も空にする).
 * カードはタップできず, 「選択中」も表示しない.
 *
 * @param state ジョブの一覧を読む状態
 * @param problemName 選んだ問題の名前
 * @param selectedJob 曲線を見せているジョブの識別子. 無ければ null
 * @param curve 選んだジョブの曲線を読む状態
 * @param stop 止める操作の状態
 * @param nowMs 今の時刻 (端末が起きてからのミリ秒). 動いているジョブの経過時間を, 読み込んだ時刻 ([Loadable.loadedAtMs]) から数える.
 *   画面のテストでは決めた値を渡す
 * @param onRefresh 一覧を再読み込みするとき
 * @param onRefreshCurve 曲線を再読み込みするとき
 * @param compareJob 曲線を重ねて比べる相手のジョブの識別子. 比べていなければ null
 * @param compareCurve 比べる相手の曲線を読む状態
 * @param onCompare 比べる相手を選ぶとき (識別子), やめるとき (null)
 * @param onRefreshCompare 比べる相手の曲線を再読み込みするとき
 * @param onSelect ジョブのカードをタップしたとき
 * @param onStop 確認のダイアログで「止める」をタップしたとき
 * @param onDismissStopProblem 止める操作の失敗の表示を閉じるとき
 * @param rerun 同じ設定でやり直す操作の状態
 * @param onRerun 確認ダイアログで「やり直す」をタップしたとき (元のジョブの識別子)
 * @param onDismissRerunProblem やり直しの失敗の表示を閉じるとき
 * @param onOpenConnect ML-Studio との接続の画面を開くとき
 * @param sideBySide ジョブのカードを左の欄に, 選んだジョブの曲線を右の欄に並べるか. 並べないときは曲線をカードの下に表示する
 * @param runningSection 見出しの下 (選んだ問題の名前の上) に表示する「実行中の学習」の欄. 無ければ表示しない
 * @param resultJob 結果の詳細から開いたジョブの識別子. 読めた一覧に無ければ, 理由を表示する. 結果の詳細から開いていなければ null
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
    nowMs: Long = 0L,
    compareJob: String? = null,
    compareCurve: Loadable<Curve> = Loadable(),
    onCompare: (String?) -> Unit = {},
    onRefreshCompare: () -> Unit = {},
    runningSection: (@Composable () -> Unit)? = null,
    rerun: RerunState = RerunState(),
    onRerun: (String) -> Unit = {},
    onDismissRerunProblem: () -> Unit = {},
    resultJob: String? = null,
) {
    // 確認のダイアログを表示しているジョブの識別子. 画面を回してもダイアログを残すため rememberSaveable に置く
    var confirmJob by rememberSaveable { mutableStateOf<String?>(null) }
    // やり直しの確認ダイアログを表示しているジョブの識別子. 止める確認ダイアログと同じく, 画面を回転しても残す
    var confirmRerunJob by rememberSaveable { mutableStateOf<String?>(null) }
    // 確認ダイアログを開いている間に, 最後に読めた一覧に替わるか, 対象のジョブが操作できなくなったら, ダイアログを閉じる
    // (今の状態が分からないまま要求を送らないため). 読めた一覧が無い間 (最後に読めた一覧の表示中か読み込み中) は,
    // どちらのダイアログも閉じる. 表示するかは描画の中でも決め, 替わった後に 1 フレームも残さない
    val liveJobs = state.value
    LaunchedEffect(liveJobs, confirmJob, confirmRerunJob) {
        if (confirmJob != null && liveJobs?.any { it.job == confirmJob && it.canStop } != true) confirmJob = null
        if (confirmRerunJob != null && liveJobs?.any { it.job == confirmRerunJob && it.canRerun } != true) {
            confirmRerunJob = null
        }
    }
    // 曲線の見え方 (拡大, 隠した系列, 値の表示). 縦向きと横向きで曲線を置く場所が違うので, 置き場所より上で保持する.
    // ここに置かないと, 向きを替えたときに見え方が初めに戻る. ジョブを替えたときは初めに戻す
    var curveView by rememberSaveable(selectedJob, stateSaver = CurveView.Saver) { mutableStateOf(CurveView()) }
    // 比べ始めたときと相手を替えたときは, 隠していた系列を全て表示する (系列の名前が変わり, 隠した状態が合わなくなるため)
    val onCompareChange: (String?) -> Unit = { job ->
        if (job != null) curveView = curveView.copy(hidden = emptySet())
        onCompare(job)
    }

    // 件数で数える学習には曲線が無いので, 選んでいても (通知や実行中の学習の欄から開いたとき) 曲線の区画を出さない
    val curveJob = state.value?.firstOrNull { it.job == selectedJob && !it.countsItems }

    // カードの欄 (見出しからカードまで). 並べないときは, 選んだジョブの曲線もカードの下に続ける
    val jobsColumn: @Composable (Modifier) -> Unit = { columnModifier ->
        LoadableColumn(
            // 題は上の帯に出す (MainTopBar). タブの頭に題の行を置かず, 中身を上に寄せるため
            title = null,
            state = state,
            onRefresh = onRefresh,
            onOpenConnect = onOpenConnect,
            modifier = columnModifier,
            snapshotNote = stringResource(R.string.training_snapshot_note),
            // 学習のタブで見ているのはジョブの進捗なので, 帯の文は「…の時点の進捗です」にする
            snapshotSubject = SnapshotSubject.Progress,
            header = {
                runningSection?.invoke()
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
            rerun.problem?.let { problem ->
                ProblemPanel(
                    problem = problem,
                    message = rerunProblemMessage(problem),
                    onRetry = {
                        onDismissRerunProblem()
                        onRefresh()
                    },
                    onOpenConnect = onOpenConnect,
                )
            }
            val showingSnapshot = LocalShowingSnapshot.current
            // 結果の元になった学習が一覧に無い (ジョブを消した, 別の Mac で学習したなど).
            // 最後に読めた一覧と, 再読み込みている間の古い一覧では判断しない
            if (!showingSnapshot && !state.loading && resultJob != null && jobs.none { it.job == resultJob }) {
                Text(
                    text = stringResource(R.string.training_result_job_missing),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            if (jobs.isEmpty()) {
                Text(stringResource(R.string.training_empty))
            } else {
                // ジョブの数は多くないので, LazyColumn でなく並びのまま全てを描く (問題の一覧と同じ理由)
                jobs.forEach { job ->
                    // key は新しいジョブが上に増えてもカードごとの状態 (確認のダイアログなど) を取り違えないため
                    key(job.job) {
                        JobCard(
                            job = job,
                            selected = job.job == selectedJob,
                            stopping = stop.stopping == job.job,
                            stopRequested = stop.requestedJob == job.job,
                            loadedAtMs = state.loadedAtMs,
                            nowMs = nowMs,
                            onClick = { onSelect(job.job) },
                            onStop = { confirmJob = job.job },
                            rerunning = rerun.rerunning == job.job,
                            // 送っている間は, どのジョブのやり直しもタップできなくする (学習を二重に開始しないため)
                            rerunBusy = rerun.rerunning != null,
                            rerunStarted = rerun.startedFrom == job.job,
                            onRerun = { confirmRerunJob = job.job },
                        )
                    }
                }
                if (!showingSnapshot && !sideBySide && curveJob != null) {
                    CurveSection(
                        view = curveView,
                        onViewChange = { change -> curveView = change(curveView) },
                        state = curve,
                        totalEpochs = curveJob.epoch?.total,
                        onRefresh = onRefreshCurve,
                        onOpenConnect = onOpenConnect,
                        jobs = jobs,
                        selectedJob = curveJob.job,
                        compareJob = compareJob,
                        compareState = compareCurve,
                        onCompare = onCompareChange,
                        onRefreshCompare = onRefreshCompare,
                    )
                }
            }
        }
    }

    if (sideBySide) {
        // 広い画面では左にカード, 右に曲線を置く. 左右は別々にスクロールでき, カードを選ぶ前も左右の幅を変えない
        // (選んだ途端にカードの置き場所が動かないため). 読み上げは左から右の順 (カードを選んでから曲線へ進む)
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
                if (curveJob != null) {
                    CurveSection(
                        view = curveView,
                        onViewChange = { change -> curveView = change(curveView) },
                        state = curve,
                        totalEpochs = curveJob.epoch?.total,
                        onRefresh = onRefreshCurve,
                        onOpenConnect = onOpenConnect,
                        jobs = jobs,
                        selectedJob = curveJob.job,
                        compareJob = compareJob,
                        compareState = compareCurve,
                        onCompare = onCompareChange,
                        onRefreshCompare = onRefreshCompare,
                    )
                } else if (jobs.any { !it.countsItems }) {
                    // 曲線のある学習のカードが 1 つも無いときは案内を表示しない (選ぶカードが無いため)
                    Text(stringResource(R.string.training_pick_curve), style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    } else {
        jobsColumn(modifier)
    }

    liveJobs?.firstOrNull { it.job == confirmJob && it.canStop }?.let { job ->
        // AlertDialog は確認のダイアログ. ダイアログの外をタップしたり「戻る」をタップしたりしたら onDismissRequest が呼ばれる
        AlertDialog(
            onDismissRequest = { confirmJob = null },
            title = { Text(stringResource(R.string.training_stop_confirm_title)) },
            text = {
                Text(
                    stringResource(
                        if (job.countsItems) R.string.training_stop_confirm_message_items else R.string.training_stop_confirm_message,
                    ),
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                )
            },
            confirmButton = {
                DangerTextButton(
                    text = stringResource(R.string.training_stop_confirm),
                    onClick = {
                        confirmJob = null
                        onStop(job.job)
                    },
                )
            },
            dismissButton = {
                TextButton(onClick = { confirmJob = null }) { Text(stringResource(R.string.common_dismiss)) }
            },
        )
    }

    confirmRerunJob?.takeIf { job -> liveJobs?.any { it.job == job && it.canRerun } == true }?.let { job ->
        AlertDialog(
            onDismissRequest = { confirmRerunJob = null },
            title = { Text(stringResource(R.string.training_rerun_confirm_title)) },
            text = {
                Text(
                    stringResource(R.string.training_rerun_confirm_message),
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmRerunJob = null
                        onRerun(job)
                    },
                ) { Text(stringResource(R.string.training_rerun_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmRerunJob = null }) { Text(stringResource(R.string.common_dismiss)) }
            },
        )
    }
}

/**
 * ジョブ 1 つのカード. 順調か, いつ終わるかが一目で分かるよう, 次の順に並べる.
 * 1. 頭の行: 状態のチップ (印, 色, 文字) と, 右に小さく開始時刻
 * 2. 進み具合の大きな数字 (エポックか終えた件数) と, 同じ行の右に残り時間 (終わったジョブは所要時間)
 * 3. 進捗バー (失敗と中断は状態の色) と, 補足の小さな 1 行 (動いているジョブは経過時間, 終わったジョブは終了時刻)
 * 4. 左下に「学習を止める」(小さな赤の枠のボタン), 右下に「loss の曲線 ›」
 *
 * カード全体をタップできるようにすると, 中の止めるボタンとタップする所が重なるので, 上の部分 (状態から補足の行まで) だけをタップできる欄 (`selectable`) にする.
 * `selectable` は選んだ状態 (読み上げの「選択済み」) も付ける. 右下の「loss の曲線 ›」も同じ操作で, 押せることを目で示す.
 * 件数で数える学習には開く曲線が無いので, 欄をタップできなくし, 「loss の曲線 ›」も出さない.
 *
 * @param stopping このジョブに止める要求を送っている途中か
 * @param stopRequested このジョブに止める要求が成功したか
 * @param rerunning このジョブのやり直しの要求を送っている途中か
 * @param rerunBusy いずれかのジョブで, やり直しの要求を送っている途中か (送っている間はボタンをタップできなくする)
 * @param rerunStarted このジョブのやり直しで新しい学習を開始できたか
 * @param loadedAtMs 一覧を読み込んだ時刻 ([nowMs] と同じ時計). 最後に読めた一覧を表示している間は null
 * @param nowMs 今の時刻
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun JobCard(
    job: TrainingJob,
    selected: Boolean,
    stopping: Boolean,
    stopRequested: Boolean,
    loadedAtMs: Long?,
    nowMs: Long,
    onClick: () -> Unit,
    onStop: () -> Unit,
    rerunning: Boolean = false,
    rerunBusy: Boolean = false,
    rerunStarted: Boolean = false,
    onRerun: () -> Unit = {},
) {
    // 一覧のキャッシュを表示している間は, カードをタップできず, 止める操作も表示しない
    val showingSnapshot = LocalShowingSnapshot.current
    val meaning = job.jobState.statusMeaning()
    Card(
        modifier = Modifier.fillMaxWidth(),
        // 選んだカードは枠を太くして見て分かるようにする (色だけに頼らず「選択中」の文も表示する)
        border = if (selected && !showingSnapshot) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
    ) {
        Column(modifier = Modifier.padding(bottom = 8.dp)) {
            // カードは 1 つのタップできる欄 (selectable). 状態の名前も中に入れ, 1 つにまとめて読む. 欄には liveRegion を付けない
            // (付けると, 中の文が変わるたびにカード全体が読み上げ直されるため)
            val stateName = jobStateName(job).let { stringResource(it.id, *it.args.toTypedArray()) }
            val cardModifier = if (job.countsItems) {
                // タップできなくても 1 つにまとめて読む. 通知などから開いたジョブには, 枠と同じく「選択済み」も付ける
                Modifier.semantics(mergeDescendants = true) { if (selected && !showingSnapshot) this.selected = true }
            } else {
                Modifier.selectable(selected = selected, enabled = !showingSnapshot, role = Role.Button, onClick = onClick)
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(cardModifier)
                    .padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val earlyStop = job.earlyStop
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // 状態のチップと「早期終了」「選択中」. 文字を大きくして幅に収まらないときは次の行へ回す
                    FlowRow(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        // 同じ欄 (まとめた部品) に contentDescription が 1 つでもあると, TalkBack は Text を読み上げない.
                        // そのため, 状態のチップにも contentDescription を付けて読み上げる. チップは欄の読み上げに含めるので, まとめない.
                        // 「選択中」の Text は付けない. selectable が「選択済み」を伝えるので, 読み上げなくてよい
                        StatusChip(
                            meaning = meaning,
                            text = stateName,
                            mergeSemantics = false,
                            modifier = Modifier.semantics { contentDescription = stateName },
                        )
                        // 早期終了で止まった学習は状態 (「完了」) の横に「早期終了」と出す. 途中で落ちたのではないと一目で分かるようにするため
                        if (earlyStop != null) {
                            val earlyLabel = stringResource(R.string.training_early_stop)
                            Text(
                                text = earlyLabel,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier
                                    .background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(8.dp))
                                    .padding(horizontal = 8.dp, vertical = 2.dp)
                                    .semantics { contentDescription = earlyLabel },
                            )
                        }
                        if (selected && !showingSnapshot) {
                            Text(
                                text = stringResource(R.string.training_selected),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    // 開始時刻は右に小さく出す (知りたいのは残り時間なので, 強さを下げる)
                    val started = formatTime(job.startedAt)
                    SmallValue(
                        label = R.string.training_started,
                        shown = stringResource(R.string.training_started_short, started ?: stringResource(R.string.value_none)),
                        value = started,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
                if (earlyStop != null) {
                    val context = LocalContext.current
                    val names = LocalScreenNames.current
                    val monitorLabel = earlyStop.monitor?.let { curveSeriesLabel(names, it) }
                    val earlyText = earlyStopMessage(earlyStop, monitorLabel).resolve(context)
                    Text(
                        text = earlyText,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.semantics { contentDescription = earlyText },
                    )
                }
                TrainingWarningRow(job.trainingWarning)
                // 段に分けた問題の段の学習だけ, どの段の学習かを段の呼び名 (「2 段目「傘」」) で出す
                job.part?.let { InfoRow(R.string.training_part, partTitleMessage(LocalProblemParts.current, it)) }
                // 右の値: 終わったジョブは所要時間, 動いているジョブは残り時間. 終了処理中は残り時間の欄を出さない
                // (残り時間を見積もれないため. 状態の名前で終了処理中と分かる)
                val secondLabel = if (job.isFinished) R.string.training_taken else R.string.training_remaining
                val secondValue = if (job.isFinished) elapsedMessage(takenSec(job)) else remainingMessage(job)
                // 残り時間は毎分変わるので, タップできる欄のまとめから外す (mergeDescendants の区切りにする).
                // まとめに入れると, 変わるたびにカード全体が再読み上げされるため. 欄と別に読まれ, liveRegion は付けない
                val secondModifier = if (job.isFinished) Modifier else Modifier.semantics(mergeDescendants = true) {}
                // 普段は左に進み具合 (エポックか終えた件数), 右に残り時間を同じ行に並べる. 文字を大きくしたときと, 残り時間が文
                // (「最初の検証が終わると出ます」) のときは, 横に収まらないので縦に並べ, どちらも左に寄せる.
                // 左の欄が無いとき (件数で数える学習が終わった後) も, 右の値だけが右に離れないように左に寄せる
                val progress = progressRow(job)
                val stacked = LocalDensity.current.fontScale >= STACK_FONT_SCALE || secondValue?.id in SENTENCE_VALUES || progress == null
                if (stacked) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        progress?.let { BigValue(label = it.label, value = it.value) }
                        secondValue?.let { BigValue(label = secondLabel, value = it, modifier = secondModifier.fillMaxWidth()) }
                    }
                } else {
                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        progress?.let { BigValue(label = it.label, value = it.value) }
                        secondValue?.let {
                            BigValue(label = secondLabel, value = it, modifier = secondModifier.weight(1f), alignEnd = true)
                        }
                    }
                }
                // 進捗バー. 全体のエポック数か件数が分かるときだけ表示する. 数は上の行が読むので, バーは割合だけを読む.
                // 失敗と中断のジョブはバーも状態の色にする (止まったことが文字を読まなくても目に入るように)
                val fraction = progressFraction(job)
                val progressText = progressBarMessage(fraction)
                if (fraction != null && progressText != null) {
                    val described = stringResource(progressText.id, *progressText.args.toTypedArray())
                    val barColor = when (job.jobState) {
                        JobState.Failed, JobState.Stopped -> statusColor(meaning)
                        else -> ProgressIndicatorDefaults.linearColor
                    }
                    LinearProgressIndicator(
                        progress = { fraction },
                        color = barColor,
                        modifier = Modifier.fillMaxWidth().semantics { stateDescription = described },
                    )
                }
                if (job.isFinished) {
                    val finished = formatTime(job.finishedAt)
                    SmallValue(
                        label = R.string.training_finished,
                        shown = stringResource(
                            R.string.value_spoken,
                            stringResource(R.string.training_finished),
                            finished ?: stringResource(R.string.value_none),
                        ),
                        value = finished,
                    )
                } else {
                    // 経過時間は読み込んだ時刻から今までを加えて表示する. 最後に読めた一覧を表示している間は
                    // (読み込んだ時刻が無いので) 読めた時点の値のままにする. 残り時間と同じく, 欄のまとめから外す
                    val elapsed = if (showingSnapshot || loadedAtMs == null) {
                        job.elapsedSec
                    } else {
                        liveElapsedSec(job.elapsedSec, loadedAtMs, nowMs)
                    }
                    val elapsedText = elapsedMessage(elapsed).resolve(LocalContext.current)
                    SmallValue(
                        label = R.string.training_elapsed,
                        shown = stringResource(R.string.value_spoken, stringResource(R.string.training_elapsed), elapsedText),
                        value = elapsedText.takeIf { elapsed != null && elapsed.isFinite() },
                        modifier = Modifier.semantics(mergeDescendants = true) {},
                    )
                }
            }
            // 状態の名前が変わったときだけ伝える, 小さな見えないノード. 欄の外に置き, 状態の名前だけを入れる.
            // 最初に描いたときの状態は伝えない (画面を開くたびに全てのカードを読まないため)
            val firstState = remember(job.job) { job.jobState }
            Spacer(
                Modifier.size(1.dp).semantics {
                    liveRegion = LiveRegionMode.Polite
                    contentDescription = if (job.jobState != firstState) stateName else ""
                },
            )
            if (!showingSnapshot) {
                Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                    // 左下に「学習を止める」(終わったジョブは「同じ設定でやり直す」), 右下に「loss の曲線 ›」.
                    // 狭い幅と文字の大きいときは次の行へ回す
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (job.canStop) {
                            // 取り消せない操作なので, 赤の枠のボタンにして他の操作と区別する
                            DangerOutlinedButton(
                                text = stringResource(if (stopping) R.string.training_stopping else R.string.training_stop),
                                onClick = onStop,
                                // 要求を送っている間と, 要求が成功した後はタップできなくする (重ねて送らないため)
                                enabled = !stopping && !stopRequested,
                            )
                        }
                        if (job.canRerun) {
                            OutlinedButton(
                                onClick = onRerun,
                                // 「同じ設定でやり直す」は送っている間だけタップできなくする. 開始できた後は同じジョブから続けて開始できる (前の学習を残したまま比べるため)
                                enabled = !rerunBusy,
                            ) {
                                Text(stringResource(if (rerunning) R.string.training_rerunning else R.string.training_rerun))
                            }
                        }
                        if (!job.canStop && !job.canRerun) {
                            // 左の操作が無くても, 「loss の曲線 ›」を右下に置くための空き
                            Spacer(Modifier.size(0.dp))
                        }
                        if (!job.countsItems) {
                            val curveSpoken = stringResource(if (selected) R.string.training_curve_close else R.string.training_curve_open)
                            TextButton(onClick = onClick, modifier = Modifier.semantics { contentDescription = curveSpoken }) {
                                Text(if (selected) curveSpoken else stringResource(R.string.training_curve_link))
                            }
                        }
                    }
                    // 要求が成功したことを読み上げで伝える. 後から表示される文でなく, 常に在る入れ物に liveRegion を付ける
                    Column(modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                        if (job.canStop && stopRequested) {
                            Text(
                                text = stringResource(
                                    if (job.countsItems) R.string.training_stop_requested_items else R.string.training_stop_requested,
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                    // やり直しを開始できたことを 1 回だけ読み上げる. 止める操作と同じく, 常に表示しているコンテナに liveRegion を付ける
                    Column(modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                        if (job.canRerun && rerunStarted) {
                            Text(
                                text = stringResource(R.string.training_rerun_started),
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
 * カードの大きな値. 項目の名前を上に小さく, 値を下に大きく出す (エポック, 終えた件数, 残り時間, 所要時間).
 * 読み上げは値の側で「エポック 3 / 20」のように名前と値をつなげて読む (InfoRow と同じ読み方). 値が無いときの「-」は「なし」と読む.
 *
 * @param alignEnd 右の端にそろえるか (残り時間と所要時間)
 */
@Composable
private fun BigValue(@StringRes label: Int, value: Message, modifier: Modifier = Modifier, alignEnd: Boolean = false) {
    val labelText = stringResource(label)
    val valueText = stringResource(value.id, *value.args.toTypedArray())
    val spoken = if (value.id == R.string.value_none) {
        stringResource(R.string.value_spoken_none, labelText)
    } else {
        stringResource(R.string.value_spoken, labelText, valueText)
    }
    // 右に寄せる欄は見出しと値の両方を欄の幅いっぱいにして右に寄せる (見出しと値が左右に離れて見えないため)
    val align = if (alignEnd) TextAlign.End else TextAlign.Start
    Column(modifier = modifier) {
        Text(
            text = labelText,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = align,
            // clearAndSetSemantics {} は, この文字の読み上げを空にする (値の側がまとめて読むため)
            modifier = Modifier
                .then(if (alignEnd) Modifier.fillMaxWidth() else Modifier)
                .clearAndSetSemantics {},
        )
        Text(
            text = valueText,
            // 「最初の検証が終わると出ます」のような文は, 数字と同じ大きさにすると行を取りすぎるので一回り小さくする
            style = if (value.id in SENTENCE_VALUES) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            textAlign = align,
            // 右に寄せる値は幅を欄いっぱいにして, その中で右に寄せる. 文の幅に縮めたまま右寄せにすると,
            // 折り返したときに行が文の枠の外 (右) に配置され, 大きな文字で切れて見えるため
            modifier = Modifier
                .then(if (alignEnd) Modifier.fillMaxWidth() else Modifier)
                .semantics { contentDescription = spoken },
        )
    }
}

/** この文字の大きさ (端末の設定の倍率) 以上では, 大きな値を横に並べず縦に並べる. */
private const val STACK_FONT_SCALE = 1.3f

/** 数でなく文の値 (残り時間がまだ出ない理由). [BigValue] で一回り小さく出す. */
private val SENTENCE_VALUES = setOf(
    R.string.training_remaining_after_first_epoch,
    R.string.training_remaining_after_first_valid,
)

/**
 * カードの小さな補足 (開始時刻, 終了時刻, 経過時間). 見た目は [shown] (「開始 11/30 21:05」など) で,
 * 読み上げは「開始時刻 11/30 21:05」のように項目の名前と値をつなげる. 値 [value] が無ければ「開始時刻 なし」と読む.
 */
@Composable
private fun SmallValue(@StringRes label: Int, shown: String, value: String?, modifier: Modifier = Modifier) {
    val labelText = stringResource(label)
    val spoken = if (value == null) {
        stringResource(R.string.value_spoken_none, labelText)
    } else {
        stringResource(R.string.value_spoken, labelText, value)
    }
    Text(
        text = shown,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.semantics { contentDescription = spoken },
    )
}

/**
 * 選んだジョブの loss の曲線の区画. 見出し, 読めなかったときのカード, グラフの順に並べる.
 * 初めて読む間は「ML-Studio から読み込んでいます…」を表示し, 再読み込みする間は前のグラフを残す.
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
    jobs: List<TrainingJob>,
    selectedJob: String,
    compareJob: String?,
    compareState: Loadable<Curve>,
    onCompare: (String?) -> Unit,
    onRefreshCompare: () -> Unit,
) {
    val labels = remember(jobs) { jobLabels(jobs) }
    // 件数で数える学習には曲線が無いので, 比べる相手にしない
    val others = jobs.filter { it.job != selectedJob && !it.countsItems }
    // 比べる相手は今の一覧にあり, 選んだジョブと別のときだけ有効にする
    val partner = others.firstOrNull { it.job == compareJob }
    var picking by remember { mutableStateOf(false) }
    // 相手が一覧から消えたときは外す (見えない相手を読み続けず, 一覧に戻ったときに重ね描きが戻らないようにするため)
    LaunchedEffect(compareJob, partner == null) { if (compareJob != null && partner == null) onCompare(null) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text = stringResource(R.string.curve_title),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.semantics { heading() },
        )
        state.problem?.let { ProblemPanel(problem = it, onRetry = onRefresh, onOpenConnect = onOpenConnect) }
        val curve = state.value
        if (curve != null) {
            // 比べる操作は曲線の下に置く (曲線と系列のボタンの位置を, 比べないときと変えないため)
            val partnerLabel = partner?.let { labels.getValue(it.job) }
            val other = compareState.value
            CurveChart(
                curve, view = view, onViewChange = onViewChange, totalEpochs = totalEpochs,
                compare = partnerLabel?.let { compareOf(labels.getValue(selectedJob), it, other) },
            )
            if (partner == null) {
                if (others.isNotEmpty()) {
                    OutlinedButton(onClick = { picking = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.curve_compare_start))
                    }
                }
            } else {
                Text(
                    stringResource(R.string.curve_compare_now, partnerLabel!!),
                    style = MaterialTheme.typography.bodyMedium,
                )
                // 相手を読めていないときは, 元の曲線を残したまま短い文で伝える
                // 読めた後の再読み込みに失敗したときは, 前に読めた曲線が残っていることも伝える
                val failed = compareState.problem != null
                Column(modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                    if (compareState.loading && (failed || other == null)) {
                        // 再読み込みしている間は, 失敗の文を残さず「比べる学習の曲線を読み込んでいます」を表示する
                        Text(stringResource(R.string.curve_compare_loading))
                    } else if (failed) {
                        Text(
                            stringResource(if (other == null) R.string.curve_compare_failed else R.string.curve_compare_refresh_failed),
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
                if (failed) {
                    // 再読み込みしている間はタップできない (重ねて読まないため)
                    OutlinedButton(onClick = onRefreshCompare, enabled = !compareState.loading, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.curve_compare_retry))
                    }
                }
                OutlinedButton(onClick = { onCompare(null) }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.curve_compare_stop))
                }
            }
        } else {
            Column(modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                if (state.loading) Text(stringResource(R.string.common_loading))
            }
        }
    }
    if (picking) {
        AlertDialog(
            onDismissRequest = { picking = false },
            title = { Text(stringResource(R.string.curve_compare_pick_title)) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    others.forEach { job ->
                        TextButton(
                            onClick = {
                                picking = false
                                onCompare(job.job)
                            },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text(
                                stringResource(
                                    R.string.curve_compare_option,
                                    labels.getValue(job.job),
                                    jobStateName(job).let { stringResource(it.id, *it.args.toTypedArray()) },
                                ),
                            )
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { picking = false }) { Text(stringResource(R.string.common_dismiss)) }
            },
        )
    }
}

/**
 * ジョブごとの表示名を返す. 比べる相手を選ぶダイアログと凡例に使う.
 * 開始時刻 (「11/30 21:05」) を使い, 開始時刻が無いか他のジョブと重なるときは識別子にする.
 */
internal fun jobLabels(jobs: List<TrainingJob>): Map<String, String> {
    val times = jobs.associate { it.job to formatTime(it.startedAt) }
    val counts = times.values.filterNotNull().groupingBy { it }.eachCount()
    return jobs.associate { job ->
        val time = times[job.job]
        job.job to if (time != null && counts[time] == 1) time else job.job
    }
}

/**
 * 動いている学習がある間, 決まった間隔 [intervalMs] で [onTick] を呼ぶ ([needsAutoRefresh]).
 *
 * 画面が見えている間 (`STARTED`) だけ動かす (見えない間は通信とバッテリーを使わないため).
 * 動かし始めはまず待つ. 画面が見えるたびの再読み込み (ON_RESUME) と重ねないため.
 * [active] が偽になると止まり, 真に戻ると数え直す. [onTick] は最後に渡されたものを呼ぶ (待っている間に選んだジョブなどが変わるため).
 *
 * @param active 自動で再読み込みするか. 動いている学習が無いとき, 最後の読み込みが失敗したときは偽を渡す
 * @param intervalMs 間隔 (ミリ秒). null なら動かさない
 */
@Composable
internal fun AutoRefreshEffect(active: Boolean, intervalMs: Long?, onTick: () -> Unit) {
    val latestTick by rememberUpdatedState(onTick)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, active, intervalMs) {
        if (!active || intervalMs == null) return@LaunchedEffect
        // repeatOnLifecycle は STARTED を下回ると中を止め, 戻ると初めから動かす
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                delay(intervalMs)
                latestTick()
            }
        }
    }
}

/**
 * 動いているジョブの経過時間を進める時計. 今の時刻 (端末が起きてからのミリ秒) を流す.
 *
 * 画面が見えている間 (`STARTED`) だけ動かす (見えない間は電池を使わないため. 戻ってきたら, 動かし始めに今の時刻へ直す).
 * カードごとでなく画面で 1 つにし, 次の分の境目 ([millisUntilNextMinute]) に合わせて起きる.
 * 読み込みが新しくなったとき ([loadedAtMs] が変わったとき) は数え直す. 一覧のキャッシュを表示している間 ([loadedAtMs] が無い) は動かさない.
 *
 * @param clock 今の時刻を返す時計. アプリでは `SystemClock.elapsedRealtime()`. 画面のテストでは, 時刻を自由に進められる時計を渡す
 */
@Composable
internal fun rememberElapsedClock(
    jobs: List<TrainingJob>?,
    loadedAtMs: Long?,
    clock: () -> Long = SystemClock::elapsedRealtime,
): State<Long> {
    val now = remember { mutableLongStateOf(clock()) }
    val latestJobs by rememberUpdatedState(jobs.orEmpty())
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, loadedAtMs) {
        if (loadedAtMs == null) return@LaunchedEffect
        // repeatOnLifecycle は STARTED になるたびに中を動かし直し, 下回ると止める
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val current = clock()
                now.longValue = current
                // 動いているジョブが無ければ, 次に読み込むまで待つ (読み込めば loadedAtMs が変わり, ここへ戻る)
                val wait = millisUntilNextMinute(latestJobs, loadedAtMs, current) ?: awaitCancellation()
                delay(wait)
            }
        }
    }
    return now
}

/** 曲線を見せるジョブを選んでいないときに, 曲線の状態として読む空の Flow. */
private val EMPTY_CURVE = MutableStateFlow(Loadable<Curve>())

/** 実行中の学習の欄を表示しないときに, 欄の状態として読む空の Flow. */
private val EMPTY_RUNNING = MutableStateFlow(Loadable<List<RunningJob>>())

/** Android Studio で見た目を確認するためのプレビュー. アプリには表示されない. */
@Preview(showBackground = true)
@Composable
private fun TrainingContentPreview() {
    val jobs = listOf(
        TrainingJob(
            job = "job-2", state = "running", stateName = "実行中", startedAt = "2026-11-30T21:05:00+09:00",
            epoch = EpochProgress(3.0, 20.0), elapsedSec = 125.0, remainingSec = 700.0,
        ),
        TrainingJob(job = "job-1", state = "completed", stateName = "完了", epoch = EpochProgress(10.0, 10.0), elapsedSec = 600.0),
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
