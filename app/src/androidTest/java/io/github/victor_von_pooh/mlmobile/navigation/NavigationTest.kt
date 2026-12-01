package io.github.victor_von_pooh.mlmobile.navigation

import androidx.compose.material3.Text
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.ComposeNavigator
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.testing.TestNavHostController
import androidx.navigation.toRoute
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

import io.github.victor_von_pooh.mlmobile.data.VerdictLevel
import io.github.victor_von_pooh.mlmobile.ui.main.MainViewModel
import io.github.victor_von_pooh.mlmobile.ui.results.ResultsFilter

/**
 * 外の行き先 (ML-Studio との接続と, つながった後の画面) の移り方を確かめる.
 *
 * TestNavHostController は, 行き先の履歴をテストから読める navController.
 * 本物の画面は ML-Studio に問い合わせるので, 行き先ごとに文字だけを出す画面を結び, 移り方 (openMain, openConnect など) だけを確かめる.
 * つなぐ先を切り替えたときと削除したときに `MainViewModel` が作り直され, 結果の絞り込みが外れることも確かめる.
 * 本物の `MLMobileNavHost` の持ち主と, 設定の画面からの配線 (`onSwitched` など) は確かめない.
 */
@RunWith(AndroidJUnit4::class)
class NavigationTest {
    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var navController: TestNavHostController

    private fun show() {
        composeRule.setContent {
            navController = TestNavHostController(LocalContext.current).apply {
                // Compose の画面を行き先にする仕組みを足す (本物の NavHost は自分で足す)
                navigatorProvider.addNavigator(ComposeNavigator())
            }
            NavHost(navController = navController, startDestination = ConnectRoute()) {
                composable<ConnectRoute> { Text("接続の画面") }
                composable<MainRoute> { Text("つながった後の画面") }
            }
        }
    }

    @Test
    fun openMainLeavesOnlyMain() {
        show()

        composeRule.runOnIdle { navController.openMain() }

        composeRule.onNodeWithText("つながった後の画面").assertIsDisplayed()
        assertTrue(navController.currentDestination!!.hasRoute<MainRoute>())
        // 戻る先が無い. 「戻る」でアプリが閉じ, ML-Studio との接続の画面には戻らない
        assertNull(navController.previousBackStackEntry)
    }

    @Test
    fun openConnectLeavesOnlyConnectWithoutAutoOpen() {
        show()
        composeRule.runOnIdle { navController.openMain() }

        composeRule.runOnIdle { navController.openConnect() }

        composeRule.onNodeWithText("接続の画面").assertIsDisplayed()
        val entry = navController.currentBackStackEntry!!
        assertTrue(entry.destination.hasRoute<ConnectRoute>())
        // つながった後の画面から来たときは, つながってもすぐには戻さない
        assertEquals(ConnectRoute(autoOpen = false), entry.toRoute<ConnectRoute>())
        assertNull(navController.previousBackStackEntry)
    }

    @Test
    fun switchingConnectionDropsResultsFilter() {
        assertFilterDroppedAfter(NavController::openConnectAndOpen)
    }

    @Test
    fun deletingLastConnectionDropsResultsFilter() {
        assertFilterDroppedAfter(NavController::openConnect)
    }

    private fun assertFilterDroppedAfter(leave: NavController.() -> Unit) {
        var mainViewModel: MainViewModel? = null
        composeRule.setContent {
            navController = TestNavHostController(LocalContext.current).apply {
                navigatorProvider.addNavigator(ComposeNavigator())
            }
            NavHost(navController = navController, startDestination = MainRoute) {
                composable<ConnectRoute> { Text("接続の画面") }
                composable<MainRoute> {
                    // 本物の画面と同じく, MainViewModel は MainRoute の履歴に結ぶ
                    mainViewModel = viewModel(factory = MainViewModel.factory)
                    Text("つながった後の画面")
                }
                composable<SettingsRoute> { Text("設定の画面") }
            }
        }
        val before = composeRule.runOnIdle { mainViewModel!! }
        composeRule.runOnIdle { before.setResultsFilter(ResultsFilter(levels = setOf(VerdictLevel.Bad))) }
        composeRule.runOnIdle { navController.navigate(SettingsRoute) }

        // 設定から, つながった後の画面を外して接続の画面へ移る
        composeRule.runOnIdle { navController.leave() }
        composeRule.onNodeWithText("接続の画面").assertIsDisplayed()
        // つなぎ直してつながった後の画面を開き直す
        composeRule.runOnIdle { navController.openMain() }

        composeRule.onNodeWithText("つながった後の画面").assertIsDisplayed()
        val after = composeRule.runOnIdle { mainViewModel!! }
        assertTrue("MainViewModel が作り直されていない", before !== after)
        assertEquals(ResultsFilter(), after.resultsFilter.value)
    }
}
