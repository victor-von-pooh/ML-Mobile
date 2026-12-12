package io.github.victor_von_pooh.mlmobile.ui.common

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** 状態のチップ ([StatusChip]) が, 5 つの意味ごとに印と文字を出し, 文字だけを読み上げることのテスト. */
@RunWith(AndroidJUnit4::class)
class StatusChipTest {
    @get:Rule
    val composeRule = createComposeRule()

    /** 意味ごとに 1 つずつ, ML-Studio と同じ状態の語を出す. */
    private val samples = listOf(
        StatusMeaning.Good to "済み",
        StatusMeaning.Active to "実行中",
        StatusMeaning.Caution to "古い",
        StatusMeaning.Alert to "失敗",
        StatusMeaning.Neutral to "未着手",
    )

    private fun showAll() {
        composeRule.setContent {
            MLMobileTheme(dynamicColor = false) {
                Column {
                    samples.forEach { (meaning, text) -> StatusChip(meaning = meaning, text = text) }
                }
            }
        }
    }

    @Test
    fun showsMarkAndWordForEveryMeaning() {
        showAll()

        samples.forEach { (meaning, text) ->
            composeRule.onNodeWithText(text).assertIsDisplayed()
            // 印は意味ごとの形で出る. 読み上げないので, 印そのものに説明の文は無い
            val mark = composeRule.onNodeWithTag(statusMarkTag(meaning), useUnmergedTree = true)
            mark.assertIsDisplayed()
            assertNull(mark.fetchSemanticsNode().config.getOrNull(SemanticsProperties.ContentDescription))
        }
    }

    @Test
    fun readsOnlyTheWord() {
        showAll()

        // 印と文字は 1 つの単位にまとまり, 読み上げは状態の語だけになる
        samples.forEach { (_, text) ->
            val node = composeRule.onNodeWithText(text).fetchSemanticsNode()
            assertEquals(listOf(text), node.config.getOrNull(SemanticsProperties.Text)?.map { it.text })
            assertNull(node.config.getOrNull(SemanticsProperties.ContentDescription))
        }
    }
}
