package io.github.victor_von_pooh.mlmobile.ui.results

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.victor_von_pooh.mlmobile.data.ApiProblem
import io.github.victor_von_pooh.mlmobile.data.Brief
import io.github.victor_von_pooh.mlmobile.data.InferenceResult
import io.github.victor_von_pooh.mlmobile.ui.common.Loadable
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** 結果の要約の画面のテスト. 通信はせず, 決まった一覧を渡す. */
@RunWith(AndroidJUnit4::class)
class ResultsScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val withBrief = InferenceResult(
        id = "r2", bundle = "解約の予測", kind = "image", createdAt = "2026-12-01T09:30:00",
        brief = Brief(
            decided = "解約しそうな顧客を見分けます",
            verdict = "reliable",
            reason = "当てになります. 正解率は 91% です",
            next = "新しい顧客で試してください",
        ),
    )
    private val withoutBrief = InferenceResult(id = "r1", bundle = "既製の分類", kind = "ready", createdAt = null)

    private var refreshed = 0
    private var openedConnect = 0

    private fun showContent(state: Loadable<List<InferenceResult>>) {
        composeRule.setContent {
            MLMobileTheme {
                ResultsContent(
                    state = state,
                    problemName = "解約の引き止め",
                    onRefresh = { refreshed++ },
                    onOpenConnect = { openedConnect++ },
                )
            }
        }
    }

    @Test
    fun showsResultsWithKindTimeAndBrief() {
        showContent(Loadable(value = listOf(withBrief, withoutBrief)))

        composeRule.onNodeWithText("結果の要約")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        composeRule.onNodeWithText("問題: 解約の引き止め").assertIsDisplayed()
        composeRule.onNodeWithText("解約の予測").assertIsDisplayed()
        composeRule.onNodeWithText("画像").assertIsDisplayed()
        composeRule.onNodeWithText("既製のモデル").assertIsDisplayed()
        composeRule.onNodeWithText("12/1 09:30").assertIsDisplayed()
        // 項目の名前の文字は読み上げでは値とつなげて読むので, 名前と値のつながりで確かめる
        composeRule.onNode(hasContentDescription("決めたこと 解約しそうな顧客を見分けます")).assertIsDisplayed()
        composeRule.onNodeWithText("解約しそうな顧客を見分けます").assertIsDisplayed()
        // 確かさの言葉の後ろに, 理由の続きが同じ文で続く
        composeRule.onNode(hasContentDescription("確かさ 当てになります. 正解率は 91% です")).assertIsDisplayed()
        composeRule.onNodeWithText("当てになります. 正解率は 91% です").assertIsDisplayed()
        composeRule.onNode(hasContentDescription("次の手 新しい顧客で試してください")).assertIsDisplayed()
    }

    @Test
    fun showsDashAndSpokenNoneForMissingValues() {
        showContent(Loadable(value = listOf(withoutBrief)))

        // 要約が無い結果は要約の欄が「-」で, 読み上げは「なし」. 時刻が無い欄も同じ
        composeRule.onNode(hasContentDescription("要約 なし")).assertIsDisplayed()
        composeRule.onNode(hasContentDescription("作った時刻 なし")).assertIsDisplayed()
        // 一式の種類が読めれば, 読み上げは名前と値をつなげる
        composeRule.onNode(hasContentDescription("推論の一式の種類 既製のモデル")).assertIsDisplayed()
    }

    @Test
    fun showsUnknownKindAndDashForMissingBriefFields() {
        val odd = InferenceResult(
            id = "r3", bundle = "新しい一式", kind = "audio",
            brief = Brief(decided = null, verdict = "maybe", reason = null, next = "次へ"),
        )
        showContent(Loadable(value = listOf(odd)))

        composeRule.onNode(hasContentDescription("推論の一式の種類 不明")).assertIsDisplayed()
        composeRule.onNode(hasContentDescription("決めたこと なし")).assertIsDisplayed()
        // 知らない確かさは「確認できません」と出す
        composeRule.onNodeWithText("確認できません").assertIsDisplayed()
        composeRule.onNodeWithText("次へ").assertIsDisplayed()
    }

    @Test
    fun readsEmptyBundleNameAsNone() {
        showContent(Loadable(value = listOf(InferenceResult(id = "r9", bundle = " "))))

        composeRule.onNode(hasContentDescription("なし")).assertIsDisplayed()
    }

    @Test
    fun showsEmptyMessage() {
        showContent(Loadable(value = emptyList()))

        composeRule.onNodeWithText(
            "まだ推論の結果がありません. Mac の ML-Studio で推論すると, ここに出ます",
        ).assertIsDisplayed()
    }

    @Test
    fun showsLoadingBeforeFirstResult() {
        showContent(Loadable(loading = true))

        composeRule.onNodeWithText("ML-Studio から読んでいます…").assertIsDisplayed()
    }

    @Test
    fun showsProblemAndRetries() {
        showContent(Loadable(problem = ApiProblem.Unreachable))

        composeRule.onNodeWithText("もう一度読む").performClick()

        assertEquals(1, refreshed)
    }

    @Test
    fun keepsResultsWhenReloadFails() {
        showContent(Loadable(value = listOf(withBrief), problem = ApiProblem.Unreachable))

        composeRule.onNodeWithText("解約の予測").assertIsDisplayed()
        composeRule.onNodeWithText("もう一度読む").assertIsDisplayed()
    }

    @Test
    fun opensConnectWhenUnauthorized() {
        showContent(Loadable(problem = ApiProblem.Unauthorized))

        composeRule.onNodeWithText("ML-Studio との接続を開く").performClick()

        assertEquals(1, openedConnect)
    }
}
