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
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme
import org.junit.Assert.assertEquals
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
    fun opensConnect() {
        show()

        composeRule.onNodeWithText("殻との接続").performClick()

        assertEquals(1, openedConnect)
    }
}
