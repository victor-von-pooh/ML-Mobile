package io.github.victor_von_pooh.mlmobile.ui.results

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTouchHeightIsEqualTo
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.victor_von_pooh.mlmobile.data.ApiProblem
import io.github.victor_von_pooh.mlmobile.data.Brief
import io.github.victor_von_pooh.mlmobile.data.InferenceResult
import io.github.victor_von_pooh.mlmobile.ui.common.Loadable
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** 結果の詳細の画面のテスト. 通信はせず, 決まった結果を渡す. */
@RunWith(AndroidJUnit4::class)
class ResultDetailScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    private var backed = 0

    private val green = InferenceResult(
        id = "r2", bundle = "解約の予測", kind = "image", createdAt = "2026-12-01T09:30:00",
        brief = Brief(
            decided = "解約しそうな顧客を見分けます",
            verdict = "reliable",
            reason = "当てになります. 正解率は 91% です",
            next = "新しい顧客で試してください",
        ),
        experimentVerdictJson = buildJsonObject {
            put("level", "good")
            put("reason", "比べる相手を上回りました")
        },
    )

    private val red = InferenceResult(
        id = "r3", bundle = "赤のパッケージ", kind = "ready",
        brief = Brief(decided = "決めた赤", verdict = "unreliable", reason = "当てになりません", next = "次の赤"),
        experimentVerdictJson = buildJsonObject {
            put("level", "bad")
            put("reason", "比べる相手を明らかに下回りました")
        },
    )

    private fun show(result: InferenceResult?) = showState(Loadable(value = listOfNotNull(result)))

    private var refreshed = 0

    private val opened = mutableListOf<String>()

    private fun showState(state: Loadable<List<InferenceResult>>, id: String? = null) {
        composeRule.setContent {
            var acknowledged by remember { mutableStateOf(false) }
            MLMobileTheme {
                ResultDetailContent(
                    state = state,
                    resultId = id ?: state.value?.firstOrNull()?.id ?: "none",
                    onRefresh = { refreshed++ },
                    problemName = "解約の引き止め",
                    acknowledged = acknowledged,
                    onAcknowledge = { acknowledged = true },
                    onBack = { backed++ },
                    onOpenCurve = { opened += it },
                )
            }
        }
    }

    @Test
    fun opensCurveOnlyWhenResultHasJob() {
        show(green.copy(jobJson = JsonPrimitive("a1b2c3d4e5f6")))

        composeRule.onNodeWithText("この結果の元になった学習の損失の曲線を, 学習のタブで表示します.")
            .performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("損失の曲線を開く").performScrollTo().assertHasClickAction().performClick()
        assertEquals(listOf("a1b2c3d4e5f6"), opened)
    }

    @Test
    fun hidesCurveButtonWithoutJob() {
        show(green)

        composeRule.onNodeWithText("損失の曲線を開く").assertDoesNotExist()
    }

    @Test
    fun showsEveryItemWithHeadings() {
        show(green)

        composeRule.onNodeWithText("結果の詳細")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        composeRule.onNodeWithText("問題: 解約の引き止め").assertIsDisplayed()
        composeRule.onNodeWithText("解約の予測")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        composeRule.onNode(hasContentDescription("推論パッケージの種類 画像")).assertIsDisplayed()
        // 詳細の時刻は年を含む
        composeRule.onNode(hasContentDescription("作成日時 2026/12/1 09:30")).assertIsDisplayed()
        composeRule.onNode(hasContentDescription("結果の識別子 r2")).assertIsDisplayed()
        // 2 つの判定は見出し (heading) を付けて分けて表示する
        composeRule.onNode(hasText("この結果") and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)).assertExists()
        composeRule.onNode(hasText("学習の評価") and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)).assertExists()
        composeRule.onNode(hasContentDescription("比べる相手を上回りました")).assertIsDisplayed()
        composeRule.onNode(hasContentDescription("決めたこと 解約しそうな顧客を見分けます")).assertIsDisplayed()
        composeRule.onNode(hasContentDescription("当てになります. 正解率は 91% です")).assertIsDisplayed()
        composeRule.onNode(hasContentDescription("次にすること 新しい顧客で試してください")).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("承知の上で結論を見る").assertDoesNotExist()
    }

    @Test
    fun hidesBriefForRedUntilAcknowledged() {
        show(red)

        composeRule.onNode(hasContentDescription("比べる相手を明らかに下回りました")).assertIsDisplayed()
        composeRule.onNodeWithText("結論はまだ出していません")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
            .assertIsDisplayed()
        composeRule.onNodeWithText("決めた赤").assertDoesNotExist()
        composeRule.onNodeWithText("次の赤").assertDoesNotExist()

        composeRule.onNodeWithText("承知の上で結論を見る")
            .assertHasClickAction()
            .assert(hasContentDescription("承知の上で結論を見る: 赤のパッケージ"))
            .performClick()

        composeRule.onNodeWithText("決めた赤").assertIsDisplayed()
        composeRule.onNodeWithText("承知の上で結論を見る").assertDoesNotExist()
    }

    @Test
    fun backButtonHas48dpTouchTargetAndCallsBack() {
        show(green)

        composeRule.onNodeWithText("結果の一覧へ戻る")
            // 見た目の高さは 40dp でも, タップできる範囲 (touch) は Material 3 が 48dp にそろえる
            .assertTouchHeightIsEqualTo(48.dp)
            .performClick()

        assertEquals(1, backed)
    }

    @Test
    fun showsNotFoundWhenResultIsGone() {
        show(null)

        composeRule.onNodeWithText("この結果は一覧に見つかりません", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("結果の一覧へ戻る").assertIsDisplayed()
    }

    @Test
    fun showsLoadingNotNotFoundBeforeListIsRead() {
        showState(Loadable(loading = true), id = "r2")

        composeRule.onNodeWithText("ML-Studio から読み込んでいます…").assertIsDisplayed()
        composeRule.onNodeWithText("この結果は一覧に見つかりません", substring = true).assertDoesNotExist()
    }

    @Test
    fun showsProblemAndRetriesWhenListCannotBeRead() {
        showState(Loadable(problem = ApiProblem.Unreachable), id = "r2")

        composeRule.onNodeWithText("この結果は一覧に見つかりません", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("再読み込み").performClick()

        assertEquals(1, refreshed)
    }

    @Test
    fun showsNotFoundOnlyAfterListIsRead() {
        showState(Loadable(value = listOf(green)), id = "gone")

        composeRule.onNodeWithText("一覧を再読み込みしたときに無くなったのかもしれません", substring = true).assertIsDisplayed()
    }

    @Test
    fun putsHeadingBeforeBackButton() {
        show(green)

        val heading = composeRule.onNodeWithText("結果の詳細").fetchSemanticsNode().positionInRoot.y
        val back = composeRule.onNodeWithText("結果の一覧へ戻る").fetchSemanticsNode().positionInRoot.y
        assertTrue(heading < back)
    }
}
