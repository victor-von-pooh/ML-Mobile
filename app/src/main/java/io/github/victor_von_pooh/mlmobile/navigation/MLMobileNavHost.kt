package io.github.victor_von_pooh.mlmobile.navigation

import androidx.compose.runtime.Composable
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import io.github.victor_von_pooh.mlmobile.AppContainer
import io.github.victor_von_pooh.mlmobile.ui.connect.ConnectScreen
import io.github.victor_von_pooh.mlmobile.ui.connect.ConnectViewModel

/**
 * 行き先 (Routes.kt) と画面を結ぶ. 戻る操作の履歴は navController が持つ.
 *
 * @param container 画面が使う物 (通信の層と保存). 画面の ViewModel に引数で渡す
 */
@Composable
fun MLMobileNavHost(container: AppContainer) {
    val navController = rememberNavController()
    NavHost(navController = navController, startDestination = ConnectRoute) {
        composable<ConnectRoute> {
            // viewModel() は, 同じ行き先の間は同じ ViewModel を返す (画面の回転でも作り直さない)
            val viewModel: ConnectViewModel = viewModel(
                factory = ConnectViewModel.factory(container.connectionStore, container.studioApi),
            )
            ConnectScreen(viewModel = viewModel)
        }
    }
}
