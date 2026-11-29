package io.github.victor_von_pooh.mlmobile.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import io.github.victor_von_pooh.mlmobile.ui.connect.ConnectScreen

/** 行き先 (Routes.kt) と画面を結ぶ. 戻る操作の履歴は navController が持つ. */
@Composable
fun MLMobileNavHost() {
    val navController = rememberNavController()
    NavHost(navController = navController, startDestination = ConnectRoute) {
        composable<ConnectRoute> {
            ConnectScreen()
        }
    }
}
