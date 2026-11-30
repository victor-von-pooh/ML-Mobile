package io.github.victor_von_pooh.mlmobile.navigation

import androidx.compose.runtime.Composable
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import io.github.victor_von_pooh.mlmobile.AppContainer
import io.github.victor_von_pooh.mlmobile.ui.connect.ConnectScreen
import io.github.victor_von_pooh.mlmobile.ui.connect.ConnectViewModel
import io.github.victor_von_pooh.mlmobile.ui.main.MainScreen
import io.github.victor_von_pooh.mlmobile.ui.settings.SettingsScreen
import io.github.victor_von_pooh.mlmobile.ui.settings.SettingsViewModel

/**
 * 外の行き先 (ML-Studio との接続, つながった後の画面, 設定) と画面を結ぶ. 戻る操作の履歴は navController が持つ.
 *
 * 殻との接続とつながった後の画面は, どちらか 1 つだけを戻る操作の履歴に置く. 片方へ移るときに
 * もう片方を履歴から外す (つなぐ先を消した後に「戻る」で古いつなぐ先の画面に戻らないため).
 * どちらの画面でも「戻る」はアプリを閉じる.
 *
 * @param container 画面が使う物 (通信の層と保存). 画面の ViewModel の作り方に渡す
 */
@Composable
fun MLMobileNavHost(container: AppContainer) {
    val navController = rememberNavController()
    NavHost(navController = navController, startDestination = ConnectRoute()) {
        // composable<型> は, その型の行き先に来たときに出す画面を決める
        composable<ConnectRoute> { backStackEntry ->
            // 行き先の引数は toRoute で型のまま取り出す
            val route: ConnectRoute = backStackEntry.toRoute()
            // viewModel() は, 同じ行き先の間は同じ ViewModel を返す (画面の回転でも作り直さない)
            val viewModel: ConnectViewModel = viewModel(factory = ConnectViewModel.factory(container))
            ConnectScreen(
                viewModel = viewModel,
                autoOpen = route.autoOpen,
                onOpenMain = navController::openMain,
            )
        }
        composable<MainRoute> {
            MainScreen(
                container = container,
                onOpenConnect = navController::openConnect,
                onOpenSettings = { navController.navigate(SettingsRoute) },
            )
        }
        composable<SettingsRoute> {
            val viewModel: SettingsViewModel = viewModel(factory = SettingsViewModel.factory(container))
            SettingsScreen(
                viewModel = viewModel,
                versionName = container.versionName,
                onBack = navController::popBackStack,
                // 解除したら, 設定とつながった後の画面を履歴から外して接続の画面へ移る
                onDisconnected = navController::openConnect,
            )
        }
    }
}

/** つながった後の画面へ移り, 殻との接続の画面を履歴から外す. */
internal fun NavController.openMain() {
    navigate(MainRoute) {
        // popUpTo<型> は, その型の行き先まで履歴を戻す. inclusive = true でその行き先も外す
        popUpTo<ConnectRoute> { inclusive = true }
    }
}

/**
 * 殻との接続の画面へ移り, つながった後の画面を履歴から外す.
 *
 * 移った先では, 覚えたつなぐ先につながってもすぐには戻さない (つなぐ先を見直したり消したりしに来たため).
 * 新しい ViewModel が覚えたつなぐ先を問い合わせ直すので, トークンが合わない (401) ときはその理由が出る.
 */
internal fun NavController.openConnect() {
    navigate(ConnectRoute(autoOpen = false)) {
        popUpTo<MainRoute> { inclusive = true }
    }
}
