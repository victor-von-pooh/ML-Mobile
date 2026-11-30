package io.github.victor_von_pooh.mlmobile.ui.main

import androidx.compose.ui.semantics.SemanticsProperties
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

    private fun show() {
        composeRule.setContent {
            MLMobileTheme {
                MainScreen(onOpenConnect = { openedConnect++ })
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
                MainScreen(onOpenConnect = {}, navController = navController)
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
    fun opensConnect() {
        show()

        composeRule.onNodeWithText("殻との接続").performClick()

        assertEquals(1, openedConnect)
    }
}
