package io.github.victor_von_pooh.mlmobile.ui.main

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.lifecycle.SavedStateHandle
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.ComposeNavigator
import androidx.navigation.testing.TestNavHostController
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.victor_von_pooh.mlmobile.AppContainer
import io.github.victor_von_pooh.mlmobile.navigation.ProblemsRoute
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** つながった後の画面 (上の帯と下のタブ) のテスト. */
@RunWith(AndroidJUnit4::class)
class MainScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    private var openedConnect = 0

    /** 画面が使う物. 覚えたつなぐ先が無ければ, 問題のタブは「つなぐ先がありません」を出す. */
    private val container = AppContainer(InstrumentationRegistry.getInstrumentation().targetContext)

    private fun show(mainViewModel: MainViewModel = MainViewModel(SavedStateHandle())) {
        composeRule.setContent {
            MLMobileTheme {
                MainScreen(container = container, onOpenConnect = { openedConnect++ }, mainViewModel = mainViewModel)
            }
        }
    }

    @Test
    fun startsAtProblemsTab() {
        show()

        composeRule.onNodeWithText("ML Studio").assertIsDisplayed()
        composeRule.onNodeWithText("問題の一覧と進み")
            .assertIsDisplayed()
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        composeRule.onNodeWithText("問題").assertIsSelected()
        composeRule.onNodeWithText("学習").assertIsNotSelected()
    }

    @Test
    fun switchesTabs() {
        show()

        // タブを押すと, その画面の見出しが出て, 押したタブに印が付く
        val tabs = listOf(
            "学習" to "学習の進み具合",
            "結果" to "結果の要約",
            "写真" to "写真で推論",
            "問題" to "問題の一覧と進み",
        )
        for ((tab, title) in tabs) {
            composeRule.onNodeWithText(tab).performClick()

            composeRule.onNodeWithText(title)
                .assertIsDisplayed()
                .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
            composeRule.onNodeWithText(tab).assertIsSelected()
        }
    }

    @Test
    fun everyTabHasScreen() {
        // MainTab の全ての行き先が NavHost に結んであり, 各タブの見出しが出る.
        // 移った後の「戻る」の先は最初のタブだけ (タブを逆にたどらない)
        lateinit var navController: TestNavHostController
        composeRule.setContent {
            navController = TestNavHostController(LocalContext.current).apply {
                navigatorProvider.addNavigator(ComposeNavigator())
            }
            MLMobileTheme {
                MainScreen(container = container, onOpenConnect = {}, navController = navController)
            }
        }
        val context = InstrumentationRegistry.getInstrumentation().targetContext

        for (tab in MainTab.entries.reversed()) {
            composeRule.runOnIdle { navController.openTab(tab) }

            composeRule.onNodeWithText(context.getString(tab.title)).assertIsDisplayed()
            assertTrue(navController.currentDestination!!.hasRoute(tab.route::class))
            val previous = navController.previousBackStackEntry
            if (tab == MainTab.Problems) {
                assertNull(previous)
            } else {
                assertTrue(previous!!.destination.hasRoute<ProblemsRoute>())
            }
        }
    }

    @Test
    fun sharesSelectedProblemWithOtherTabs() {
        val mainViewModel = MainViewModel(SavedStateHandle())
        show(mainViewModel)

        // 選ぶ前は, 問題のタブで選ぶように案内する
        composeRule.onNodeWithText("学習").performClick()
        composeRule.onNodeWithText("問題のタブで問題を選んでください").assertIsDisplayed()

        // 問題のタブで選んだ問題 (ここでは ViewModel に直に選ばせる) を, 他のタブが名前で出す
        composeRule.runOnIdle { mainViewModel.select(SelectedProblem("a1b2c3d4e5f6", "解約の引き止め")) }
        for (tab in listOf("学習", "結果", "写真")) {
            composeRule.onNodeWithText(tab).performClick()
            composeRule.onNodeWithText("問題: 解約の引き止め").assertIsDisplayed()
        }
    }

    @Test
    fun opensConnect() {
        show()

        composeRule.onNodeWithText("殻との接続").performClick()

        assertEquals(1, openedConnect)
    }
}
