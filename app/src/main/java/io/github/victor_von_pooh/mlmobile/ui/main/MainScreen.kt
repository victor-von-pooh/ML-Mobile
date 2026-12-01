package io.github.victor_von_pooh.mlmobile.ui.main

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import androidx.navigation.NavDestination
import io.github.victor_von_pooh.mlmobile.AppContainer
import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.data.fetchProblems
import io.github.victor_von_pooh.mlmobile.data.ApiResult
import io.github.victor_von_pooh.mlmobile.data.StudioClient
import io.github.victor_von_pooh.mlmobile.navigation.PhotoRoute
import io.github.victor_von_pooh.mlmobile.navigation.ProblemsRoute
import io.github.victor_von_pooh.mlmobile.navigation.ResultDetailRoute
import io.github.victor_von_pooh.mlmobile.navigation.ResultsRoute
import io.github.victor_von_pooh.mlmobile.navigation.TabRoute
import io.github.victor_von_pooh.mlmobile.navigation.TrainingRoute
import io.github.victor_von_pooh.mlmobile.notification.TrainingOpenRequests
import io.github.victor_von_pooh.mlmobile.shortcut.ShortcutRequests
import io.github.victor_von_pooh.mlmobile.shortcut.rememberedProblemOf
import io.github.victor_von_pooh.mlmobile.ui.notification.NotificationPermissionGate
import io.github.victor_von_pooh.mlmobile.ui.common.ScreenHeading
import io.github.victor_von_pooh.mlmobile.ui.problems.ProblemsScreen
import io.github.victor_von_pooh.mlmobile.ui.problems.ProblemsViewModel
import io.github.victor_von_pooh.mlmobile.ui.photo.PhotoScreen
import io.github.victor_von_pooh.mlmobile.ui.photo.PhotoViewModel
import io.github.victor_von_pooh.mlmobile.ui.results.ResultDetailScreen
import io.github.victor_von_pooh.mlmobile.ui.results.ResultsScreen
import io.github.victor_von_pooh.mlmobile.ui.results.ResultsViewModel
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme
import io.github.victor_von_pooh.mlmobile.ui.training.CurveViewModel
import io.github.victor_von_pooh.mlmobile.ui.training.TrainingScreen
import io.github.victor_von_pooh.mlmobile.ui.training.TrainingViewModel
import kotlin.coroutines.cancellation.CancellationException

/**
 * 下のタブ 1 つ分の決まり.
 *
 * `enum class` は決まった数の値だけを持つ型. タブの並びはこの順に出る.
 *
 * @property route タブの行き先 (navigation/Routes.kt の [TabRoute] の仲間)
 * @property label 下のタブに出す短い名前
 * @property title タブの画面の見出し (画面の名前)
 * @property icon 下のタブの印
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
 * つながった後の画面. 上の帯 (アプリの名前と「殻との接続」) と下のタブを持ち, 間にタブの画面を出す.
 *
 * タブの間の移り変わりは, この画面の中の NavHost (中の行き先) で行う. 外の NavHost
 * (殻との接続とこの画面) と分けるのは, 上と下の帯をタブを移っても描き直さずに置いたままにするため.
 *
 * 選んだ問題は [MainViewModel] が持ち, 全てのタブに渡す. 問題のタブで選ぶと, 学習, 結果, 写真のタブが選んだ問題の名前を出す.
 *
 * @param container 画面が使う物 (通信の層と保存). タブの画面の ViewModel の作り方に渡す
 * @param onOpenConnect 殻との接続の画面を開くとき (上の帯の「殻との接続」と, トークンが合わないときの案内)
 * @param onOpenSettings 設定の画面を開くとき (上の帯の歯車)
 * @param openRequests 通知を押して開いたときの頼みの置き場. 頼みが来たら, その問題を選んで学習のタブを開く
 * @param shortcutRequests アイコンの長押しのショートカットの頼みの置き場. 頼みが来たら, 選んでいる問題はそのままでそのタブを開く
 * @param rememberedProblem ショートカットで開いたときに, 選んでいる問題が空なら戻す問題を読む処理 (既定は端末に覚えた問題. 今のつなぐ先の物だけ).
 *   戻す問題が無ければ null
 * @param findProblemName 問題の識別子から名前を引く処理. 通知に名前が無かったときに使う (引けなければ null).
 *   画面のテストでは決まった名前を返す物を渡せる
 * @param navController タブの行き先の履歴. 既定で新しく作る. 画面のテストでは決まった物を渡せる
 * @param mainViewModel タブの間で共有する様子. 既定では, この画面を出している行き先 (`MainRoute`) に結んだ物を
 *   Android から受け取る (タブを移っても, 画面を回しても同じ物). 画面のテストでは決まった物を渡せる
 * @param problemsViewModelFactory 問題のタブの ViewModel の作り方. 既定は [container] の通信の層で読む物.
 *   画面のテストでは決まった一覧を返す物を渡せる
 * @param trainingViewModelFactory 学習のタブの ViewModel の作り方. 引数は選んだ問題の識別子
 * @param curveViewModelFactory 損失の曲線の ViewModel の作り方. 引数はジョブの識別子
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
    openRequests: TrainingOpenRequests = container.trainingOpenRequests,
    shortcutRequests: ShortcutRequests = container.shortcutRequests,
    rememberedProblem: suspend () -> SelectedProblem? = { rememberedProblemOf(container.widgetStore, container.connectionStore) },
    findProblemName: suspend (String) -> String? = { id -> container.studioClient.findProblemName(id) },
    navController: NavHostController = rememberNavController(),
    mainViewModel: MainViewModel = viewModel(factory = MainViewModel.factory),
    problemsViewModelFactory: ViewModelProvider.Factory = ProblemsViewModel.factory(container),
    trainingViewModelFactory: (String) -> ViewModelProvider.Factory = { TrainingViewModel.factory(container, it) },
    curveViewModelFactory: (String) -> ViewModelProvider.Factory = { CurveViewModel.factory(container, it) },
    resultsViewModelFactory: (String) -> ViewModelProvider.Factory = { ResultsViewModel.factory(container, it) },
    photoViewModelFactory: (String) -> ViewModelProvider.Factory = { PhotoViewModel.factory(container, it) },
) {
    val selected by mainViewModel.selected.collectAsStateWithLifecycle()

    // 通知を押して開いたときは, 通知の問題を選んで学習のタブへ移る. 頼みは受けたら空にする (同じ頼みを繰り返さないため).
    // 通知に名前が無ければ (名前の無い問題か, 通知を出すときに引けなかったとき) 問題の一覧から名前を引き,
    // 引けなければ「-」を出す (識別子は人が読む名前でないため)
    val noName = stringResource(R.string.value_none)
    val openRequest by openRequests.request.collectAsStateWithLifecycle()
    LaunchedEffect(openRequest) {
        val request = openRequest ?: return@LaunchedEffect
        val name = request.problemName ?: findProblemName(request.problemId) ?: noName
        mainViewModel.select(SelectedProblem(request.problemId, name))
        navController.openTab(MainTab.Training)
        openRequests.consume(request)
    }

    // ショートカットで開いたときは, タブを開く. 選んでいる問題は替えず, 空のとき (ランチャーが画面を作り直した後) だけ
    // 端末に覚えた今のつなぐ先の問題を戻す. 戻せなければタブが選ぶ案内を出す
    val shortcutRequest by shortcutRequests.request.collectAsStateWithLifecycle()
    LaunchedEffect(shortcutRequest) {
        val target = shortcutRequest ?: return@LaunchedEffect
        if (mainViewModel.selected.value == null) {
            // 覚えた問題を読めなくても (端末の保存や鍵の一時の失敗), タブは開く. 読めなければ戻さない (選ぶ案内が出る)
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

    // 結果のタブを離れたとき, 承知の上で見た状態を空にする (ML-Provide が別の結果に移ると戻すのと合わせるため).
    // タブの様子は saveState で覚えるので結果の ViewModel はタブを離れても残り, 捨てられることに頼れない.
    // 画面の回転では行き先が変わらないので, 回転では空にならない (ON_STOP などで消すと回転でも消える).
    val currentEntry by navController.currentBackStackEntryAsState()
    val onResultsTab = currentEntry?.destination.isResultsArea()
    // 承知の記憶は MainViewModel が 1 か所に持つので, 問題ごとの結果の ViewModel がどれだけ残っていても全て消える.
    // 問題を替えたときは MainViewModel.select が消す
    val acknowledged by mainViewModel.acknowledged.collectAsStateWithLifecycle()
    // 結果のタブの内から外へ移ったときだけ消す (画面を作り直した直後の最初の「外」では, 回転で残した記憶を消さない)
    var wasOnResults by remember { mutableStateOf(false) }
    LaunchedEffect(onResultsTab) {
        if (wasOnResults && !onResultsTab) mainViewModel.clearAcknowledged()
        wasOnResults = onResultsTab
    }
    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                actions = {
                    TextButton(onClick = onOpenConnect) {
                        Text(stringResource(R.string.main_open_connect))
                    }
                    // IconButton は 48dp の押せる大きさを持つ. 印だけなので読み上げの名前を付ける
                    IconButton(onClick = onOpenSettings) {
                        Icon(
                            painterResource(R.drawable.ic_settings),
                            contentDescription = stringResource(R.string.main_open_settings),
                        )
                    }
                },
            )
        },
        bottomBar = { MainTabBar(navController) },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = ProblemsRoute,
            // innerPadding は上と下の帯の分の余白. タブの画面がその下に隠れないように使う
            modifier = Modifier.padding(innerPadding),
        ) {
            composable<ProblemsRoute> {
                // ここで viewModel() を呼ぶと, タブの行き先 (ProblemsRoute) に結んだ ViewModel が返る.
                // タブを移るときは様子を覚えるので, 戻ってきたときは前の一覧を出したまま読み直す
                val problemsViewModel: ProblemsViewModel = viewModel(factory = problemsViewModelFactory)
                ProblemsScreen(
                    viewModel = problemsViewModel,
                    selectedId = selected?.id,
                    onSelect = { mainViewModel.select(SelectedProblem.of(it)) },
                    onLoaded = mainViewModel::update,
                    onOpenConnect = onOpenConnect,
                )
            }
            composable<TrainingRoute> {
                // 学習のタブの上に通知の許可の部品を置く. 許されていれば何も出ない
                Column {
                    NotificationPermissionGate()
                    // weight(1f) は, 上の部品が使った残りの高さを全て使う印 (学習の一覧が引いて読み直せる高さを持つため)
                    Box(modifier = Modifier.weight(1f)) {
                        val problem = selected
                        if (problem == null) {
                            // 問題を選んでいなければ, 問題のタブで選ぶ案内を出す
                            TabPlaceholder(MainTab.Training, null)
                        } else {
                            // 問題を選び替えたら画面ごと作り直す. 画面は ON_RESUME で読むため, 同じ構成のまま ViewModel だけ
                            // 替えても (すでに RESUMED なので) 読み直しの合図が来ない. 通知から別の問題の学習のタブへ移るときに起こる
                            key(problem.id) {
                                // key に問題の識別子を付けるので, 問題を選び替えると別の ViewModel (別の一覧) になる
                                val trainingViewModel: TrainingViewModel = viewModel(
                                    key = "training-${problem.id}",
                                    factory = trainingViewModelFactory(problem.id),
                                )
                                TrainingScreen(
                                    viewModel = trainingViewModel,
                                    problemName = problem.name,
                                    curveViewModelFactory = curveViewModelFactory,
                                    onOpenConnect = onOpenConnect,
                                )
                            }
                        }
                    }
                }
            }
            composable<ResultsRoute> {
                val problem = selected
                if (problem == null) {
                    TabPlaceholder(MainTab.Results, null)
                } else {
                    // 学習のタブと同じく, 問題ごとに画面と ViewModel を作り直す
                    key(problem.id) {
                        val resultsViewModel: ResultsViewModel = viewModel(
                            key = "results-${problem.id}",
                            factory = resultsViewModelFactory(problem.id),
                        )
                        ResultsScreen(
                            viewModel = resultsViewModel,
                            problemName = problem.name,
                            onOpenConnect = onOpenConnect,
                            acknowledged = acknowledged,
                            onAcknowledge = mainViewModel::acknowledge,
                            onOpenDetail = {
                                // launchSingleTop は, 二度押しで同じ詳細を重ねないため
                                navController.navigate(ResultDetailRoute(it, problem.id)) { launchSingleTop = true }
                            },
                        )
                    }
                }
            }
            // 結果 1 件の詳細. 結果のタブの上に重ねる (戻ると一覧が残っていて, 流した位置も保たれる)
            composable<ResultDetailRoute> { entry ->
                val route: ResultDetailRoute = entry.toRoute()
                val problem = selected
                if (problem == null) {
                    TabPlaceholder(MainTab.Results, null)
                } else {
                    key(problem.id) {
                        // 一覧の ViewModel は履歴の下にある結果のタブの行き先に結んであるので, その持ち主を指して取り出す
                        // (一覧と同じ ViewModel を使い, 読めた一覧と承知の上で見た状態を分けないため).
                        // 履歴に無ければ別の ViewModel を黙って作らず, 詳細を閉じる
                        val resultsEntry = remember(entry) {
                            runCatching { navController.getBackStackEntry(ResultsRoute) }.getOrNull()
                        }
                        if (resultsEntry == null || route.problemId != problem.id) {
                            // タブの様子を戻したときに, 開いた後で問題が替わっていた詳細は出さず, 一覧から始める
                            LaunchedEffect(entry) { navController.popBackStack(ResultsRoute, inclusive = false) }
                        } else {
                            val resultsViewModel: ResultsViewModel = viewModel(
                                viewModelStoreOwner = resultsEntry,
                                key = "results-${problem.id}",
                                factory = resultsViewModelFactory(problem.id),
                            )
                            ResultDetailScreen(
                                viewModel = resultsViewModel,
                                resultId = route.id,
                                problemName = problem.name,
                                problemId = problem.id,
                                acknowledged = acknowledged,
                                onAcknowledge = mainViewModel::acknowledge,
                                onBack = { navController.popBackStack(ResultsRoute, inclusive = false) },
                                onOpenConnect = onOpenConnect,
                            )
                        }
                    }
                }
            }
            composable<PhotoRoute> {
                val problem = selected
                if (problem == null) {
                    TabPlaceholder(MainTab.Photo, null)
                } else {
                    // 問題を選び替えたら画面ごと作り直す. 写真の画面は ON_RESUME で一式を読むため, 同じ構成のまま
                    // ViewModel だけ替えても (すでに RESUMED なので) 読み直しの合図が来ず, 新しい問題の一式を読まない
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
                            onOpenConnect = onOpenConnect,
                        )
                    }
                }
            }
        }
    }
}

/** 下のタブの帯. 今のタブに印を付け, 押したタブへ移る. */
@Composable
private fun MainTabBar(navController: NavHostController) {
    // 今の行き先. 移るたびに新しい値になり, 帯を描き直す
    val backStackEntry by navController.currentBackStackEntryAsState()
    val destination = backStackEntry?.destination
    NavigationBar {
        MainTab.entries.forEach { tab ->
            // hierarchy は行き先とその親の並び. 行き先の型 (route::class) で今のタブかを見る
            val selected = if (tab == MainTab.Results) {
                destination.isResultsArea()
            } else {
                destination?.hierarchy?.any { it.hasRoute(tab.route::class) } == true
            }
            NavigationBarItem(
                selected = selected,
                // 開いているタブをもう一度押すと, そのタブの最初の画面へ戻す (結果の詳細から一覧へ戻れるように)
                onClick = { if (selected) navController.popBackStack(tab.route, inclusive = false) else navController.openTab(tab) },
                // 名前を下に出すので, 印の読み上げの名前は付けない (同じ名前を 2 度読ませないため)
                icon = { Icon(painterResource(tab.icon), contentDescription = null) },
                label = { Text(stringResource(tab.label)) },
            )
        }
    }
}

/** 結果のタブの内 (一覧か詳細) か. 詳細でも下の帯は「結果」を選んだままにし, 離れたときの隠し直しも同じ範囲で行う. */
private fun NavDestination?.isResultsArea(): Boolean =
    this?.hierarchy?.any { it.hasRoute(ResultsRoute::class) || it.hasRoute(ResultDetailRoute::class) } == true

/**
 * タブ [tab] へ移る.
 *
 * タブを押すたびに履歴を積むと「戻る」でタブを逆にたどることになるので, 最初のタブより上の履歴を外す.
 * 外すときにタブの様子 (流した位置など) を覚え ([saveState]), 戻ってきたときに戻す ([restoreState]).
 */
internal fun NavHostController.openTab(tab: MainTab) {
    navigate(tab.route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        // 今のタブをもう一度押しても, 同じ画面を重ねない
        launchSingleTop = true
        restoreState = true
    }
}

/**
 * 選んだ問題が要るタブで, 問題を選んでいないときの画面. 見出しと, 選んだ問題の名前 (選んでいなければ選ぶ案内) を出す.
 *
 * @param selected 問題のタブで選んだ問題
 */
@Composable
private fun TabPlaceholder(tab: MainTab, selected: SelectedProblem?) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        ScreenHeading(stringResource(tab.title))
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
 * Android Studio で見た目を確かめるための下書き. アプリには出ない.
 * つながった後の画面の全体は通信の層と保存を作るので, 下書きでは問題を選んだ後のタブの画面だけを出す.
 */
@Preview(showBackground = true)
@Composable
private fun TabPlaceholderPreview() {
    MLMobileTheme {
        TabPlaceholder(MainTab.Training, SelectedProblem(id = "a1b2c3d4e5f6", name = "解約の引き止め"))
    }
}

/** 覚えたつなぐ先の問題の一覧から, 識別子 [id] の問題の名前を引く. 読めない, 問題が無い, 名前が空のときは null. */
private suspend fun StudioClient.findProblemName(id: String): String? =
    (fetchProblems() as? ApiResult.Ok)?.value
        ?.firstOrNull { it.id == id }
        ?.name
        ?.takeUnless { it.isBlank() }
