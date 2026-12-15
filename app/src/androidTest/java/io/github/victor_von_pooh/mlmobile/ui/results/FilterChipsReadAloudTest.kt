package io.github.victor_von_pooh.mlmobile.ui.results

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.victor_von_pooh.mlmobile.data.Brief
import io.github.victor_von_pooh.mlmobile.data.InferenceResult
import io.github.victor_von_pooh.mlmobile.ui.common.Loadable
import io.github.victor_von_pooh.mlmobile.ui.common.SELECTED_CHIP_ICON_TAG
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import io.github.victor_von_pooh.mlmobile.kindNameOf

/**
 * 結果のタブにある絞り込みのチップについて, TalkBack が読む情報 (セマンティクス) を確認するテスト.
 * 読み上げの文は, アプリの関数を使わず固定の文字列で書く.
 * チップのタップできる大きさ (48dp) は `ResultsScreenTest` の `filterChipsHave48dpTouchTarget` で確認している.
 */
@RunWith(AndroidJUnit4::class)
class FilterChipsReadAloudTest {
    @get:Rule
    val composeRule = createComposeRule()

    private fun result(id: String, kind: String, level: String) = InferenceResult(
        id = id, bundle = "パッケージ $id", kind = kind, kindName = kindNameOf(kind),
        brief = Brief(decided = "決めた $id", verdict = "reliable", reason = "当てになります", next = "次 $id"),
        experimentVerdictJson = buildJsonObject { put("level", level) },
    )

    private val results = listOf(
        result("g", "image", "good"),
        result("y", "ready", "unclear"),
        result("r", "image", "bad"),
    )

    private fun show() {
        composeRule.setContent {
            MLMobileTheme {
                var filter by remember { mutableStateOf(ResultsFilter()) }
                ResultsContent(
                    state = Loadable(value = results),
                    problemName = "解約の引き止め",
                    onRefresh = {},
                    onOpenConnect = {},
                    filter = filter,
                    onFilterChange = { filter = it },
                )
            }
        }
    }

    /** 絞り込みのチップ. 帯の「絞り込み」でシートを開いてから探す. */
    private fun chip(text: String): SemanticsNodeInteraction {
        composeRule.openResultsFilter()
        return composeRule.onNode(hasText(text) and hasClickAction())
    }

    /** 件数の文を読み上げる部品の, 文の一覧. 絞り込んでいないときは空. */
    private fun countSentences(): List<String> =
        composeRule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion))
            .fetchSemanticsNodes()
            .flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { text -> text.text } }
            .filter { "件" in it && "表示しています" in it }

    @Test
    fun groupNamesAreHeadingsAndChipsReadTheirSelectedState() {
        show()
        composeRule.openResultsFilter()

        listOf("学習の評価", "推論パッケージの種類").forEach { group ->
            composeRule.onAllNodes(hasText(group) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)).onFirst().assertExists()
        }
        // チップは, 名前と選んだ状態を読み上げる
        chip("上回る").assertIsNotSelected().performClick()
        chip("上回る").assertIsSelected()
        // 種類のチップは, 項目の名前を添えて「推論パッケージの種類 画像」と読み上げる (カードの種類と同じ読み方)
        chip("画像").assertIsNotSelected()
        assertEquals(
            listOf("推論パッケージの種類 画像"),
            chip("画像").fetchSemanticsNode().config.getOrNull(SemanticsProperties.ContentDescription),
        )
    }

    @Test
    fun tappingChipAnnouncesTheCountAsOneSentenceAndClearingAnnouncesNothing() {
        show()
        assertEquals(emptyList<String>(), countSentences())

        chip("下回る").performClick()

        // 件数の文は, 割り込まない読み上げ (Polite) の部品の中に, 1 つの文として表示される
        val live = composeRule.onAllNodes(
            SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion) and hasText("3 件のうち 1 件を表示しています。"),
        ).fetchSemanticsNodes().single()
        assertEquals(LiveRegionMode.Polite, live.config.getOrNull(SemanticsProperties.LiveRegion))
        assertEquals(listOf("3 件のうち 1 件を表示しています。"), countSentences())

        // 全て外すと, 件数の文は消え, 何も読まない
        chip("下回る").performClick()
        assertEquals(emptyList<String>(), countSentences())
        composeRule.onAllNodesWithText("表示しています", substring = true).assertCountEquals(0)
        composeRule.onNodeWithText("下回る").assertExists()
    }

    /** 選択中のチップに表示されているアイコンの数を返す. アイコンはチップの子要素なので, 統合前のセマンティクスツリー (useUnmergedTree) で数える. */
    private fun selectedIconCount() =
        composeRule.onAllNodes(hasTestTag(SELECTED_CHIP_ICON_TAG), useUnmergedTree = true).fetchSemanticsNodes().size

    private fun assertChipHasCheck(text: String, expected: Boolean) {
        val matcher = hasClickAction() and hasAnyDescendant(hasText(text)) and hasAnyDescendant(hasTestTag(SELECTED_CHIP_ICON_TAG))
        val count = composeRule.onAllNodes(matcher, useUnmergedTree = true).fetchSemanticsNodes().size
        assertEquals(if (expected) 1 else 0, count)
    }

    @Test
    fun selectedChipsShowCheckIconAndUnselectedChipsDoNot() {
        show()
        composeRule.openResultsFilter()
        assertEquals(0, selectedIconCount())
        assertChipHasCheck("上回る", false)
        assertChipHasCheck("画像", false)

        // 判定のチップは先頭のアイコンが判定を表すので, チェックは末尾に表示される
        chip("上回る").performClick()
        assertEquals(1, selectedIconCount())
        assertChipHasCheck("上回る", true)
        assertChipHasCheck("下回る", false)
        assertChipHasCheck("画像", false)

        // 種類のチップ
        chip("画像").performClick()
        assertEquals(2, selectedIconCount())
        assertChipHasCheck("画像", true)
        assertChipHasCheck("既製のモデル", false)

        // 選択を外すとアイコンも消える
        chip("上回る").performClick()
        assertEquals(1, selectedIconCount())
        assertChipHasCheck("上回る", false)
        assertChipHasCheck("画像", true)
        chip("画像").performClick()
        assertEquals(0, selectedIconCount())
        assertChipHasCheck("画像", false)
    }
}
