package io.github.victor_von_pooh.mlmobile.ui.common

import androidx.compose.material3.Text
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.victor_von_pooh.mlmobile.data.ApiProblem
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** ML-Studio から読む画面に共通の部品 (読めなかったときのカード, スワイプして再読み込みするコンテナ) のテスト. */
@RunWith(AndroidJUnit4::class)
class CommonPartsTest {
    @get:Rule
    val composeRule = createComposeRule()

    /** タップされた操作の記録. */
    private val calls = mutableListOf<String>()

    private fun show(state: Loadable<String>) {
        composeRule.setContent {
            MLMobileTheme {
                LoadableColumn(
                    title = "問題の一覧と進捗",
                    state = state,
                    onRefresh = { calls += "refresh" },
                    onOpenConnect = { calls += "connect" },
                ) { value ->
                    Text(value)
                }
            }
        }
    }

    @Test
    fun showsLoadingFirst() {
        show(Loadable(loading = true))

        composeRule.onNodeWithText("問題の一覧と進捗")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        composeRule.onNodeWithText("ML-Studio から読み込んでいます…").assertIsDisplayed()
    }

    @Test
    fun retriesWhenUnreachable() {
        // 前に読めた一覧は, 読めなかった理由の下に残す
        show(Loadable(value = "前の一覧", problem = ApiProblem.Unreachable))

        composeRule.onNodeWithText("ML-Studio に接続できません", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("前の一覧").assertIsDisplayed()
        composeRule.onNodeWithText("ML-Studio との接続を開く").assertDoesNotExist()
        composeRule.onNodeWithText("再読み込み").performClick()

        assertEquals(listOf("refresh"), calls)
    }

    @Test
    fun showsServerError() {
        show(Loadable(problem = ApiProblem.ServerError(502)))

        composeRule.onNodeWithText("ML-Studio が応答を返せませんでした", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("再読み込み").assertIsDisplayed()
    }

    @Test
    fun retriesWhenRequestsAreStopped() {
        // 429 の文は ML-Studio との接続の画面と同じ言い方にそろえてある
        show(Loadable(problem = ApiProblem.TooManyFailures))

        composeRule.onNodeWithText("60 秒の間は受け付けていません", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("ML-Studio との接続を開く").assertDoesNotExist()
        composeRule.onNodeWithText("再読み込み").performClick()

        assertEquals(listOf("refresh"), calls)
    }

    @Test
    fun opensConnectWhenTokenIsWrong() {
        show(Loadable(problem = ApiProblem.Unauthorized))

        composeRule.onNodeWithText("ML-Studio との接続が切れました", substring = true).assertIsDisplayed()
        // 同じトークンで再読み込みしても同じなので「再読み込み」は表示せず, ML-Studio との接続へ案内する
        composeRule.onNodeWithText("再読み込み").assertDoesNotExist()
        composeRule.onNodeWithText("ML-Studio との接続を開く").performClick()

        assertEquals(listOf("connect"), calls)
    }

    @Test
    fun refreshesByPullingDown() {
        show(Loadable(value = "一覧"))

        // 画面全体を引き下げる (文字の部品の中だけでは, 更新が始まる距離に届かない)
        composeRule.onRoot().performTouchInput { swipeDown() }
        composeRule.waitForIdle()

        assertEquals(listOf("refresh"), calls)
    }

    @Test
    fun refreshesFromAccessibilityAction() {
        // スワイプの操作ができない読み上げでも, 「再読み込み」の操作で再読み込みできる
        show(Loadable(value = "一覧"))

        val refresh = SemanticsMatcher("再読み込みの操作を持つ") { node ->
            node.config.getOrElseNullable(SemanticsActions.CustomActions) { null }?.any { it.label == "再読み込み" } == true
        }
        val actions = composeRule.onNode(refresh).fetchSemanticsNode().config[SemanticsActions.CustomActions]
        // 操作は画面を描くスレッドで動かす
        composeRule.runOnIdle { actions.first { it.label == "再読み込み" }.action() }

        assertEquals(listOf("refresh"), calls)
    }
}
