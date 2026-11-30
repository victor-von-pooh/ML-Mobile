package io.github.victor_von_pooh.mlmobile.ui.problems

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.victor_von_pooh.mlmobile.data.ApiProblem
import io.github.victor_von_pooh.mlmobile.data.Problem
import io.github.victor_von_pooh.mlmobile.data.StageProgress
import io.github.victor_von_pooh.mlmobile.ui.common.Loadable
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** 問題の一覧と進みの画面のテスト. */
@RunWith(AndroidJUnit4::class)
class ProblemsScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val churn = Problem(
        id = "a1b2c3d4e5f6",
        name = "解約の引き止め",
        progress = mapOf(
            "problem" to StageProgress("done", "学習のプロジェクトを書き出しました"),
            "data" to StageProgress("stale", "問題の答えが変わりました"),
            "model" to StageProgress("none"),
            "train" to null,
            "infer" to StageProgress("paused"),
        ),
    )
    private val shapes = Problem(
        id = "0123456789ab",
        name = "図形の写真の仕分け",
        progress = mapOf("problem" to StageProgress("blocked"), "data" to StageProgress("skip")),
    )

    /** 押された問題の記録. */
    private val selected = mutableListOf<String>()
    private var refreshed = 0

    private fun show(state: Loadable<List<Problem>>, selectedId: String? = null) {
        composeRule.setContent {
            MLMobileTheme {
                ProblemsContent(
                    state = state,
                    selectedId = selectedId,
                    onRefresh = { refreshed++ },
                    onSelect = { selected += it.id },
                    onOpenConnect = {},
                )
            }
        }
    }

    /** 問題 [name] の札. 押せる札は中の文を 1 つにまとめるので, 名前を含む押せる物で探す. */
    private fun card(name: String) = composeRule.onNode(hasText(name, substring = true) and hasClickAction())

    /** 札の中の文を読み上げの順に並べた物. */
    private fun cardTexts(name: String): List<String> =
        card(name).fetchSemanticsNode().config[SemanticsProperties.Text].map { it.text }

    @Test
    fun showsStagesAndStates() {
        show(Loadable(value = listOf(churn, shapes)))

        card("解約の引き止め").assertIsDisplayed()
        card("図形の写真の仕分け").assertIsDisplayed()
        val texts = cardTexts("解約の引き止め")
        // 段階の名前の直後にその段階の状態の名前を読む (ML-Studio と同じ語)
        listOf(
            "問題の設定" to "済み",
            "データの分析" to "古い",
            "モデルの作成・選定" to "未着手",
            "推論" to "分からない",
        ).forEach { (stage, state) ->
            assertEquals(stage, state, texts[texts.indexOf(stage) + 1])
        }
        // 状態の短い文は状態の名前の後に出す
        assertEquals("学習のプロジェクトを書き出しました", texts[texts.indexOf("済み") + 1])
        val other = cardTexts("図形の写真の仕分け")
        assertEquals("前提が不足", other[other.indexOf("問題の設定") + 1])
        assertEquals("不要", other[other.indexOf("データの分析") + 1])
    }

    @Test
    fun showsDashForUnreadableStage() {
        show(Loadable(value = listOf(churn)))

        // 読めない段階は「-」を出し, 読み上げでは段階の名前に続けて読む
        val texts = cardTexts("解約の引き止め")
        assertEquals("-", texts[texts.indexOf("学習・評価") + 1])
    }

    @Test
    fun showsEmptyList() {
        show(Loadable(value = emptyList()))

        composeRule.onNodeWithText("問題がありません", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("問題を押して選ぶと", substring = true).assertDoesNotExist()
    }

    @Test
    fun selectsProblem() {
        show(Loadable(value = listOf(churn, shapes)), selectedId = shapes.id)

        card("図形の写真の仕分け").assertIsSelected()
        card("解約の引き止め").assertIsNotSelected()
        composeRule.onNodeWithText("選択中", substring = true).assertIsDisplayed()
        card("解約の引き止め").performClick()

        assertEquals(listOf("a1b2c3d4e5f6"), selected)
    }

    @Test
    fun keepsListBelowProblem() {
        // 読み直しが失敗しても, 前に読めた一覧は札の下に残し, 読み直せる
        show(Loadable(value = listOf(churn), problem = ApiProblem.Unreachable))

        composeRule.onNodeWithText("殻につながりません", substring = true).assertIsDisplayed()
        card("解約の引き止め").assertIsDisplayed()
        composeRule.onNodeWithText("もう一度読む").performClick()

        assertEquals(1, refreshed)
    }
}
