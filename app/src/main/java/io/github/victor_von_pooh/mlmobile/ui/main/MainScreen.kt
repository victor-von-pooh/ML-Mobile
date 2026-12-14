package io.github.victor_von_pooh.mlmobile.ui.main

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.semantics.heading
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.font.FontWeight
import io.github.victor_von_pooh.mlmobile.data.ConnectionState
import io.github.victor_von_pooh.mlmobile.data.RunningState
import io.github.victor_von_pooh.mlmobile.data.fetchRunningJobs
import io.github.victor_von_pooh.mlmobile.ui.common.LocalOnceHints
import io.github.victor_von_pooh.mlmobile.ui.common.LocalProblemParts
import io.github.victor_von_pooh.mlmobile.ui.common.OnceHints
import io.github.victor_von_pooh.mlmobile.ui.common.StatusChip
import io.github.victor_von_pooh.mlmobile.ui.common.StatusMark
import io.github.victor_von_pooh.mlmobile.ui.common.StatusMeaning
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.background
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.foundation.layout.size
import androidx.compose.material3.BadgedBox
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import io.github.victor_von_pooh.mlmobile.AppContainer
import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.data.ApiResult
import io.github.victor_von_pooh.mlmobile.data.StudioClient
import io.github.victor_von_pooh.mlmobile.data.RunningJob
import io.github.victor_von_pooh.mlmobile.data.fetchProblems
import io.github.victor_von_pooh.mlmobile.navigation.PhotoRoute
import io.github.victor_von_pooh.mlmobile.navigation.ProblemsRoute
import io.github.victor_von_pooh.mlmobile.navigation.ResultDetailRoute
import io.github.victor_von_pooh.mlmobile.navigation.ResultsRoute
import io.github.victor_von_pooh.mlmobile.navigation.TabRoute
import io.github.victor_von_pooh.mlmobile.navigation.TrainingRoute
import io.github.victor_von_pooh.mlmobile.notification.TrainingOpenRequests
import io.github.victor_von_pooh.mlmobile.shortcut.ShortcutRequests
import io.github.victor_von_pooh.mlmobile.shortcut.rememberedProblemOf
import io.github.victor_von_pooh.mlmobile.ui.common.RefreshableColumn
import io.github.victor_von_pooh.mlmobile.ui.common.ScreenHeading
import io.github.victor_von_pooh.mlmobile.ui.photo.PhotoHistoryFilterState
import io.github.victor_von_pooh.mlmobile.ui.photo.PhotoScreen
import io.github.victor_von_pooh.mlmobile.ui.photo.PhotoViewModel
import io.github.victor_von_pooh.mlmobile.ui.connect.ForgetNotices
import io.github.victor_von_pooh.mlmobile.ui.problems.ProblemsScreen
import io.github.victor_von_pooh.mlmobile.ui.problems.ProblemsViewModel
import io.github.victor_von_pooh.mlmobile.ui.results.ResultDetailScreen
import io.github.victor_von_pooh.mlmobile.ui.results.ResultsScreen
import io.github.victor_von_pooh.mlmobile.ui.results.ResultsFilter
import io.github.victor_von_pooh.mlmobile.ui.results.ResultsViewModel
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme
import io.github.victor_von_pooh.mlmobile.ui.training.AUTO_REFRESH_MS
import io.github.victor_von_pooh.mlmobile.ui.training.AutoRefreshEffect
import io.github.victor_von_pooh.mlmobile.ui.training.CurveViewModel
import io.github.victor_von_pooh.mlmobile.ui.training.RunningJobsSection
import io.github.victor_von_pooh.mlmobile.ui.training.RunningJobsViewModel
import io.github.victor_von_pooh.mlmobile.ui.training.TrainingScreen
import io.github.victor_von_pooh.mlmobile.ui.training.TrainingViewModel
import io.github.victor_von_pooh.mlmobile.ui.training.needsAutoRefresh
import io.github.victor_von_pooh.mlmobile.widget.connectionKeyOf
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.delay
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle

/**
 * 下のタブ 1 つ分の決まり.
 *
 * `enum class` は決まった数の値だけを持つ型. タブはこの順に並ぶ.
 *
 * @property route タブの行き先 (navigation/Routes.kt の [TabRoute] の仲間)
 * @property label 下のタブに表示する短い名前
 * @property title タブの画面の見出し (画面の名前)
 * @property icon 下のタブのアイコン
 */
enum class MainTab(
    val route: TabRoute,
    @param:StringRes val label: Int,
    @param:StringRes val title: Int,
    @param:DrawableRes val icon: Int,
) {
    Problems(ProblemsRoute, R.string.tab_problems, R.string.problems_title, R.drawable.ic_tab_problems),
    Training(TrainingRoute, R.string.tab_training, R.string.training_title, R.drawable.ic_tab_training),
    Results(ResultsRoute, R.string.tab_results, R.string.results_title, R.drawable.ic_tab_results),
    Photo(PhotoRoute, R.string.tab_photo, R.string.photo_title, R.drawable.ic_tab_photo),
}

/**
 * 接続した後の画面. 上の帯 (今のタブの画面の名前と「ML-Studio との接続」) と下のタブを持ち, 間にタブの画面を表示する.
 *
 * タブの間の移り変わりは, この画面の中の NavHost (中の行き先) で行う. 外の NavHost
 * (ML-Studio との接続とこの画面) と分けるのは, 上と下の帯をタブを移っても描き直さずに置いたままにするため.
 *
 * 選んだ問題は [MainViewModel] が持ち, 全てのタブに渡す. 問題のタブで選ぶと, 学習, 結果, 写真のタブが選んだ問題の名前を表示する.
 *
 * 画面の幅 ([widthClass]) で並べ方を替える. 狭い幅 (縦の電話) は下のタブの帯を使い, 1 画面に 1 列を表示する.
 * 中くらいの幅 (横向きの電話など) は下の帯を左端の縦の帯 (NavigationRail) に替え, 広い幅 (大きなタブレット,
 * 開いた折りたたみ) はさらに結果のタブで一覧と詳細を, 学習のタブでジョブの一覧と曲線を左右に並べる.
 * 幅が変わっても, 選んだ問題や承知の上で見た状態は [MainViewModel] と行き先の履歴が持つので失われない.
 *
 * @param container 画面が使うもの (通信の層と保存). タブの画面の ViewModel の作り方に渡す
 * @param onOpenConnect ML-Studio との接続の画面を開くとき (上の帯の「ML-Studio との接続」と, トークンが合わないときの案内)
 * @param onOpenSettings 設定の画面を開くとき (上の帯の歯車)
 * @param openRequests 通知をタップして開いたときの要求の置き場. 要求が来たら, その問題を選んで学習のタブを開く
 * @param shortcutRequests アイコンの長押しのショートカットの要求の置き場. 要求が来たら, 選んでいる問題はそのままでそのタブを開く
 * @param forgetNotices 今使う接続先を削除して別の ML-Studio に替わったときの案内の置き場. あれば, 閉じるまで画面の下に表示する
 * @param rememberedProblem ショートカットで開いたときに, 選んでいる問題が空なら戻す問題を読む処理 (既定は端末に保存した問題. 今の接続先のものだけ).
 *   戻す問題が無ければ null
 * @param currentConnection 今の接続先のキー ([connectionKeyOf]). 通知の要求が別の接続先のものかを見分ける. 接続していなければ null
 * @param findProblemName 問題の識別子から名前を取得する処理. 通知に名前が無かったときに使う (取得できなければ null).
 *   画面のテストでは決まった名前を返すものを渡せる
 * @param widthClass 画面の幅の区分. 既定は今の画面の幅. 画面のテストでは幅を決めて渡せる
 * @param connectionState 接続の状態. 既定はアプリ全体で 1 つの [AppContainer.studioStatus] の値. 画面のテストでは決まった値を渡せる
 * @param runningState 実行中の学習の有無. 有れば, タブの帯の「学習」に点を付ける. 既定は [AppContainer.studioStatus] の値.
 *   画面のテストでは決まった値を渡せる
 * @param onceHints 初めてのときだけ出す説明の記録. 既定は端末の設定の保存. null なら説明を毎回出す
 * @param checkRunning 実行中の学習の有無を読む処理. 学習のタブの外にいる間, アプリが画面に出ている間 (RESUMED) は, すぐに 1 回と,
 *   その後 30 秒ごとに呼ぶ
 *   (読んだ結果は [runningState] に入る). 画面のテストでは呼ばれた回数を数えるものを渡せる
 * @param navController タブの行き先の履歴. 既定で新しく作る. 画面のテストでは決まったものを渡せる
 * @param mainViewModel タブの間で共有する状態. 既定では, この画面を表示している行き先 (`MainRoute`) に結んだものを
 *   Android から受け取る (タブを移っても, 画面を回しても同じもの). 画面のテストでは決まったものを渡せる
 * @param problemsViewModelFactory 問題のタブの ViewModel の作り方. 既定は [container] の通信の層で読むもの.
 *   画面のテストでは決まった一覧を返すものを渡せる
 * @param trainingViewModelFactory 学習のタブの ViewModel の作り方. 引数は選んだ問題の識別子
 * @param runningJobsViewModelFactory 学習のタブの上の「実行中の学習」の ViewModel の作り方. 全ての問題の実行中の学習を読む.
 *   画面のテストでは決まった一覧を返すものを渡せる
 * @param curveViewModelFactory loss の曲線の ViewModel の作り方. 引数はジョブの識別子
 * @param resultsViewModelFactory 結果のタブの ViewModel の作り方. 引数は選んだ問題の識別子
 * @param photoViewModelFactory 写真のタブの ViewModel の作り方. 引数は選んだ問題の識別子
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    container: AppContainer,
    onOpenConnect: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    widthClass: WidthClass = currentWidthClass(),
    openRequests: TrainingOpenRequests = container.trainingOpenRequests,
    shortcutRequests: ShortcutRequests = container.shortcutRequests,
    forgetNotices: ForgetNotices = container.forgetNotices,
    rememberedProblem: suspend () -> SelectedProblem? = { rememberedProblemOf(container.widgetStore, container.connectionStore) },
    currentConnection: suspend () -> Int? = { container.connectionStore.activeUrl()?.let(::connectionKeyOf) },
    findProblemName: suspend (String) -> String? = { id -> container.studioClient.findProblemName(id) },
    connectionState: StateFlow<ConnectionState> = container.studioStatus.connection,
    runningState: StateFlow<RunningState> = container.studioStatus.running,
    onceHints: OnceHints? = remember(container) { OnceHints.of(container.settingsStore) },
    checkRunning: suspend () -> Unit = { container.studioClient.fetchRunningJobs() },
    navController: NavHostController = rememberNavController(),
    mainViewModel: MainViewModel = viewModel(factory = MainViewModel.factory),
    problemsViewModelFactory: ViewModelProvider.Factory = ProblemsViewModel.factory(container),
    trainingViewModelFactory: (String) -> ViewModelProvider.Factory = { TrainingViewModel.factory(container, it) },
    runningJobsViewModelFactory: ViewModelProvider.Factory = RunningJobsViewModel.factory(container),
    curveViewModelFactory: (String) -> ViewModelProvider.Factory = { CurveViewModel.factory(container, it) },
    resultsViewModelFactory: (String) -> ViewModelProvider.Factory = { ResultsViewModel.factory(container, it) },
    photoViewModelFactory: (String) -> ViewModelProvider.Factory = { PhotoViewModel.factory(container, it) },
) {
    val selected by mainViewModel.selected.collectAsStateWithLifecycle()
    // 接続の状態. どのタブの問い合わせでも新しくなり, 上の帯が全てのタブで表示する
    val connection by connectionState.collectAsStateWithLifecycle()
    // 実行中の学習の有無. 学習のタブの欄か, 学習の終わりの確認が読むたびに新しくなる
    val running by runningState.collectAsStateWithLifecycle()

    // 通知をタップして開いたときは, 通知の問題を選んで学習のタブへ移る.
    // 通知にジョブの識別子があれば, そのジョブの曲線も開く.
    // 要求は処理したら空にする (同じ要求を繰り返さないため).
    // 通知に名前が無ければ (名前の無い問題か, 通知を表示するときに取得できなかったとき) 問題の一覧から名前を引き,
    // 取得できなければ「-」を表示する (識別子は人が読む名前でないため)
    val noName = stringResource(R.string.value_none)
    val openRequest by openRequests.request.collectAsStateWithLifecycle()
    LaunchedEffect(openRequest) {
        val request = openRequest ?: return@LaunchedEffect
        // 別の接続先の通知は開かない (空にするだけ). 前の ML-Studio の問題とジョブを新しい ML-Studio で選ばないため
        // 今の接続先を読めなければ (端末の保存の失敗) null にする. 接続先のキーが付いた要求は開かず空にし, アプリは落とさない
        val current = try {
            currentConnection()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        if (!request.isFor(current)) {
            openRequests.consume(request)
            return@LaunchedEffect
        }
        val name = request.problemName ?: findProblemName(request.problemId) ?: noName
        val problem = SelectedProblem(request.problemId, name)
        if (request.resultId != null) {
            // 新しい結果の通知. 結果のタブで, その結果の詳細を開く (詳細への移動は下の LaunchedEffect が行う)
            mainViewModel.openResult(problem, request.resultId)
            navController.openTab(MainTab.Results)
        } else {
            // ジョブの識別子があれば, 実行中の学習の 1 件をタップしたときと同じ `openJob` で, そのジョブの曲線も開く
            if (request.jobId != null) mainViewModel.openJob(problem, request.jobId) else mainViewModel.select(problem)
            navController.openTab(MainTab.Training)
        }
        openRequests.consume(request)
    }

    // ショートカットで開いたときは, タブを開く. 選んでいる問題は替えず, 空のとき (ランチャーが画面を作り直した後) だけ
    // 端末に保存した今の接続先の問題を戻す. 戻せなければタブが選ぶ案内を表示する
    val shortcutRequest by shortcutRequests.request.collectAsStateWithLifecycle()
    LaunchedEffect(shortcutRequest) {
        val target = shortcutRequest ?: return@LaunchedEffect
        if (mainViewModel.selected.value == null) {
            // 保存した問題を読めなくても (端末の保存や鍵の一時的な失敗), タブは開く. 読めなければ戻さない (選ぶ案内が表示される)
            val restored = try {
                rememberedProblem()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            restored?.let(mainViewModel::select)
        }
        navController.openTab(target.toTab())
        shortcutRequests.consume(target)
    }

    // 削除して別の ML-Studio に替わった案内は, 閉じるまで残す (接続の画面は接続できるとすぐ移るので, ここで引き継ぐ).
    // Snackbar は表示されると読み上げで伝わる. 画面を回して作り直しても, 閉じていなければ置き場から出し直す
    val snackbarHostState = remember { SnackbarHostState() }
    val forgetNotice by forgetNotices.notice.collectAsStateWithLifecycle()
    val noticeText = forgetNotice?.let { stringResource(R.string.connect_forget_notice, it.removed, it.next) }
    val noticeClose = stringResource(R.string.connect_forget_notice_close)
    LaunchedEffect(forgetNotice) {
        val notice = forgetNotice ?: return@LaunchedEffect
        val result = snackbarHostState.showSnackbar(
            message = noticeText.orEmpty(),
            actionLabel = noticeClose,
            duration = SnackbarDuration.Indefinite,
        )
        // 閉じられたら (ボタンまたはスワイプ) 置き場からも消す. 別の案内に替わって止められたときは消さない
        if (result == SnackbarResult.ActionPerformed || result == SnackbarResult.Dismissed) forgetNotices.dismiss(notice)
    }
    // 設定や接続の画面へ移るときは案内を消す (戻ってきたときに古い案内を出し直さないため)
    val openConnectAndClear = { forgetNotices.clear(); onOpenConnect() }
    val openSettingsAndClear = { forgetNotices.clear(); onOpenSettings() }

    // 結果のタブを離れたとき, 承知の上で見た状態を空にする (ML-Provide が別の結果に移ると戻すのと合わせるため).
    // タブの状態は saveState で保存するので結果の ViewModel はタブを離れても残り, 捨てられることに頼れない.
    // 画面の回転では行き先が変わらないので, 回転では空にならない (ON_STOP などで消すと回転でも消える).
    val currentEntry by navController.currentBackStackEntryAsState()
    val onResultsTab = currentEntry?.destination.isResultsArea()
    // 学習のタブの外にいる間は, ここで実行中の学習の有無を読む (タブの帯の点を, 学習のタブを開かずに新しくするため).
    // 学習のタブの中では「実行中の学習」の欄が読むので, 二重に読まない
    RunningCheckEffect(active = currentEntry?.destination.isInTab(MainTab.Training) != true, check = checkRunning)
    // 承知の記憶は MainViewModel が 1 か所に持つので, 問題ごとの結果の ViewModel がどれだけ残っていても全て消える.
    // 問題を替えたときは MainViewModel.select が消す
    val acknowledged by mainViewModel.acknowledged.collectAsStateWithLifecycle()
    val resultsFilter by mainViewModel.resultsFilter.collectAsStateWithLifecycle()
    val photoHistoryFilter by mainViewModel.photoHistoryFilter.collectAsStateWithLifecycle()
    // 結果のタブの内から外へ移ったときだけ消す (画面を作り直した直後の最初の「外」では, 回転で残した記憶を消さない)
    var wasOnResults by remember { mutableStateOf(false) }
    // 結果のタブの中で結果を選んだ直後か. 次に作る結果の行き先が一覧を再読み込みするかどうかを決める
    val selectionSwitch = remember { OneShot() }
    LaunchedEffect(onResultsTab) {
        if (wasOnResults && !onResultsTab) mainViewModel.clearAcknowledged()
        // 結果を選んだフラグが使われないまま残らないようにする
        if (!onResultsTab) selectionSwitch.armed = false
        wasOnResults = onResultsTab
    }
    val useRail = widthClass.usesRail
    // 結果の一覧のスクロール位置. 一覧と詳細が別の行き先でも, 幅が変わっても位置を保つために 1 か所で持つ.
    // 問題を替えたら新しくする (key). rememberScrollState は回転でも位置を保持する
    val resultsListScroll = key(selected?.id) { rememberScrollState() }
    // 結果の詳細の「元の学習の loss 曲線」. 実行中の学習の 1 件をタップしたときと同じ openJob で, 学習のタブでその曲線を開く
    val openResultCurve: (SelectedProblem, String) -> Unit = { problem, job ->
        mainViewModel.openJob(problem, job, fromResult = true)
        navController.openTab(MainTab.Training)
    }
    // 通知で開く結果があるときは, 前に開いていた詳細が重なっていれば, 一覧まで戻る (戻るで前の詳細に戻らないため).
    // 詳細へ移る処理は, 一覧の行き先 (ResultsRoute) が一覧を取得し直した後に行う
    val requestedResult by mainViewModel.requestedResult.collectAsStateWithLifecycle()
    LaunchedEffect(requestedResult, onResultsTab) {
        if (requestedResult != null && onResultsTab) navController.popBackStack(ResultsRoute, inclusive = false)
    }
    // 左端の縦の帯と, 上の帯とタブの画面を横に並べる. 狭い幅は帯が無いので Scaffold 1 つだけと同じ
    Row(modifier = modifier.fillMaxSize()) {
        if (useRail) MainTabRail(navController, running)
        Scaffold(
            modifier = Modifier.weight(1f).fillMaxHeight(),
            // 縦の帯が左の端 (切り欠きなど) を避けるので, 右の画面は左の余白を追加しない (二重に空けないため)
            contentWindowInsets = if (useRail) {
                WindowInsets.safeDrawing.only(WindowInsetsSides.End + WindowInsetsSides.Vertical)
            } else {
                ScaffoldDefaults.contentWindowInsets
            },
            topBar = {
                // 上の帯の題は今のタブの画面の名前. 行き先がまだ無い間 (作った直後) は最初のタブ「問題」
                val tab = MainTab.entries.firstOrNull { currentEntry?.destination.isInTab(it) } ?: MainTab.Problems
                MainTopBar(
                    title = stringResource(tab.title),
                    useRail = useRail,
                    connection = connection,
                    onOpenConnect = openConnectAndClear,
                    onOpenSettings = openSettingsAndClear,
                )
            },
            snackbarHost = { SnackbarHost(snackbarHostState) },
            // 縦の帯を使う幅では下の帯は表示しない
            bottomBar = { if (!useRail) MainTabBar(navController, running) },
        ) { innerPadding ->
            // 段の呼び名 (「2 段目「傘」」) の順に使う, 選んだ問題の段の並び. 結果と写真のタブの画面が読む
            CompositionLocalProvider(LocalProblemParts provides selected?.parts.orEmpty()) {
                NavHost(
                    navController = navController,
                    startDestination = ProblemsRoute,
                    // innerPadding は上と下の帯の分の余白. タブの画面がその下に隠れないように使う
                    modifier = Modifier.padding(innerPadding),
                    // 広い幅では結果の一覧と詳細を同じ画面に並べるので, この 2 つの間の移り変わりだけアニメーションを付けない
                    // (動かすと, 横に見えている一覧まで入れ替わって見えるため). 他のタブとの出入りは既定のフェードのまま
                    enterTransition = { if (widthClass.isExpanded && withinResults()) EnterTransition.None else fadeIn(tween(NAV_FADE_MILLIS)) },
                    exitTransition = { if (widthClass.isExpanded && withinResults()) ExitTransition.None else fadeOut(tween(NAV_FADE_MILLIS)) },
                    popEnterTransition = { if (widthClass.isExpanded && withinResults()) EnterTransition.None else fadeIn(tween(NAV_FADE_MILLIS)) },
                    popExitTransition = { if (widthClass.isExpanded && withinResults()) ExitTransition.None else fadeOut(tween(NAV_FADE_MILLIS)) },
                ) {
                    composable<ProblemsRoute> {
                        // ここで viewModel() を呼ぶと, タブの行き先 (ProblemsRoute) に結んだ ViewModel が返る.
                        // タブを移るときは状態を保存するので, 戻ってきたときは前の一覧を表示したまま再読み込みする
                        val problemsViewModel: ProblemsViewModel = viewModel(factory = problemsViewModelFactory)
                        ProblemsScreen(
                            viewModel = problemsViewModel,
                            selectedId = selected?.id,
                            onSelect = { mainViewModel.select(SelectedProblem.of(it)) },
                            onLoaded = mainViewModel::update,
                            onOpenConnect = openConnectAndClear,
                        )
                    }
                    composable<TrainingRoute> {
                        // 全ての問題の実行中の学習. 問題を選び替えても同じものを使う (タブの行き先に結ぶ)
                        val runningJobs: RunningJobsViewModel = viewModel(factory = runningJobsViewModelFactory)
                        // 「実行中の学習」の 1 件をタップしたら, その問題を選び, 学習のタブでそのジョブの曲線を開く
                        val openRunning: (RunningJob) -> Unit = { running ->
                            mainViewModel.openJob(SelectedProblem(running.problem, running.problemName), running.job.job)
                        }
                        val requestedJob by mainViewModel.requestedJob.collectAsStateWithLifecycle()
                        // 通知の許可は, 実行中の学習の欄で動いている学習の下に 1 度だけ求める (RunningJobsSection). 一番上には置かない
                        Column {
                            // weight(1f) は, 残りの高さを全て使う指定 (学習の一覧がスワイプして再読み込みできる高さを持つため)
                            Box(modifier = Modifier.weight(1f)) {
                                val problem = selected
                                if (problem == null) {
                                    // 問題を選んでいなければ, 問題のタブで選ぶ案内を表示する
                                    TrainingPlaceholder(runningJobs, openRunning, openConnectAndClear)
                                } else {
                                    // 問題を選び替えたら画面ごと作り直す. 画面は ON_RESUME で読むため, 同じ構成のまま ViewModel だけ
                                    // 替えても (すでに RESUMED なので) 再読み込みの合図が来ない. 通知から別の問題の学習のタブへ移るときに起こる
                                    key(problem.id) {
                                        // key に問題の識別子を付けるので, 問題を選び替えると別の ViewModel (別の一覧) になる
                                        val trainingViewModel: TrainingViewModel = viewModel(
                                            key = "training-${problem.id}",
                                            factory = trainingViewModelFactory(problem.id),
                                        )
                                        // 開く要求のジョブの曲線を開く (問題を選び替えて画面ができた後か, 同じ問題のまま要求が来たとき)
                                        LaunchedEffect(requestedJob) {
                                            requestedJob?.let { job ->
                                                trainingViewModel.select(job, fromResult = mainViewModel.requestedFromResult.value)
                                                mainViewModel.consumeRequestedJob(job)
                                            }
                                        }
                                        // 初めてのときだけ出す説明 (loss の曲線の操作の説明) に, 見たかの記録を渡す
                                        CompositionLocalProvider(LocalOnceHints provides onceHints) {
                                            TrainingScreen(
                                                viewModel = trainingViewModel,
                                                runningJobs = runningJobs,
                                                onOpenRunning = openRunning,
                                                problemName = problem.name,
                                                curveViewModelFactory = curveViewModelFactory,
                                                onOpenConnect = openConnectAndClear,
                                                sideBySide = widthClass.isExpanded,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    composable<ResultsRoute> {
                        // 一覧と詳細の間の移り変わりで作られた行き先か (結果を選んだ直後か). 他のタブから入ったときは false
                        val skipInitialRefresh = remember { selectionSwitch.take() }
                        val problem = selected
                        if (problem == null) {
                            TabPlaceholder(null)
                        } else {
                            // 学習のタブと同じく, 問題ごとに画面と ViewModel を作り直す
                            key(problem.id) {
                                val resultsViewModel: ResultsViewModel = viewModel(
                                    key = "results-${problem.id}",
                                    factory = resultsViewModelFactory(problem.id),
                                )
                                val openDetail: (String) -> Unit = {
                                    // launchSingleTop は, 2 回タップしても同じ詳細を重ねないため
                                    selectionSwitch.armed = true
                                    navController.navigate(ResultDetailRoute(it, problem.id)) { launchSingleTop = true }
                                }
                                // 通知で開く結果があれば, 一覧を取得し直してから詳細を開く.
                                // 一覧を取得した後に増えた結果は, 取得し直さないと一覧に無く, 詳細が見つからないため
                                LaunchedEffect(requestedResult) {
                                    val id = requestedResult ?: return@LaunchedEffect
                                    resultsViewModel.reloadAndWait()
                                    openDetail(id)
                                    mainViewModel.consumeRequestedResult(id)
                                }
                                if (widthClass.isExpanded) {
                                    ResultsPanes(
                                        viewModel = resultsViewModel,
                                        problemName = problem.name,
                                        problemId = problem.id,
                                        detailId = null,
                                        acknowledged = acknowledged,
                                        onAcknowledge = mainViewModel::acknowledge,
                                        filter = resultsFilter,
                                        onFilterChange = mainViewModel::setResultsFilter,
                                        onOpenDetail = openDetail,
                                        onDetailHidden = {},
                                        onOpenConnect = openConnectAndClear,
                                        onOpenCurve = { job -> openResultCurve(problem, job) },
                                        listScroll = resultsListScroll,
                                        skipInitialRefresh = skipInitialRefresh,
                                    )
                                } else {
                                    ResultsScreen(
                                        viewModel = resultsViewModel,
                                        problemName = problem.name,
                                        onOpenConnect = openConnectAndClear,
                                        acknowledged = acknowledged,
                                        onAcknowledge = mainViewModel::acknowledge,
                                        filter = resultsFilter,
                                        onFilterChange = mainViewModel::setResultsFilter,
                                        onOpenDetail = openDetail,
                                        scrollState = resultsListScroll,
                                    )
                                }
                            }
                        }
                    }
                    // 結果 1 件の詳細. 狭い幅と中くらいの幅では結果のタブの上に重ねる (戻ると一覧が残っていて, スクロール位置も保たれる).
                    // 広い幅では一覧と並べて表示する
                    composable<ResultDetailRoute> { entry ->
                        // 一覧と詳細の間の移り変わりで作られた行き先か (結果を選んだ直後か). 他のタブから入ったときは false
                        val skipInitialRefresh = remember { selectionSwitch.take() }
                        val route: ResultDetailRoute = entry.toRoute()
                        val problem = selected
                        if (problem == null) {
                            TabPlaceholder(null)
                        } else {
                            key(problem.id) {
                                // 一覧の ViewModel は履歴の下にある結果のタブの行き先に結んであるので, その持ち主を指して取り出す
                                // (一覧と同じ ViewModel を使い, 読めた一覧と承知の上で見た状態を分けないため).
                                // 履歴に無ければ別の ViewModel を黙って作らず, 詳細を閉じる
                                val resultsEntry = remember(entry) {
                                    runCatching { navController.getBackStackEntry(ResultsRoute) }.getOrNull()
                                }
                                if (resultsEntry == null || route.problemId != problem.id) {
                                    // タブの状態を戻したときに, 開いた後で問題が替わっていた詳細は表示せず, 一覧から始める
                                    LaunchedEffect(entry) { navController.popBackStack(ResultsRoute, inclusive = false) }
                                } else {
                                    val resultsViewModel: ResultsViewModel = viewModel(
                                        viewModelStoreOwner = resultsEntry,
                                        key = "results-${problem.id}",
                                        factory = resultsViewModelFactory(problem.id),
                                    )
                                    if (widthClass.isExpanded) {
                                        ResultsPanes(
                                            viewModel = resultsViewModel,
                                            problemName = problem.name,
                                            problemId = problem.id,
                                            detailId = route.id,
                                            acknowledged = acknowledged,
                                            onAcknowledge = mainViewModel::acknowledge,
                                            filter = resultsFilter,
                                            onFilterChange = mainViewModel::setResultsFilter,
                                            onOpenDetail = {
                                                selectionSwitch.armed = true
                                                navController.navigate(ResultDetailRoute(it, problem.id)) { launchSingleTop = true }
                                            },
                                            onDetailHidden = {
                                                selectionSwitch.armed = true
                                                navController.popBackStack(ResultsRoute, inclusive = false)
                                            },
                                            onOpenConnect = openConnectAndClear,
                                            onOpenCurve = { job -> openResultCurve(problem, job) },
                                            listScroll = resultsListScroll,
                                            skipInitialRefresh = skipInitialRefresh,
                                        )
                                    } else {
                                        ResultDetailScreen(
                                            viewModel = resultsViewModel,
                                            resultId = route.id,
                                            problemName = problem.name,
                                            problemId = problem.id,
                                            acknowledged = acknowledged,
                                            onAcknowledge = mainViewModel::acknowledge,
                                            onBack = { navController.popBackStack(ResultsRoute, inclusive = false) },
                                            onOpenConnect = openConnectAndClear,
                                            onOpenCurve = { job -> openResultCurve(problem, job) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                    composable<PhotoRoute> {
                        val problem = selected
                        if (problem == null) {
                            TabPlaceholder(null)
                        } else {
                            // 問題を選び替えたら画面ごと作り直す. 写真の画面は ON_RESUME でパッケージを読むため, 同じ構成のまま
                            // ViewModel だけ替えても (すでに RESUMED なので) 再読み込みの合図が来ず, 新しい問題のパッケージを読まない
                            key(problem.id) {
                                // 学習のタブと同じく, 問題の識別子を key に付けて, 問題ごとに別の ViewModel にする
                                val photoViewModel: PhotoViewModel = viewModel(
                                    key = "photo-${problem.id}",
                                    factory = photoViewModelFactory(problem.id),
                                )
                                PhotoScreen(
                                    viewModel = photoViewModel,
                                    problemName = problem.name,
                                    problemId = problem.id,
                                    onOpenConnect = openConnectAndClear,
                                    historyFilter = PhotoHistoryFilterState(photoHistoryFilter, mainViewModel::setPhotoHistoryFilter),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 1 度だけ使うフラグ. [take] はフラグを返して消す.
 * 結果を選んだ直後に作る行き先が, 一覧を再読み込みせずに済むかを渡すのに使う (行き先の作られる時機は移り変わりの後に遅れるため,
 * 今どのタブにいるかでは決められない).
 */
private class OneShot {
    var armed = false

    fun take(): Boolean {
        val value = armed
        armed = false
        return value
    }
}

/** 画面のテストが上の帯の「ML-Studio との接続」のボタンを探すタグ. */
internal const val CONNECTION_BUTTON_TAG = "connection_button"

/** 接続の状態の意味. 届いていれば緑, 届かなければ黄 (待てば戻ることが多いため), 接続し直すまで戻らなければ赤, 分からなければ灰. */
internal fun ConnectionState.statusMeaning(): StatusMeaning =
    when (this) {
        ConnectionState.Connected -> StatusMeaning.Good
        ConnectionState.Unreachable -> StatusMeaning.Caution
        ConnectionState.NeedsConnect -> StatusMeaning.Alert
        ConnectionState.Unknown -> StatusMeaning.Neutral
    }

/** 上の帯に表示する接続の状態の語. */
@StringRes
internal fun ConnectionState.label(): Int =
    when (this) {
        ConnectionState.Connected -> R.string.main_connection_connected
        ConnectionState.Unreachable -> R.string.main_connection_unreachable
        ConnectionState.NeedsConnect -> R.string.main_connection_needs_connect
        ConnectionState.Unknown -> R.string.main_connection_unknown
    }

/** 画面のテストが下の帯と左端の縦の帯のどちらが表示されているかを見分けるタグ. */
internal const val TAB_BAR_TAG = "tab_bar"
internal const val TAB_RAIL_TAG = "tab_rail"

/** 行き先の移り変わりのフェードの長さ. NavHost の既定の長さと同じ. */
private const val NAV_FADE_MILLIS = 700


/**
 * 上の帯. 今のタブの画面の名前 ([title]), 「ML-Studio との接続」のボタン, 設定のアイコンを並べる.
 * 画面の名前をタブの頭でなくこの帯の 1 行に置くのは, 縦向きで上の帯が画面の頭を取りすぎないため (題の行を 1 つ減らす).
 *
 * 「ML-Studio との接続」のボタンは, 中に接続の状態 ([connection]) を状態のチップで表示する. どのタブを開いても,
 * ML-Studio に届いているかが上の帯で分かるようにするため. 読み上げは「ML-Studio との接続: 接続中」の形で,
 * 何のボタンかと今の状態を続けて読む.
 *
 * 3 つが 1 行に収まらない幅 (文字を大きくした端末や狭い画面) では, ボタンを名前の下の行へ回す.
 * 収まるかは, 名前とボタンの文字を実際の文字の大きさで測った幅に, 左右の余白と設定のアイコン (48dp) を加えて決める
 * (文字の倍率だけで決めると, 幅の広い端末で無駄に回し, 狭い端末で回し損ねるため).
 * 下の行はシステムの帯と切り欠きの横の余白を避ける (横向きで切り欠きに隠れないため).
 * 読み上げの順は, 回しても「名前, 接続, 設定」のまま (`TopAppBar` は使わず, 全体を 1 つの `isTraversalGroup` にして, 名前, ボタン, 設定のアイコンを直下に置き, 通しの `traversalIndex` を付ける.
 * `TopAppBar` は中身を自分の group に入れるので, 下の行へ回したボタンが group の外になり, 順を保てないため).
 */
@Composable
internal fun MainTopBar(
    title: String,
    useRail: Boolean,
    onOpenConnect: () -> Unit,
    onOpenSettings: () -> Unit,
    connection: ConnectionState = ConnectionState.Unknown,
) {
    val stateWord = stringResource(connection.label())
    val connectSpoken = stringResource(R.string.main_connection_spoken, stateWord)
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val titleStyle = MaterialTheme.typography.titleLarge
    // 状態のチップの文字は太字の labelLarge
    val chipStyle = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
    // 横の余白. 名前の左 16dp, ボタンの内側の左右 4dp ずつ, チップの内側の左右 8dp ずつと印 16dp と間 4dp,
    // 設定のアイコン 48dp, 右の余白 4dp
    val needed = with(density) {
        measurer.measure(title, titleStyle).size.width.toDp() + measurer.measure(stateWord, chipStyle).size.width.toDp()
    } + 16.dp + 8.dp + 36.dp + 48.dp + 4.dp
    val horizontal = if (useRail) WindowInsetsSides.End else WindowInsetsSides.Horizontal
    // 上の帯の中身は, 切り欠きなどの横の余白の分だけ狭い (BoxWithConstraints の幅は余白を含む全幅のため引く)
    val layoutDirection = LocalLayoutDirection.current
    val sideInset = with(density) {
        val sides = TopAppBarDefaults.windowInsets.only(horizontal)
        (sides.getLeft(this, layoutDirection) + sides.getRight(this, layoutDirection)).toDp()
    }
    // 上の帯の余白. 上はステータスバー, 横は切り欠き. 縦の帯 (NavigationRail) を使う幅では, 左は縦の帯が避けるので右だけ
    val barInsets = if (useRail) {
        TopAppBarDefaults.windowInsets.only(WindowInsetsSides.End + WindowInsetsSides.Top)
    } else {
        TopAppBarDefaults.windowInsets
    }
    BoxWithConstraints {
        val stacked = maxWidth - sideInset < needed
        val openConnect = @Composable {
            // ボタンの中は状態のチップにする. チップに枠と余白があるので, ボタンの内側の余白は狭くする.
            // 読み上げは, チップの状態の語だけでなく何のボタンかも伝えるため, 中身の読み上げを消して 1 つの文に置き換える
            TextButton(
                onClick = onOpenConnect,
                contentPadding = PaddingValues(horizontal = 4.dp),
                modifier = Modifier
                    .testTag(CONNECTION_BUTTON_TAG)
                    .clearAndSetSemantics {
                        contentDescription = connectSpoken
                        role = Role.Button
                        traversalIndex = 1f
                        onClick { onOpenConnect(); true }
                    },
            ) {
                StatusChip(meaning = connection.statusMeaning(), text = stateWord, mergeSemantics = false)
            }
        }
        // TopAppBar は使わない. TopAppBar は中身を自分の group (isTraversalGroup) に入れるので,
        // 下の行へ回したボタンが group の外になり, 読み上げの順を名前, 接続, 設定にできないため.
        // 名前, ボタン, 設定のアイコンを同じ group の直下に置き, 通しの traversalIndex を付ける
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .windowInsetsPadding(barInsets)
                .semantics { isTraversalGroup = true },
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    style = titleStyle,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 16.dp)
                        .semantics {
                            heading()
                            traversalIndex = 0f
                        },
                )
                if (!stacked) openConnect()
                // IconButton は 48dp のタップできる大きさを持つ. アイコンだけなので読み上げの名前を付ける
                IconButton(onClick = onOpenSettings, modifier = Modifier.padding(end = 4.dp).semantics { traversalIndex = 2f }) {
                    Icon(
                        painterResource(R.drawable.ic_settings),
                        contentDescription = stringResource(R.string.main_open_settings),
                    )
                }
            }
            if (stacked) {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    openConnect()
                }
            }
        }
    }
}

/** 下のタブの帯. 今のタブにマークを付け, タップしたタブへ移る. 実行中の学習が有れば「学習」に点を付ける ([running]). */
@Composable
private fun MainTabBar(navController: NavHostController, running: RunningState) {
    // 今の行き先. 移るたびに新しい値になり, 帯を描き直す
    val backStackEntry by navController.currentBackStackEntryAsState()
    val destination = backStackEntry?.destination
    NavigationBar(modifier = Modifier.testTag(TAB_BAR_TAG)) {
        MainTab.entries.forEach { tab ->
            val selected = destination.isInTab(tab)
            NavigationBarItem(
                selected = selected,
                onClick = { navController.onTabClick(tab, selected) },
                // 名前を下に表示するので, アイコンの読み上げの名前は付けない (同じ名前を 2 度読ませないため)
                icon = { TabIcon(tab, running) },
                label = { TabLabel(tab, running) },
            )
        }
    }
}

/**
 * 左端の縦のタブの帯 (NavigationRail). 高さの低い画面 (横向きの電話など) で 4 つのタブが収まらないときは縦にスクロールできる. 横向きの電話や大きな画面で, 下の帯の代わりに表示する.
 * 横向きでは高さが足りず, 下の帯が画面の高さを使ってしまうので, 縦に並べて高さを空ける.
 * 中身とタップしたときの動きは [MainTabBar] と同じ.
 */
@Composable
private fun MainTabRail(navController: NavHostController, running: RunningState) {
    val backStackEntry by navController.currentBackStackEntryAsState()
    val destination = backStackEntry?.destination
    NavigationRail(modifier = Modifier.testTag(TAB_RAIL_TAG)) {
        // 背景は画面の高さまで伸ばし, 項目の並びだけを縦にスクロールできる. weight(1f) は帯の残りの高さを使う指定
        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            MainTab.entries.forEach { tab ->
                val selected = destination.isInTab(tab)
                NavigationRailItem(
                    selected = selected,
                    onClick = { navController.onTabClick(tab, selected) },
                    icon = { TabIcon(tab, running) },
                    label = { TabLabel(tab, running) },
                )
            }
        }
    }
}

/**
 * アプリが画面に出ている間 (`RESUMED`), すぐに 1 回と, その後は [AUTO_REFRESH_MS] (学習のタブの自動の再読み込みと同じ 30 秒) ごとに
 * [check] を呼ぶ. [active] が偽の間は呼ばない.
 *
 * `repeatOnLifecycle` は, アプリが画面に戻るたびに中を初めから動かし, 画面から外れると止める. そのため, 起動したとき,
 * 他のアプリから戻ったとき, 学習のタブから他のタブへ移ったときに, すぐに読み直す. 画面に出ていない間は読まない
 * (通信とバッテリーを使わないため).
 * 学習が動いていなくても読み続ける (Mac で学習を始めたことを, 学習のタブを開かずに点で知るため).
 */
@Composable
private fun RunningCheckEffect(active: Boolean, check: suspend () -> Unit) {
    val latest by rememberUpdatedState(check)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, active) {
        if (!active) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                latest()
                delay(AUTO_REFRESH_MS)
            }
        }
    }
}

/**
 * タブのアイコン. 実行中の学習が有るときは, 「学習」のアイコンの右上に状態の印の「動いている」(● 主色) を小さく付ける.
 * 外出先で, 学習のタブを開かずに学習が動いているかを知るため. 有るか分からないときは付けない.
 *
 * `BadgedBox` は Material 3 の, アイコンの角に小さな印を重ねる部品. 印は色と形だけなので, 読み上げは [TabLabel] が伝える.
 */
@Composable
private fun TabIcon(tab: MainTab, running: RunningState) {
    if (tab != MainTab.Training || running != RunningState.Running) {
        Icon(painterResource(tab.icon), contentDescription = null)
        return
    }
    BadgedBox(
        badge = { StatusMark(StatusMeaning.Active, modifier = Modifier.size(RUNNING_DOT_SIZE).testTag(RUNNING_DOT_TAG)) },
    ) {
        Icon(painterResource(tab.icon), contentDescription = null)
    }
}

/**
 * タブの名前. 実行中の学習が有るときは, 「学習」の読み上げを「学習、実行中の学習があります」にする (点を色と形だけで伝えないため).
 * 読み上げの文は名前に付ける. タブの帯の項目は, 名前があるとアイコンの読み上げを消すため.
 */
@Composable
private fun TabLabel(tab: MainTab, running: RunningState) {
    val name = stringResource(tab.label)
    val spoken = stringResource(R.string.tab_training_running, name)
    Text(
        text = name,
        modifier = if (tab == MainTab.Training && running == RunningState.Running) {
            Modifier.semantics { contentDescription = spoken }
        } else {
            Modifier
        },
    )
}

/** 「学習」のタブの実行中の点の大きさ. アイコン (24dp) の角に重ねても, アイコンの形が読める大きさにする. */
private val RUNNING_DOT_SIZE = 10.dp

/** 「学習」のタブの実行中の点の testTag. 画面のテストが点の有無を探す. */
internal const val RUNNING_DOT_TAG = "running_dot"

/** [destination] がタブ [tab] の内か. 結果のタブは詳細も内とし, 詳細でも帯は「結果」を選んだままにする. */
private fun NavDestination?.isInTab(tab: MainTab): Boolean =
    // hierarchy は行き先とその親の並び. 行き先の型 (route::class) で今のタブかを見る
    if (tab == MainTab.Results) {
        isResultsArea()
    } else {
        this?.hierarchy?.any { it.hasRoute(tab.route::class) } == true
    }

/** タブのアイコンをタップしたとき. 開いているタブをもう一度タップすると, そのタブの最初の画面へ戻す (結果の詳細から一覧へ戻れるように). */
private fun NavHostController.onTabClick(tab: MainTab, selected: Boolean) {
    if (selected) popBackStack(tab.route, inclusive = false) else openTab(tab)
}

/**
 * 広い幅の結果のタブ. 左に一覧, 右に選んだ結果の詳細を並べる. 結果を選んでいなければ右に案内を表示する.
 *
 * 一覧は結果を選ぶたびに作り直さない. 選ぶと行き先が結果のタブから詳細に替わるが, スクロール位置は [listScroll] で引き継ぐ.
 * 読み上げは左の一覧から右の詳細の順に進む (見出しの移動も同じ順).
 *
 * @param detailId 右に表示する結果の識別子. 選んでいなければ null
 * @param onOpenCurve 詳細の「元の学習の loss 曲線」をタップしたとき (ジョブの識別子)
 * @param listScroll 一覧のスクロール位置
 * @param skipInitialRefresh 一覧を最初に表示するときの再読み込みを省くか (結果のタブの中で結果を選んだときだけ true)
 */
@Composable
private fun ResultsPanes(
    viewModel: ResultsViewModel,
    problemName: String,
    problemId: String,
    detailId: String?,
    acknowledged: Set<String>,
    onAcknowledge: (String) -> Unit,
    filter: ResultsFilter,
    onFilterChange: (ResultsFilter) -> Unit,
    onOpenDetail: (String) -> Unit,
    onDetailHidden: () -> Unit,
    onOpenConnect: () -> Unit,
    onOpenCurve: (String) -> Unit,
    listScroll: ScrollState,
    skipInitialRefresh: Boolean,
) {
    // 絞り込みで右に表示している結果が一覧から隠れたら, 右は案内に戻す (一覧に無い結果の詳細を表示し続けないため).
    // 一覧がまだ読めていないあいだは, 詳細が自分で読むので隠さない
    val listState by viewModel.state.collectAsStateWithLifecycle()
    val shownDetailId = detailId?.takeUnless { id ->
        val loaded = listState.value ?: listState.snapshot?.value
        val result = loaded?.firstOrNull { it.id == id }
        result != null && !filter.matches(result)
    }
    // 履歴も一覧へ戻す (戻る操作をしても見た目が変わらない状態を作らないため)
    LaunchedEffect(detailId, shownDetailId) { if (detailId != null && shownDetailId == null) onDetailHidden() }
    Row(modifier = Modifier.fillMaxSize()) {
        Box(modifier = Modifier.weight(1f).fillMaxHeight().semantics { isTraversalGroup = true; traversalIndex = 0f }) {
            ResultsScreen(
                viewModel = viewModel,
                problemName = problemName,
                onOpenConnect = onOpenConnect,
                acknowledged = acknowledged,
                onAcknowledge = onAcknowledge,
                onOpenDetail = onOpenDetail,
                scrollState = listScroll,
                selectedId = shownDetailId,
                filter = filter,
                onFilterChange = onFilterChange,
                // 結果を選ぶたびに行き先が替わり, 一覧の画面も作り直される. 結果のタブの中の移り変わりでは再読み込みせず,
                // 他のタブから入ったときは (詳細を選んだまま戻ったときも) 再読み込みする
                skipInitialRefresh = skipInitialRefresh,
            )
        }
        VerticalDivider()
        Box(modifier = Modifier.weight(1f).fillMaxHeight().semantics { isTraversalGroup = true; traversalIndex = 1f }) {
            if (shownDetailId == null) {
                ResultDetailPlaceholder()
            } else {
                ResultDetailScreen(
                    viewModel = viewModel,
                    resultId = shownDetailId,
                    problemName = problemName,
                    problemId = problemId,
                    acknowledged = acknowledged,
                    onAcknowledge = onAcknowledge,
                    // 一覧が横に見えているので「結果の一覧へ戻る」は表示しない
                    showBack = false,
                    onBack = {},
                    onOpenConnect = onOpenConnect,
                    onOpenCurve = onOpenCurve,
                )
            }
        }
    }
}

/** 広い幅で結果を選んでいないときの, 右の欄. 見出しと案内を表示する. */
@Composable
private fun ResultDetailPlaceholder() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        ScreenHeading(stringResource(R.string.results_detail_title))
        Text(stringResource(R.string.results_pick_detail), style = MaterialTheme.typography.bodyLarge)
    }
}

/** 移り変わりの前と後の行き先が, どちらも結果のタブの内 (一覧と詳細の間) か. */
private fun AnimatedContentTransitionScope<NavBackStackEntry>.withinResults(): Boolean =
    initialState.destination.isResultsArea() && targetState.destination.isResultsArea()

/** 結果のタブの内 (一覧か詳細) か. 詳細でも下の帯は「結果」を選んだままにし, 離れたときの隠し直しも同じ範囲で行う. */
private fun NavDestination?.isResultsArea(): Boolean =
    this?.hierarchy?.any { it.hasRoute(ResultsRoute::class) || it.hasRoute(ResultDetailRoute::class) } == true

/**
 * タブ [tab] へ移る.
 *
 * タブをタップするたびに履歴を積むと「戻る」でタブを逆にたどることになるので, 最初のタブより上の履歴を外す.
 * 外すときにタブの状態 (スクロール位置など) を保存し ([saveState]), 戻ってきたときに戻す ([restoreState]).
 */
internal fun NavHostController.openTab(tab: MainTab) {
    navigate(tab.route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        // 今のタブをもう一度タップしても, 同じ画面を重ねない
        launchSingleTop = true
        restoreState = true
    }
}

/**
 * 学習のタブで問題を選んでいないときの画面. 全ての問題の実行中の学習, 問題を選ぶ案内の順に表示する.
 * 実行中の学習は問題を選ばなくても見られるので, 選んでいなくても表示する. 見えるたびとスワイプしたときに再読み込みする.
 * 実行中の学習がある間は, 見えている間だけ決まった間隔でも再読み込みする ([AutoRefreshEffect]).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TrainingPlaceholder(
    runningJobs: RunningJobsViewModel,
    onOpen: (RunningJob) -> Unit,
    onOpenConnect: () -> Unit,
) {
    val state by runningJobs.state.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { runningJobs.refresh() }
    // 実行中の学習がある間は, 決まった間隔で再読み込みする (学習のタブで問題を選んでいるときと同じ)
    AutoRefreshEffect(active = needsAutoRefresh(jobs = null, running = state), intervalMs = AUTO_REFRESH_MS) { runningJobs.refresh() }
    RefreshableColumn(
        refreshing = state.loading && (state.value != null || state.snapshot != null),
        onRefresh = runningJobs::refresh,
    ) {
        // 画面の名前は上の帯に出すので, ここには置かない
        RunningJobsSection(viewModel = runningJobs, onOpen = onOpen, onOpenConnect = onOpenConnect)
        Text(text = stringResource(R.string.main_no_problem), style = MaterialTheme.typography.bodyLarge)
    }
}

/**
 * 選んだ問題が必要なタブで, 問題を選んでいないときの画面. 選んだ問題の名前 (選んでいなければ選ぶ案内) を表示する.
 * 画面の名前は上の帯 ([MainTopBar]) が出す.
 *
 * @param selected 問題のタブで選んだ問題
 */
@Composable
private fun TabPlaceholder(selected: SelectedProblem?) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // 画面の名前は上の帯に出すので, ここには置かない
        Text(
            text = if (selected != null) {
                stringResource(R.string.main_selected_problem, selected.name)
            } else {
                stringResource(R.string.main_no_problem)
            },
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}

/**
 * Android Studio で見た目を確認するためのプレビュー. アプリには表示されない.
 * 接続した後の画面の全体は通信の層と保存を作るので, プレビューでは問題を選んだ後のタブの画面だけを表示する.
 */
@Preview(showBackground = true)
@Composable
private fun TabPlaceholderPreview() {
    MLMobileTheme {
        TabPlaceholder(SelectedProblem(id = "a1b2c3d4e5f6", name = "解約の引き止め"))
    }
}

/** 保存した接続先の問題の一覧から, 識別子 [id] の問題の名前を取得する. 読めない, 問題が無い, 名前が空のときは null. */
private suspend fun StudioClient.findProblemName(id: String): String? =
    (fetchProblems() as? ApiResult.Ok)?.value
        ?.firstOrNull { it.id == id }
        ?.name
        ?.takeUnless { it.isBlank() }
