package io.github.victor_von_pooh.mlmobile.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import io.github.victor_von_pooh.mlmobile.AppContainer
import io.github.victor_von_pooh.mlmobile.ui.common.LocalScreenNames
import io.github.victor_von_pooh.mlmobile.ui.connect.ConnectScreen
import io.github.victor_von_pooh.mlmobile.ui.connect.ConnectViewModel
import io.github.victor_von_pooh.mlmobile.ui.main.MainScreen
import io.github.victor_von_pooh.mlmobile.ui.settings.SettingsScreen
import io.github.victor_von_pooh.mlmobile.ui.settings.SettingsViewModel

/**
 * 外の行き先 (ML-Studio との接続, 接続した後の画面, 設定) と画面を結ぶ. 戻る操作の履歴は navController が持つ.
 *
 * ML-Studio との接続の画面と, 接続した後の画面は, どちらか 1 つだけを戻る操作の履歴に置く. 片方へ移るときに
 * もう片方を履歴から外す (接続先を消した後に「戻る」で古い接続先の画面に戻らないため).
 * どちらの画面でも「戻る」はアプリを閉じる.
 *
 * 画面が出す名前の表 ([LocalScreenNames]) もここで渡す (ML-Studio から受け取った表. アプリには写しを持たない).
 *
 * @param container 画面が使うもの (通信の層と保存). 画面の ViewModel の作り方に渡す
 */
@Composable
fun MLMobileNavHost(container: AppContainer) {
    // ML-Studio から受け取った名前の表 (GET /names). 全ての画面が読む. 読み直したら全ての画面を描き直す
    val names by container.screenNames.names.collectAsStateWithLifecycle()
    CompositionLocalProvider(LocalScreenNames provides names) {
        val navController = rememberNavController()
        NavHost(navController = navController, startDestination = ConnectRoute()) {
            // composable<型> は, その型の行き先に来たときに表示する画面を決める
            composable<ConnectRoute> { backStackEntry ->
                // 行き先の引数は toRoute で型のまま取り出す
                val route: ConnectRoute = backStackEntry.toRoute()
                // viewModel() は, 同じ行き先の間は同じ ViewModel を返す (画面の回転でも作り直さない)
                val viewModel: ConnectViewModel = viewModel(factory = ConnectViewModel.factory(container))
                ConnectScreen(
                    viewModel = viewModel,
                    autoOpen = route.autoOpen,
                    onOpenMain = navController::openMain,
                    startScanning = route.scan,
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
                    // 最後の 1 件を削除したら, 設定と接続した後の画面を履歴から外して接続の画面へ移る
                    onDisconnected = navController::openConnect,
                    // 切り替えたら, 新しい接続先に接続し直して接続した後の画面を開き直す (選んだ問題などを引き継がない)
                    onSwitched = navController::openConnectAndOpen,
                    onAddStudio = navController::openConnectToScan,
                )
            }
        }
    }
}

/** 接続した後の画面へ移り, ML-Studio との接続の画面を履歴から外す. */
internal fun NavController.openMain() {
    navigate(MainRoute) {
        // popUpTo<型> は, その型の行き先まで履歴を戻す. inclusive = true でその行き先も外す
        popUpTo<ConnectRoute> { inclusive = true }
    }
}

/**
 * ML-Studio との接続の画面へ移り, 接続した後の画面を履歴から外す.
 *
 * 移った先では, 保存した接続先に接続できてもすぐには戻さない (接続先を見直したり消したりしに来たため).
 * 新しい ViewModel が保存した接続先を問い合わせ直すので, トークンが合わない (401) ときはその理由が表示される.
 */
internal fun NavController.openConnect() {
    navigate(ConnectRoute(autoOpen = false)) {
        popUpTo<MainRoute> { inclusive = true }
    }
}

/**
 * 切り替えた接続先に接続し直し, 接続できたら接続した後の画面へ進む.
 * 接続した後の画面を履歴から外すので, 選んだ問題や承知の記憶は新しい画面で空から始まる.
 */
internal fun NavController.openConnectAndOpen() {
    navigate(ConnectRoute(autoOpen = true)) {
        popUpTo<MainRoute> { inclusive = true }
    }
}

/** 新しい ML-Studio を追加するため, QR コードを読み取る接続の画面へ移る (接続した後の画面は履歴から外す). */
internal fun NavController.openConnectToScan() {
    navigate(ConnectRoute(autoOpen = false, scan = true)) {
        popUpTo<MainRoute> { inclusive = true }
    }
}
