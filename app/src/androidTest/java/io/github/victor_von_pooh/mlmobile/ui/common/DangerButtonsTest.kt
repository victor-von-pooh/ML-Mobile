package io.github.victor_von_pooh.mlmobile.ui.common

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 取り消せない操作のボタン ([DangerOutlinedButton], [DangerTextButton]) のテスト.
 * 読み上げがボタンの文字だけになること, 押せないときは無効になり押しても動かないことを確認する.
 */
@RunWith(AndroidJUnit4::class)
class DangerButtonsTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val clicks = mutableListOf<String>()

    private fun show(enabled: Boolean) {
        composeRule.setContent {
            MLMobileTheme {
                Column {
                    DangerOutlinedButton(text = "学習を止める", onClick = { clicks += "outlined" }, enabled = enabled)
                    DangerTextButton(text = "削除する", onClick = { clicks += "text" })
                }
            }
        }
    }

    /** 文字だけを読むボタン. 別の読み上げの文 (contentDescription) を持たず, 役割はボタン. */
    private fun readsOnlyText(label: String) =
        hasText(label) and
            hasTestTag(DANGER_BUTTON_TAG) and
            SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription) and
            SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)

    @Test
    fun readsOnlyTheLabel() {
        show(enabled = true)

        composeRule.onNode(readsOnlyText("学習を止める")).assertIsEnabled()
        composeRule.onNode(readsOnlyText("削除する")).assertIsEnabled()
    }

    @Test
    fun clicksWhenEnabled() {
        show(enabled = true)

        composeRule.onNode(hasText("学習を止める")).performClick()
        composeRule.onNode(hasText("削除する")).performClick()

        assertEquals(listOf("outlined", "text"), clicks)
    }

    @Test
    fun disabledButtonDoesNothing() {
        show(enabled = false)

        composeRule.onNode(hasText("学習を止める"))
            .assertIsNotEnabled()
            .assert(hasTestTag(DANGER_BUTTON_TAG))
            .performClick()

        assertEquals(emptyList<String>(), clicks)
    }
}
