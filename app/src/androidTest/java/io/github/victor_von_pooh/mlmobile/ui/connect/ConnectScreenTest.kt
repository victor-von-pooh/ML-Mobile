package io.github.victor_von_pooh.mlmobile.ui.connect

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Compose の画面のテストの雛形. 端末かエミュレータの上で動く (`./gradlew connectedDebugAndroidTest`).
 *
 * 画面を 1 つだけ描き, 利用者に見える文で部品を探して確かめる.
 */
@RunWith(AndroidJUnit4::class)
class ConnectScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun showsAppNameAndHeading() {
        composeRule.setContent {
            MLMobileTheme {
                ConnectScreen()
            }
        }

        composeRule.onNodeWithText("ML Studio").assertIsDisplayed()
        // 見出しは読み上げでも見出しとして扱われる
        composeRule.onNodeWithText("殻との接続")
            .assertIsDisplayed()
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
    }
}
