package io.github.victor_von_pooh.mlmobile.ui.main

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.navigation.PhotoRoute
import io.github.victor_von_pooh.mlmobile.navigation.ProblemsRoute
import io.github.victor_von_pooh.mlmobile.navigation.ResultsRoute
import io.github.victor_von_pooh.mlmobile.navigation.TabRoute
import io.github.victor_von_pooh.mlmobile.navigation.TrainingRoute
import io.github.victor_von_pooh.mlmobile.ui.common.ScreenHeading
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme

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
 * @param onOpenConnect 殻との接続の画面を開くとき (上の帯の「殻との接続」と, トークンが合わないときの案内)
 * @param navController タブの行き先の履歴. 既定で新しく作る. 画面のテストでは決まった物を渡せる
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    onOpenConnect: () -> Unit,
    modifier: Modifier = Modifier,
    navController: NavHostController = rememberNavController(),
) {
    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                actions = {
                    TextButton(onClick = onOpenConnect) {
                        Text(stringResource(R.string.main_open_connect))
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
            // 各タブの画面. 今は見出しだけを出す
            composable<ProblemsRoute> { TabPlaceholder(MainTab.Problems) }
            composable<TrainingRoute> { TabPlaceholder(MainTab.Training) }
            composable<ResultsRoute> { TabPlaceholder(MainTab.Results) }
            composable<PhotoRoute> { TabPlaceholder(MainTab.Photo) }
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
            val selected = destination?.hierarchy?.any { it.hasRoute(tab.route::class) } == true
            NavigationBarItem(
                selected = selected,
                onClick = { navController.openTab(tab) },
                // 名前を下に出すので, 印の読み上げの名前は付けない (同じ名前を 2 度読ませないため)
                icon = { Icon(painterResource(tab.icon), contentDescription = null) },
                label = { Text(stringResource(tab.label)) },
            )
        }
    }
}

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

/** 中身をまだ持たないタブの画面. 見出しだけを出す. */
@Composable
private fun TabPlaceholder(tab: MainTab) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
    ) {
        ScreenHeading(stringResource(tab.title))
    }
}

/** Android Studio で見た目を確かめるための下書き. アプリには出ない. */
@Preview(showBackground = true)
@Composable
private fun MainScreenPreview() {
    MLMobileTheme {
        MainScreen(onOpenConnect = {})
    }
}
