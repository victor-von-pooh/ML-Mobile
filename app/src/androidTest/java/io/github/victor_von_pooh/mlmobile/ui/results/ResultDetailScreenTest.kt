package io.github.victor_von_pooh.mlmobile.ui.results

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTouchHeightIsEqualTo
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.victor_von_pooh.mlmobile.data.ApiProblem
import io.github.victor_von_pooh.mlmobile.data.Brief
import io.github.victor_von_pooh.mlmobile.data.InferenceResult
import io.github.victor_von_pooh.mlmobile.ui.common.Loadable
import io.github.victor_von_pooh.mlmobile.NamedTheme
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
        id = "r2", bundle = "解約の予測", kind = "image", kindName = "画像", createdAt = "2026-12-01T09:30:00",
        brief = Brief(
            decided = "解約しそうな顧客を見分けます",
            verdict = "reliable",
            reason = "当てになる。accuracy は 91% です",
            next = "新しい顧客で試してください",
        ),
        experimentVerdictJson = buildJsonObject {
            put("level", "good")
            put("reason", "比べる相手を上回りました。")
        },
    )

    private val red = InferenceResult(
        id = "r3", bundle = "赤のパッケージ", kind = "ready", kindName = "学習済みのモデル", createdAt = "2026-12-02T10:00:00",
        brief = Brief(decided = "決めた赤", verdict = "unreliable", reason = "当てにならない", next = "次の赤"),
        experimentVerdictJson = buildJsonObject {
            put("level", "bad")
            put("reason", "比べる相手を明らかに下回りました。")
        },
    )

    private fun show(result: InferenceResult?) = showState(Loadable(value = listOfNotNull(result)))

    private var refreshed = 0

    private val opened = mutableListOf<String>()

    private fun showState(state: Loadable<List<InferenceResult>>, id: String? = null) {
        composeRule.setContent {
            var acknowledged by remember { mutableStateOf(false) }
            NamedTheme {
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
    fun showsGrayBadgeForMissingOrUnknownVerdict() {
        // 判定の値が無いときと知らない値は, 「注意」でなく灰の「判定できない」のバッジにする
        val odd = InferenceResult(
            id = "r4", bundle = "新しいパッケージ", kind = "image", kindName = "画像", createdAt = "2026-12-03T10:00:00",
            brief = Brief(decided = "決めたこと", verdict = "maybe", reason = null, next = "次へ"),
        )
        show(odd)

        composeRule.onNodeWithText("この結果: 判定できない").assertIsDisplayed()
        composeRule.onNodeWithText("この結果: 注意").assertDoesNotExist()
    }

    @Test
    fun showsGrayNotYellowForUnknownLevel() {
        // 判定のキーが同じ unknown でも, 色 (level) が灰なら「注意」でなく「判定できない」にする. 黄の言葉は出さない
        val gray = InferenceResult(
            id = "r5", bundle = "灰のパッケージ", kind = "image", kindName = "画像", createdAt = "2026-12-03T11:00:00",
            brief = Brief(
                decided = "決めたこと", verdict = "unknown", level = "unknown",
                reason = "正解の列が無いので比べられません。正解のある表で試してください。", next = "次へ",
            ),
        )
        show(gray)

        composeRule.onNodeWithText("この結果: 判定できない").assertIsDisplayed()
        composeRule.onNodeWithText("この結果: 注意").assertDoesNotExist()
        composeRule.onNodeWithTag(CAUTION_HEAD_TAG).assertDoesNotExist()
    }

    @Test
    fun titlesSameAsListForResultInList() {
        // 同じ分に作った同じ種類の結果は, 一覧と同じく作成の順の番号で見分ける (一覧は新しい順)
        val newer = InferenceResult(id = "n", kind = "image", kindName = "画像", createdAt = "2026-12-01T09:30:40")
        val older = InferenceResult(id = "o", kind = "image", kindName = "画像", createdAt = "2026-12-01T09:30:00")
        showState(Loadable(value = listOf(newer, older)), id = older.id)
        composeRule.onNodeWithText("12/1 09:30 の結果 (画像 1)").assertIsDisplayed()
    }

    @Test
    fun titlesResultMissingFromListLikeTheList() {
        // 通知から開くなどで一覧に無い結果も, 一覧に足してから数えるので, 一覧に入ったときと同じ題になる
        val newer = InferenceResult(id = "n", kind = "image", kindName = "画像", createdAt = "2026-12-01T09:30:40")
        val older = InferenceResult(id = "o", kind = "image", kindName = "画像", createdAt = "2026-12-01T09:30:00")
        composeRule.setContent {
            NamedTheme {
                ResultDetailContent(
                    state = Loadable(value = listOf(older)),
                    resultId = newer.id,
                    detail = newer,
                    problemName = "解約の引き止め",
                    acknowledged = false,
                    onAcknowledge = {},
                    onBack = {},
                )
            }
        }
        composeRule.onNodeWithText("12/1 09:30 の結果 (画像 2)").assertIsDisplayed()
    }

    @Test
    fun opensCurveOnlyWhenResultHasJob() {
        show(green.copy(jobJson = JsonPrimitive("a1b2c3d4e5f6")))

        composeRule.onNodeWithText("元の学習の loss 曲線").performScrollTo().assertHasClickAction().performClick()
        assertEquals(listOf("a1b2c3d4e5f6"), opened)
    }

    @Test
    fun hidesCurveButtonWithoutJob() {
        show(green)

        composeRule.onNodeWithText("元の学習の loss 曲線").assertDoesNotExist()
    }

    @Test
    fun showsEveryItemWithHeadings() {
        show(green)

        composeRule.onNodeWithText("問題: 解約の引き止め").assertIsDisplayed()
        // 題は一覧と同じ作成日時で, パッケージの名前は出さない
        composeRule.onNodeWithText("12/1 09:30 の結果")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        composeRule.onAllNodesWithText("解約の予測").assertCountEquals(0)
        // ラベル, 結論, 理由の箇条の順. 結論の 1 文と箇条が無い (一覧の値) ときは, 決めたことと理由の文で出す
        composeRule.onNodeWithText("この結果: 良い").assertIsDisplayed()
        composeRule.onNodeWithText("結論").assertIsDisplayed()
        composeRule.onNodeWithText("解約しそうな顧客を見分けます").assertIsDisplayed()
        composeRule.onNodeWithText("当てにできる理由")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        composeRule.onNodeWithText("当てになる。accuracy は 91% です").assertIsDisplayed()
        // 種類, 識別子, 要約の 3 行は「詳しく」を開くと出る
        composeRule.onNode(hasContentDescription("推論パッケージの種類 画像")).assertDoesNotExist()
        composeRule.onNodeWithText("詳しく").performScrollTo().assertHasClickAction().performClick()
        composeRule.onNode(hasContentDescription("推論パッケージの種類 画像")).performScrollTo().assertIsDisplayed()
        composeRule.onNode(hasContentDescription("結果の識別子 r2")).performScrollTo().assertIsDisplayed()
        // 年を含む作成日時は「詳しく」に出す
        composeRule.onNode(hasContentDescription("作成日時 2026/12/1 09:30")).performScrollTo().assertIsDisplayed()
        // 2 つの判定は見出し (heading) を付けて分けて表示する
        composeRule.onNode(hasText("この結果") and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)).assertExists()
        // 学習の評価は頭のバッジだけに出し, 「詳しく」には重ねない
        composeRule.onNode(hasText("学習の評価: 上回る") and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)).assertExists()
        composeRule.onNode(hasText("比べる相手を上回りました。")).performScrollTo().assertIsDisplayed()
        composeRule.onNode(hasContentDescription("決めたこと 解約しそうな顧客を見分けます")).performScrollTo().assertIsDisplayed()
        composeRule.onNode(hasContentDescription("当てになる。accuracy は 91% です")).performScrollTo().assertIsDisplayed()
        composeRule.onNode(hasContentDescription("次にすること 新しい顧客で試してください")).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("承知の上で結論を見る").assertDoesNotExist()
    }

    @Test
    fun showsHeadlinePointsAndNumbersOfDetail() {
        val listed = green.copy(brief = green.brief?.copy(verdict = "unknown", level = "unclear"))
        val detail = listed.copy(
            brief = listed.brief?.copy(
                headline = "12 件のうち 7 件を「解約」と判断した",
                headlineNote = "保留の 1 件は accuracy に数えない。",
                points = listOf("accuracy は 92% (12 件中 11 件)。", "差があるとは言えない。"),
            ),
            experimentVerdictJson = buildJsonObject {
                put("level", "good")
                put("reason", "比べる相手を上回りました。")
                put("text", "accuracy 0.92 は比べる相手の 0.75 を上回ります")
            },
        )
        composeRule.setContent {
            NamedTheme {
                ResultDetailContent(
                    state = Loadable(value = listOf(listed)),
                    resultId = listed.id,
                    detail = detail,
                    problemName = "解約の引き止め",
                    acknowledged = false,
                    onAcknowledge = {},
                    onBack = {},
                )
            }
        }

        // 詳細の値があれば, 結論の 1 文, 補足, 理由の箇条を出す
        composeRule.onNodeWithText("この結果: 注意").assertIsDisplayed()
        // 黄は, バッジのすぐ後に何に注意するかの言葉を出す
        composeRule.onNodeWithTag(CAUTION_HEAD_TAG).assert(hasText("差がはっきりしない"))
        composeRule.onNodeWithText("12 件のうち 7 件を「解約」と判断した").assertIsDisplayed()
        composeRule.onNodeWithText("保留の 1 件は accuracy に数えない。").assertIsDisplayed()
        // 黄の結果の見出しは, 失敗と読まれないように「差がはっきりしない理由」にする
        composeRule.onNodeWithText("差がはっきりしない理由").assertIsDisplayed()
        composeRule.onNodeWithText("なぜ当てにできないか").assertDoesNotExist()
        composeRule.onNodeWithText("accuracy は 92% (12 件中 11 件)。").assertIsDisplayed()
        composeRule.onNodeWithText("差があるとは言えない。").assertIsDisplayed()
        // 上から, ラベル, 結論, 理由の順
        val y = { text: String -> composeRule.onNodeWithText(text).fetchSemanticsNode().positionInRoot.y }
        assertTrue(y("この結果: 注意") < y("12 件のうち 7 件を「解約」と判断した"))
        assertTrue(y("12 件のうち 7 件を「解約」と判断した") < y("差がはっきりしない理由"))
        // 学習の評価の数字は「詳しく」の中
        composeRule.onNodeWithText("accuracy 0.92 は比べる相手の 0.75 を上回ります").assertDoesNotExist()
        composeRule.onNodeWithText("詳しく").performScrollTo().performClick()
        composeRule.onNodeWithText("accuracy 0.92 は比べる相手の 0.75 を上回ります").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun hidesBriefForRedUntilAcknowledged() {
        show(red)

        composeRule.onNode(hasText("比べる相手を明らかに下回りました。")).assertIsDisplayed()
        composeRule.onNodeWithText("結論はまだ出していません。")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
            .assertIsDisplayed()
        composeRule.onNodeWithText("決めた赤").assertDoesNotExist()
        composeRule.onNodeWithText("次の赤").assertDoesNotExist()

        composeRule.onNodeWithText("承知の上で結論を見る")
            .assertHasClickAction()
            .assert(hasContentDescription("承知の上で結論を見る: 12/2 10:00 の結果"))
            .performClick()

        composeRule.onNodeWithText("決めた赤").assertIsDisplayed()
        // 当てにならない結果の見出しは「なぜ当てにできないか」
        composeRule.onNodeWithText("なぜ当てにできないか").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("承知の上で結論を見る").assertDoesNotExist()
    }

    @Test
    fun backButtonHas48dpTouchTargetAndCallsBack() {
        show(green)

        composeRule.onNodeWithContentDescription("結果の一覧へ戻る")
            // 見た目の高さは 40dp でも, タップできる範囲 (touch) は Material 3 が 48dp にそろえる
            .assertTouchHeightIsEqualTo(48.dp)
            .performClick()

        assertEquals(1, backed)
    }

    @Test
    fun showsNotFoundWhenResultIsGone() {
        show(null)

        composeRule.onNodeWithText("この結果は一覧に見つかりません", substring = true).assertIsDisplayed()
        composeRule.onNodeWithContentDescription("結果の一覧へ戻る").assertIsDisplayed()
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
    fun topBarHasBackTitleAndShareInOneRow() {
        show(green)

        // 上の帯は, 左から戻る矢印, 題 (見出し), 共有のボタン
        val back = composeRule.onNodeWithContentDescription("結果の一覧へ戻る").fetchSemanticsNode().boundsInRoot
        val title = composeRule.onNode(hasText("12/1 09:30 の結果") and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
            .fetchSemanticsNode().boundsInRoot
        val share = composeRule.onNodeWithContentDescription("12/1 09:30 の結果を共有する").fetchSemanticsNode().boundsInRoot
        assertTrue(back.right <= title.left && title.right <= share.left)
        assertTrue(back.top < title.bottom && title.top < back.bottom)
        // 共有は「詳しく」を開かなくても使える
        composeRule.onNodeWithContentDescription("12/1 09:30 の結果を共有する").assertIsDisplayed().assertHasClickAction()
    }

    @Test
    fun showsBothBadgesAndConclusionOnFirstScreen() {
        show(green)

        // 結論, この結果, 学習の評価, 共有のボタンが, スクロールしなくても 1 画面に見える
        composeRule.onNodeWithText("この結果: 良い").assertIsDisplayed()
        composeRule.onNodeWithText("学習の評価: 上回る").assertIsDisplayed()
        composeRule.onNodeWithText("解約しそうな顧客を見分けます").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("12/1 09:30 の結果を共有する").assertIsDisplayed()
    }
}
