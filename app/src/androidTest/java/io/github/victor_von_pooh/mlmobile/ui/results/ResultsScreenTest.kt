package io.github.victor_von_pooh.mlmobile.ui.results

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTouchHeightIsEqualTo
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.victor_von_pooh.mlmobile.data.ApiProblem
import io.github.victor_von_pooh.mlmobile.data.Brief
import io.github.victor_von_pooh.mlmobile.data.InferenceResult
import io.github.victor_von_pooh.mlmobile.data.Snapshot
import io.github.victor_von_pooh.mlmobile.data.VerdictLevel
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
import io.github.victor_von_pooh.mlmobile.kindNameOf

/** 結果の要約の画面のテスト. 通信はせず, 決まった一覧を渡す. */
@RunWith(AndroidJUnit4::class)
class ResultsScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val withBrief = InferenceResult(
        id = "r2", bundle = "解約の予測", kind = "image", kindName = "画像", createdAt = "2026-12-01T09:30:00",
        brief = Brief(
            decided = "解約しそうな顧客を見分けます",
            verdict = "reliable",
            reason = "当てになる。accuracy は 91% です",
            next = "新しい顧客で試してください",
        ),
    )
    private val withoutBrief = InferenceResult(id = "r1", bundle = "学習済みの分類", kind = "ready", kindName = "学習済みのモデル", createdAt = null)

    private var refreshed = 0
    private var openedConnect = 0

    private fun showContent(state: Loadable<List<InferenceResult>>) {
        composeRule.setContent {
            NamedTheme {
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

        composeRule.onNodeWithText("問題: 解約の引き止め").assertIsDisplayed()
        // 題は作成日時の「12/1 09:30 の結果」で, パッケージの名前 (内部の名前を含む) は出さない
        composeRule.onNodeWithText("12/1 09:30 の結果").assertIsDisplayed()
        composeRule.onAllNodesWithText("解約の予測").assertCountEquals(0)
        // 種類の語は絞り込みのチップにも表示されるので, カードの側は項目の名前との連結で確認する
        composeRule.onNode(hasContentDescription("推論パッケージの種類 画像")).assertIsDisplayed()
        composeRule.onNode(hasContentDescription("推論パッケージの種類 学習済みのモデル")).assertIsDisplayed()
        // 題に時刻があるので, 作成日時の行は別に出さない (時刻の無い結果の題「作成日時の分からない結果」とは別に, 項目名だけを探す)
        composeRule.onAllNodesWithText("作成日時").assertCountEquals(0)
        // 項目の名前の文字は読み上げでは値と連結して読むので, 名前と値の連結で確認する
        composeRule.onNode(hasContentDescription("決めたこと 解約しそうな顧客を見分けます")).assertIsDisplayed()
        composeRule.onNodeWithText("解約しそうな顧客を見分けます").assertIsDisplayed()
        // 判定の言葉の後ろに, 理由の続きが同じ文で続く
        composeRule.onNode(hasContentDescription("当てになる。accuracy は 91% です")).assertIsDisplayed()
        composeRule.onNodeWithText("当てになる。accuracy は 91% です").assertIsDisplayed()
        composeRule.onNode(hasContentDescription("次にすること 新しい顧客で試してください")).assertIsDisplayed()
    }

    @Test
    fun showsDashAndSpokenNoneForMissingValues() {
        showContent(Loadable(value = listOf(withoutBrief)))

        // 要約が無い結果は要約の欄が「-」で, 読み上げは「なし」
        composeRule.onNode(hasContentDescription("要約 なし")).assertIsDisplayed()
        // 時刻が無い結果の題は, 種類を手がかりにする
        composeRule.onNodeWithText("作成日時の分からない結果 (学習済みのモデル)").assertIsDisplayed()
        // パッケージの種類が読めれば, 読み上げは名前と値を連結する
        composeRule.onNode(hasContentDescription("推論パッケージの種類 学習済みのモデル")).assertIsDisplayed()
    }

    @Test
    fun showsUnknownKindAndDashForMissingBriefFields() {
        val odd = InferenceResult(
            id = "r3", bundle = "新しいパッケージ", kind = "hologram", kindName = "不明",
            brief = Brief(decided = null, verdict = "maybe", reason = null, next = "次へ"),
        )
        showContent(Loadable(value = listOf(odd)))

        composeRule.onNode(hasContentDescription("推論パッケージの種類 不明")).assertIsDisplayed()
        composeRule.onNode(hasContentDescription("決めたこと なし")).assertIsDisplayed()
        // 知らない判定は「判定できません」と表示する
        composeRule.onNodeWithText("判定できない").assertIsDisplayed()
        composeRule.onNodeWithText("次へ").assertIsDisplayed()
    }

    @Test
    fun showsTableKindForTabularBundle() {
        // 表の分類の推論パッケージ (見本「解約の引き止め」など) は「不明」でなく「表」
        val table = InferenceResult(id = "r4", bundle = "churned_classification", kind = "table", kindName = "表")
        showContent(Loadable(value = listOf(table)))

        composeRule.onNode(hasContentDescription("推論パッケージの種類 表")).assertIsDisplayed()
    }

    @Test
    fun titlesMissingTimeWithPartOrKind() {
        // 作成日時が読めない結果の題は, 段があれば段, 無ければ種類を手がかりにする (パッケージの名前は使わない)
        showContent(
            Loadable(
                value = listOf(
                    InferenceResult(id = "r9", bundle = "内部の名前", kind = "image", kindName = "画像", createdAt = "昨日"),
                    InferenceResult(id = "r8", bundle = "内部の名前", kind = "image", kindName = "画像", partJson = JsonPrimitive("天気")),
                ),
            ),
        )

        composeRule.onNodeWithText("作成日時の分からない結果 (画像)").assertIsDisplayed()
        composeRule.onNodeWithText("作成日時の分からない結果 (「天気」の段)").assertIsDisplayed()
        composeRule.onAllNodesWithText("内部の名前", substring = true).assertCountEquals(0)
    }

    @Test
    fun addsCluesToTitlesOfSameMinute() {
        // 同じ分の結果は, 段があれば段の名前, 無ければ種類を題と読み上げに添える (TalkBack で見分けられるように)
        val time = "2026-12-01T09:30:00"
        showContent(
            Loadable(
                value = listOf(
                    InferenceResult(id = "a", kind = "image", kindName = "画像", createdAt = time),
                    InferenceResult(id = "b", kind = "ready", kindName = "学習済みのモデル", createdAt = time),
                    InferenceResult(id = "c", kind = "table", kindName = "表", createdAt = time, partJson = JsonPrimitive("天気")),
                ),
            ),
        )

        composeRule.onNodeWithText("12/1 09:30 の結果 (画像)").assertIsDisplayed()
        composeRule.onNode(hasContentDescription("詳細を見る: 12/1 09:30 の結果 (画像)")).assertHasClickAction()
        composeRule.onNode(hasContentDescription("詳細を見る: 12/1 09:30 の結果 (学習済みのモデル)")).performScrollTo().assertHasClickAction()
        composeRule.onNode(hasContentDescription("詳細を見る: 12/1 09:30 の結果 (「天気」の段)")).performScrollTo().assertHasClickAction()
    }

    @Test
    fun numbersSameTitlesAndKeepsThemWhileFiltering() {
        // 同じ分に作った同じ種類の結果は, 種類を添えても題が同じなので, 作成の順の番号を添える (一覧は新しい順)
        val newer = levelResult("n", "image", "good", "09:30").copy(createdAt = "2026-12-01T09:30:40")
        val older = levelResult("o", "image", "bad", "09:30")
        showFilterable(listOf(newer, older))

        composeRule.onNodeWithText("12/1 09:30 の結果 (画像 2)").assertIsDisplayed()
        composeRule.onNode(hasContentDescription("詳細を見る: 12/1 09:30 の結果 (画像 1)")).performScrollTo().assertHasClickAction()
        // 絞り込んで 1 件だけになっても, 題は絞り込む前の一覧で決めたまま (開く前と後で題が変わらない)
        chip("下回る").performClick()
        composeRule.onNodeWithText("12/1 09:30 の結果 (画像 1)").performScrollTo().assertIsDisplayed()
        composeRule.onAllNodesWithText("12/1 09:30 の結果 (画像 2)").assertCountEquals(0)
    }

    @Test
    fun showsEmptyMessage() {
        showContent(Loadable(value = emptyList()))

        composeRule.onNodeWithText(
            "まだ推論の結果がありません。Mac の ML-Studio で推論すると、ここに表示されます。",
        ).assertIsDisplayed()
    }

    @Test
    fun showsLoadingBeforeFirstResult() {
        showContent(Loadable(loading = true))

        composeRule.onNodeWithText("ML-Studio から読み込んでいます…").assertIsDisplayed()
    }

    @Test
    fun showsProblemAndRetries() {
        showContent(Loadable(problem = ApiProblem.Unreachable))

        composeRule.onNodeWithText("再読み込み").performClick()

        assertEquals(1, refreshed)
    }

    @Test
    fun keepsResultsWhenReloadFails() {
        showContent(Loadable(value = listOf(withBrief), problem = ApiProblem.Unreachable))

        composeRule.onNodeWithText("12/1 09:30 の結果").assertIsDisplayed()
        composeRule.onNodeWithText("再読み込み").assertIsDisplayed()
    }

    @Test
    fun opensConnectWhenUnauthorized() {
        showContent(Loadable(problem = ApiProblem.Unauthorized))

        composeRule.onNodeWithText("ML-Studio との接続を開く").performClick()

        assertEquals(1, openedConnect)
    }

    private fun withVerdict(level: String?, reason: String?, id: String = "v") = InferenceResult(
        id = id, bundle = "パッケージ $id", kind = "image", kindName = "画像", createdAt = "2026-12-02T10:00:00",
        brief = Brief(decided = "決めた $id", verdict = "unreliable", reason = "当てにならない", next = "次 $id"),
        experimentVerdictJson = buildJsonObject {
            put("level", level)
            put("reason", reason)
        },
    )

    /** 承知の上で見た結果の集まりを持つ, 画面の下に置くコンテナ (アプリでは ViewModel が持つ). */
    private fun showWithAcknowledge(results: MutableState<List<InferenceResult>>) {
        composeRule.setContent {
            var acknowledged by remember { mutableStateOf(emptySet<String>()) }
            NamedTheme {
                ResultsContent(
                    state = Loadable(value = results.value),
                    problemName = "解約の引き止め",
                    onRefresh = {},
                    onOpenConnect = {},
                    acknowledged = acknowledged,
                    onAcknowledge = { acknowledged = acknowledged + it },
                )
            }
        }
    }

    @Test
    fun showsHeadlineForEachLevelWithoutColorNames() {
        showContent(
            Loadable(
                value = listOf(
                    withVerdict("good", "比べる相手を上回りました。", "g"),
                    withVerdict("unclear", "差があるとは言えません", "u"),
                    withVerdict("excellent", "新しい段階の文", "n"),
                ),
            ),
        )

        // 読み上げは判定の見出しの文. 項目の名前「学習の評価」は別の見出しで読む. 色の名前は画面の文に含めない
        composeRule.onNode(hasText("比べる相手を上回りました。")).assertIsDisplayed()
        composeRule.onNode(hasText("差があるとは言えません")).assertIsDisplayed()
        // 知らない段階は灰と同じ. 見出しは「判定できません」で, 段階の文は次の行に別の文で表示する
        composeRule.onNode(hasText("学習の評価: 判定できない")).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("新しい段階の文").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("赤", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("灰", substring = true).assertDoesNotExist()
        // 緑, 黄, 灰は要約を隠さず, 「承知の上で結論を見る」も表示しない
        composeRule.onNodeWithText("決めた g").assertIsDisplayed()
        composeRule.onNodeWithText("決めた u").assertIsDisplayed()
        // 画面の高さに収まらないので, 下へ送ってから確認する
        composeRule.onNodeWithText("決めた n").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("承知の上で結論を見る").assertDoesNotExist()
    }

    @Test
    fun showsGrayHeadlineWithRealReasonOnNextLine() {
        showContent(Loadable(value = listOf(withVerdict(null, "この実験は判定に使う数を記録していません"))))

        composeRule.onNode(hasText("学習の評価: 判定できない")).assertIsDisplayed()
        composeRule.onNodeWithText("この実験は判定に使う数を記録していません").assertIsDisplayed()
        composeRule.onNodeWithText("決めた v").assertIsDisplayed()
    }

    @Test
    fun showsGrayHeadlineWhenNoReason() {
        showContent(Loadable(value = listOf(withVerdict(null, null))))

        composeRule.onNode(hasText("学習の評価: 判定できない")).assertIsDisplayed()
    }

    @Test
    fun showsOnlyLevelBadgeWhenColoredLevelHasNoReason() {
        showContent(Loadable(value = listOf(withVerdict("bad", null))))

        // 見出しが無いときは次の行を出さず, バッジの段階の名前 (ML-Studio の levels) だけで伝える
        composeRule.onNode(hasText("学習の評価: 下回る")).assertIsDisplayed()
        composeRule.onNode(hasText("比べる相手を明らかに下回りました。")).assertDoesNotExist()
    }

    @Test
    fun omitsVerdictLineWhenAbsent() {
        showContent(Loadable(value = listOf(withBrief)))

        // 判定が無い結果のカードは, 学習の評価の見出しを表示しない (1 件だけなので絞り込みの組も出ない)
        composeRule.onAllNodes(hasText("学習の評価")).assertCountEquals(0)
    }

    @Test
    fun hidesBriefForRedUntilAcknowledged() {
        showContent(Loadable(value = listOf(withVerdict("bad", "比べる相手を明らかに下回りました。"))))

        // 判定の見出しは隠さず, 要約の全体を隠して案内を表示する
        composeRule.onNode(hasText("比べる相手を明らかに下回りました。"))
            .assertIsDisplayed()
        composeRule.onNodeWithText("結論はまだ出していません。")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
            .assertIsDisplayed()
        composeRule.onNodeWithText("決めた v").assertDoesNotExist()
        composeRule.onNodeWithText("当てにならない").assertDoesNotExist()
        composeRule.onNodeWithText("次 v").assertDoesNotExist()
    }

    @Test
    fun readsHeldBriefAndButtonForScreenReader() {
        showContent(Loadable(value = listOf(withVerdict("bad", "比べる相手を明らかに下回りました。"))))

        // 隠していることと理由は 1 つの見出しとして読み, ボタンはタップできる部品として読む
        composeRule.onNode(hasText("結論を出していません", substring = true))
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        composeRule.onNodeWithText("承知の上で結論を見る")
            .assertHasClickAction()
            // 読み上げには結果の題を添える (カードが複数あっても何の結論か分かるため)
            .assert(hasContentDescription("承知の上で結論を見る: 12/2 10:00 の結果"))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        // 結果のカードの名前は見出し
        composeRule.onNodeWithText("12/2 10:00 の結果").assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
    }

    @Test
    fun showsBriefAfterAcknowledgeAndOnlyForTheTappedResult() {
        val results = mutableStateOf(listOf(withVerdict("bad", "下回りました", "a"), withVerdict("bad", "下回りました", "b")))
        showWithAcknowledge(results)

        composeRule.onAllNodesWithText("承知の上で結論を見る")[0].performClick()

        composeRule.onNodeWithText("決めた a").assertIsDisplayed()
        composeRule.onNodeWithText("次 a").assertIsDisplayed()
        composeRule.onNodeWithText("決めた b").assertDoesNotExist()
        composeRule.onAllNodesWithText("承知の上で結論を見る").assertCountEquals(1)
    }

    @Test
    fun keepsAcknowledgedWithTheResultWhenOrderChanges() {
        val a = withVerdict("bad", "下回りました", "a")
        val b = withVerdict("bad", "下回りました", "b")
        val results = mutableStateOf(listOf(a, b))
        showWithAcknowledge(results)
        composeRule.onAllNodesWithText("承知の上で結論を見る")[0].performClick()

        // 新しい結果が先頭に入って並びが変わっても, 見た状態は結果 a に付いたまま
        results.value = listOf(withVerdict("bad", "下回りました", "c"), a, b)

        composeRule.onNodeWithText("決めた a").assertIsDisplayed()
        composeRule.onNodeWithText("決めた b").assertDoesNotExist()
        composeRule.onNodeWithText("決めた c").assertDoesNotExist()
    }

    @Test
    fun showsNoButtonWhenRedHasNoBrief() {
        showContent(
            Loadable(
                value = listOf(
                    InferenceResult(
                        id = "x",
                        experimentVerdictJson = buildJsonObject {
                            put("level", "bad")
                            put("reason", "下回りました")
                        },
                    ),
                ),
            ),
        )

        composeRule.onNode(hasText("下回りました")).assertIsDisplayed()
        composeRule.onNodeWithText("承知の上で結論を見る").assertDoesNotExist()
        composeRule.onNode(hasContentDescription("要約 なし")).assertIsDisplayed()
    }

    @Test
    fun opensDetailWithResultIdFromEachCard() {
        val opened = mutableListOf<String>()
        composeRule.setContent {
            NamedTheme {
                ResultsContent(
                    state = Loadable(value = listOf(withBrief, withoutBrief)),
                    problemName = "解約の引き止め",
                    onRefresh = {},
                    onOpenConnect = {},
                    onOpenDetail = { opened += it },
                )
            }
        }

        composeRule.onNode(hasContentDescription("詳細を見る: 12/1 09:30 の結果")).assertHasClickAction().performClick()
        composeRule.onNode(hasContentDescription("詳細を見る: 作成日時の分からない結果 (学習済みのモデル)")).performScrollTo().performClick()

        assertEquals(listOf("r2", "r1"), opened)
    }

    private val bannerText = "ML-Studio に接続できません。11/30 21:05 の時点の一覧です。"

    @Test
    fun showsSnapshotWithBannerAndProblemAndNoDetailButton() {
        showContent(
            Loadable(
                problem = ApiProblem.Unreachable,
                snapshot = Snapshot(listOf(withBrief, withoutBrief), "2026-11-30T21:05:00"),
            ),
        )

        // 誤りの文, 帯, 一覧のキャッシュの中身が一緒に表示される
        composeRule.onNodeWithText("再読み込み").assertIsDisplayed()
        composeRule.onNodeWithText(bannerText).assertIsDisplayed()
        composeRule.onNodeWithText("12/1 09:30 の結果").assertIsDisplayed()
        composeRule.onNodeWithText("解約しそうな顧客を見分けます").assertIsDisplayed()
        // 値の無い欄は「-」
        assertTrue(composeRule.onAllNodesWithText("-").fetchSemanticsNodes().isNotEmpty())
        // 一覧のキャッシュからは詳細 (と共有) を開かせない
        composeRule.onAllNodesWithText("詳細を見る").assertCountEquals(0)
        composeRule.onNodeWithText("接続するまで結果の詳細は開けません。").assertIsDisplayed()
    }

    @Test
    fun keepsRedVerdictHoldInSnapshot() {
        showContent(
            Loadable(
                problem = ApiProblem.TimedOut,
                snapshot = Snapshot(listOf(withVerdict("bad", "比べる相手を明らかに下回りました。")), "2026-11-30T21:05:00"),
            ),
        )

        // 一覧のキャッシュでも, 赤の判定の結論は隠したまま
        composeRule.onNodeWithText(bannerText).assertIsDisplayed()
        composeRule.onNodeWithText("結論はまだ出していません。").assertIsDisplayed()
        composeRule.onNodeWithText("決めた v").assertDoesNotExist()
    }

    @Test
    fun readsBannerForScreenReaderAndInDarkTheme() {
        composeRule.setContent {
            NamedTheme(darkTheme = true) {
                ResultsContent(
                    state = Loadable(
                        problem = ApiProblem.Unreachable,
                        snapshot = Snapshot(listOf(withBrief), "2026-11-30T21:05:00"),
                    ),
                    problemName = "解約の引き止め",
                    onRefresh = {},
                    onOpenConnect = {},
                )
            }
        }

        // 表示されたときに読み上げる帯 (liveRegion)
        composeRule.onNode(
            hasText(bannerText) and SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion),
        ).assertIsDisplayed()
    }

    @Test
    fun showsNoSnapshotForUnauthorized() {
        showContent(Loadable(problem = ApiProblem.Unauthorized))

        composeRule.onNodeWithText(bannerText).assertDoesNotExist()
    }

    private fun levelResult(id: String, kind: String, level: String?, time: String) = InferenceResult(
        id = id, bundle = "パッケージ $id", kind = kind, kindName = kindNameOf(kind), createdAt = "2026-12-01T$time:00",
        brief = Brief(decided = "決めた $id", verdict = "reliable", reason = "当てになる", next = "次 $id"),
        experimentVerdictJson = level?.let { buildJsonObject { put("level", it) } },
    )

    /** 絞り込みを持つ画面を表示する. 持ち主は MainViewModel だが, ここでは remember で持つ. */
    private fun showFilterable(results: List<InferenceResult>, initial: ResultsFilter = ResultsFilter()) {
        composeRule.setContent {
            NamedTheme {
                var filter by remember { mutableStateOf(initial) }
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

    /**
     * 絞り込みのチップ. 帯の「絞り込み」でシートを開いてから探す.
     * カードの中の同じ文字 (種類など) と区別するため, タップできる部品に絞る.
     */
    private fun chip(text: String): SemanticsNodeInteraction {
        composeRule.openResultsFilter()
        return composeRule.onNode(hasText(text) and hasClickAction())
    }

    private val filterTargets = listOf(
        levelResult("g", "image", "good", "01:00"),
        levelResult("y", "ready", "unclear", "02:00"),
        levelResult("r", "image", "bad", "03:00"),
        levelResult("n", "ready", null, "04:00"),
    )

    // 絞り込みの対象のカードの題 (緑の画像, 黄の学習済みのモデル, 赤の画像, 灰の学習済みのモデル)
    private val greenImage = "12/1 01:00 の結果"
    private val yellowReady = "12/1 02:00 の結果"
    private val redImage = "12/1 03:00 の結果"
    private val grayReady = "12/1 04:00 の結果"

    @Test
    fun filterChipsShowTextAndKindsOnlyWhenTwoOrMore() {
        showFilterable(filterTargets)

        chip("上回る").assertIsDisplayed()
        chip("差がはっきりしない").assertIsDisplayed()
        chip("下回る").assertIsDisplayed()
        chip("判定できない").assertIsDisplayed()
        chip("画像").assertIsDisplayed()
        chip("学習済みのモデル").assertIsDisplayed()
        // TalkBack では「推論パッケージの種類 画像」と読み上げられる. 選んだ状態は contentDescription を付けても変わらない
        composeRule.onNode(hasContentDescription("推論パッケージの種類 画像") and hasClickAction()).assertIsDisplayed().assertIsNotSelected().performClick()
        composeRule.onNode(hasContentDescription("推論パッケージの種類 画像") and hasClickAction()).assertIsSelected()
        composeRule.onNode(hasContentDescription("推論パッケージの種類 学習済みのモデル") and hasClickAction()).assertIsDisplayed()
        // 組の名前は見出しとして読ませる
        composeRule.openResultsFilter()
        composeRule.onAllNodes(hasText("学習の評価") and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
            .onFirst().assertExists()
    }

    @Test
    fun showsOnlyLevelChipsPresentInList() {
        // 緑と赤の画像だけの一覧では, 判定のチップは「上回る」と「下回る」だけ (押しても 0 件になるチップは出さない)
        showFilterable(filterTargets.filter { it.kind == "image" })

        chip("上回る").assertIsDisplayed()
        chip("下回る").assertIsDisplayed()
        composeRule.onAllNodes(hasText("差がはっきりしない") and hasClickAction()).assertCountEquals(0)
        composeRule.onAllNodes(hasText("判定できない") and hasClickAction()).assertCountEquals(0)
    }

    @Test
    fun hidesAllChipsForSingleResult() {
        // 結果が 1 件だけなら, 判定の組も種類の組も表示しない (絞る意味が無く, 結論が下に押し出されるため)
        showFilterable(filterTargets.filter { it.id == "g" })

        composeRule.onAllNodes(hasText("上回る") and hasClickAction()).assertCountEquals(0)
        composeRule.onAllNodes(hasText("画像") and hasClickAction()).assertCountEquals(0)
        composeRule.onNodeWithText("決めた g").assertIsDisplayed()
    }

    @Test
    fun hidesKindChipsWhenOnlyOneKind() {
        showFilterable(filterTargets.filter { it.kind == "image" })

        chip("上回る").assertIsDisplayed()
        composeRule.onAllNodes(hasText("画像") and hasClickAction()).assertCountEquals(0)
    }

    @Test
    fun levelChipNarrowsListAndReportsSelectedState() {
        showFilterable(filterTargets)

        chip("下回る").assertIsNotSelected().performClick()
        chip("下回る").assertIsSelected()
        composeRule.onNodeWithText(redImage).assertIsDisplayed()
        composeRule.onAllNodesWithText(greenImage).assertCountEquals(0)
        composeRule.onAllNodesWithText(yellowReady).assertCountEquals(0)
        composeRule.onNodeWithText("4 件のうち 1 件を表示しています。").assertIsDisplayed()
        // 赤の結論は絞り込んでも隠れたまま
        composeRule.onNodeWithText("結論はまだ出していません。").assertIsDisplayed()
        composeRule.onNodeWithText("決めた r").assertDoesNotExist()
    }

    @Test
    fun kindAndLevelCombine() {
        showFilterable(filterTargets)

        chip("学習済みのモデル").performClick()
        composeRule.onNodeWithText(yellowReady).assertIsDisplayed()
        composeRule.onNodeWithText(grayReady).assertIsDisplayed()
        composeRule.onAllNodesWithText(redImage).assertCountEquals(0)
        chip("判定できない").performClick()
        composeRule.onNodeWithText(grayReady).assertIsDisplayed()
        composeRule.onAllNodesWithText(yellowReady).assertCountEquals(0)
    }

    @Test
    fun kindChipAloneShowsOnlyThatKindAndTapAgainClearsIt() {
        showFilterable(filterTargets)

        chip("画像").performScrollTo().performClick()
        composeRule.onNodeWithText(greenImage).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(redImage).performScrollTo().assertIsDisplayed()
        composeRule.onAllNodesWithText(yellowReady).assertCountEquals(0)
        composeRule.onAllNodesWithText(grayReady).assertCountEquals(0)
        composeRule.onNodeWithText("4 件のうち 2 件を表示しています。").performScrollTo().assertIsDisplayed()

        chip("画像").performScrollTo().performClick()
        composeRule.onNodeWithText(yellowReady).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(grayReady).performScrollTo().assertIsDisplayed()
        composeRule.onAllNodesWithText("4 件のうち", substring = true).assertCountEquals(0)
    }

    @Test
    fun severalLevelsAreAddedInsideOneKind() {
        showFilterable(filterTargets)

        chip("画像").performScrollTo().performClick()
        chip("下回る").performScrollTo().performClick()
        composeRule.onNodeWithText(redImage).performScrollTo().assertIsDisplayed()
        composeRule.onAllNodesWithText(greenImage).assertCountEquals(0)

        // 「上回る」を追加すると, 画像のうち「上回る」か「下回る」の結果が表示される. 学習済みのモデルは表示されない
        chip("上回る").performScrollTo().performClick()
        composeRule.onNodeWithText(redImage).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(greenImage).performScrollTo().assertIsDisplayed()
        composeRule.onAllNodesWithText(yellowReady).assertCountEquals(0)
        composeRule.onAllNodesWithText(grayReady).assertCountEquals(0)
        composeRule.onNodeWithText("4 件のうち 2 件を表示しています。").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun levelChipTapAgainRemovesOnlyTheLevelFilter() {
        showFilterable(filterTargets)

        chip("画像").performScrollTo().performClick()
        chip("下回る").performScrollTo().performClick()
        composeRule.onAllNodesWithText(greenImage).assertCountEquals(0)

        // 「下回る」を外すと, 種類の絞り込みだけが残る
        chip("下回る").performScrollTo().performClick()
        chip("下回る").assertIsNotSelected()
        chip("画像").assertIsSelected()
        composeRule.onNodeWithText(greenImage).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(redImage).performScrollTo().assertIsDisplayed()
        composeRule.onAllNodesWithText(yellowReady).assertCountEquals(0)
        composeRule.onNodeWithText("4 件のうち 2 件を表示しています。").assertIsDisplayed()
    }

    @Test
    fun showsNoMatchMessageAndClearsFilter() {
        // 「下回る」を選んだ後に, 再読み込みで赤の結果が消えた一覧. 選んでいる段階のチップは残る
        showFilterable(filterTargets.filter { it.id != "r" }, ResultsFilter(levels = setOf(VerdictLevel.Bad)))

        chip("下回る").assertIsSelected()
        composeRule.onNodeWithText("条件に合う結果はありません。").assertIsDisplayed()
        composeRule.onNodeWithText("絞り込みを外す").assertHasClickAction().performClick()
        composeRule.onNodeWithText(greenImage).assertIsDisplayed()
        // 外した後は一覧に赤が無いので, 「下回る」のチップも消える
        composeRule.onAllNodes(hasText("下回る") and hasClickAction()).assertCountEquals(0)
        composeRule.onAllNodesWithText("条件に合う結果はありません。").assertCountEquals(0)
    }

    @Test
    fun filterBandIsOneLineAndFirstCardStartsInTopQuarter() {
        showFilterable(filterTargets)

        // シートを開くまで, チップは画面に出さない. 帯は「絞り込み」のボタンだけ
        composeRule.onAllNodes(hasText("上回る") and hasClickAction()).assertCountEquals(0)
        composeRule.onNode(hasText("絞り込み") and hasClickAction()).assertIsDisplayed()
        // 最初の結果のカードは, 画面の上から 4 分の 1 までに始まる
        val rootHeight = composeRule.onRoot().fetchSemanticsNode().size.height
        val firstTop = composeRule.onNodeWithText(greenImage).fetchSemanticsNode().positionInRoot.y
        assertTrue("最初のカードの位置 $firstTop / $rootHeight", firstTop < rootHeight / 4f)
    }

    @Test
    fun selectedConditionsAreShownInBandAfterClosingSheet() {
        showFilterable(filterTargets)

        chip("下回る").performClick()
        chip("画像").performScrollTo().performClick()
        composeRule.closeResultsFilter()

        // 選んだ条件は帯に並び, 読み上げでは何の絞り込みかを添える. 帯の条件はタップできる部品ではない
        composeRule.onNode(hasContentDescription("絞り込み中: 学習の評価 下回る")).assertIsDisplayed()
        composeRule.onNode(hasContentDescription("絞り込み中: 推論パッケージの種類 画像")).assertIsDisplayed()
        composeRule.onAllNodes(hasText("下回る") and hasClickAction()).assertCountEquals(0)
        composeRule.onNodeWithText("4 件のうち 1 件を表示しています。").assertIsDisplayed()
    }

    @Test
    fun cardShowsKindTagNextToTitleAndTrainingBadgeOnSecondLine() {
        showFilterable(filterTargets.filter { it.id == "g" })

        val title = composeRule.onNodeWithText(greenImage).fetchSemanticsNode()
        val kind = composeRule.onNode(hasContentDescription("推論パッケージの種類 画像")).fetchSemanticsNode()
        val badge = composeRule.onNodeWithText("学習の評価: 上回る").fetchSemanticsNode()
        // 種類の小さなカードは題と同じ 1 行目, 学習の評価のバッジはその下
        assertTrue(kind.boundsInRoot.top < title.boundsInRoot.bottom && kind.boundsInRoot.bottom > title.boundsInRoot.top)
        assertTrue(badge.boundsInRoot.top >= title.boundsInRoot.bottom)
        // 学習の評価のバッジは, 要約 (決めたこと) より上
        val decided = composeRule.onNode(hasContentDescription("決めたこと 決めた g")).fetchSemanticsNode()
        assertTrue(badge.boundsInRoot.bottom <= decided.boundsInRoot.top)
    }

    @Test
    fun heldCardPutsDetailButtonOnTheAcknowledgeRow() {
        showFilterable(filterTargets.filter { it.id == "r" })

        val show = composeRule.onNodeWithText("承知の上で結論を見る").fetchSemanticsNode().boundsInRoot
        val detail = composeRule.onNode(hasContentDescription("詳細を見る: $redImage")).fetchSemanticsNode().boundsInRoot
        // 2 つのボタンは同じ行に並ぶ (縦の範囲が重なり, 「詳細を見る」が右)
        assertTrue(detail.top < show.bottom && detail.bottom > show.top)
        assertTrue(detail.left >= show.right)
    }

    @Test
    fun countIsReadInsideSheetWhileOpen() {
        showFilterable(filterTargets)

        chip("下回る").performClick()
        // シートを開いている間は, 件数の文はシートの中の読み上げの入れ物にだけある (後ろの画面はモーダルの間読まれないため)
        val inSheet = hasAnyAncestor(hasTestTag(FILTER_SHEET_TAG))
        val live = SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion)
        composeRule.onNode(hasText("4 件のうち 1 件を表示しています。") and live and inSheet).assertExists()
        composeRule.onAllNodesWithText("4 件のうち 1 件を表示しています。").assertCountEquals(1)
        // 閉じると, 帯の下に戻る
        composeRule.closeResultsFilter()
        composeRule.onNodeWithText("4 件のうち 1 件を表示しています。").assertIsDisplayed()
    }

    @Test
    fun sheetStaysOpenAfterRecreate() {
        // 画面を回したときと同じく, 保存した状態から作り直しても, シートは開いたまま
        val restoration = StateRestorationTester(composeRule)
        restoration.setContent {
            NamedTheme {
                var filter by remember { mutableStateOf(ResultsFilter()) }
                ResultsContent(
                    state = Loadable(value = filterTargets),
                    problemName = "解約の引き止め",
                    onRefresh = {},
                    onOpenConnect = {},
                    filter = filter,
                    onFilterChange = { filter = it },
                )
            }
        }
        composeRule.openResultsFilter()

        restoration.emulateSavedInstanceStateRestore()

        composeRule.waitUntil(5_000) { composeRule.onAllNodes(hasTestTag(FILTER_SHEET_TAG)).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun sheetClosesWhenChoicesDisappear() {
        // 再読み込みで結果が 1 件に減り, 選べるチップが無くなったら, シートは閉じる
        val shown = mutableStateOf(filterTargets)
        composeRule.setContent {
            NamedTheme {
                ResultsContent(state = Loadable(value = shown.value), problemName = "解約の引き止め", onRefresh = {}, onOpenConnect = {})
            }
        }
        composeRule.openResultsFilter()

        shown.value = filterTargets.take(1)

        composeRule.waitUntil(5_000) { composeRule.onAllNodes(hasTestTag(FILTER_SHEET_TAG)).fetchSemanticsNodes().isEmpty() }
        composeRule.onAllNodes(hasText("絞り込み") and hasClickAction()).assertCountEquals(0)
    }

    @Test
    fun filterChipsHave48dpTouchTarget() {
        showFilterable(filterTargets)

        chip("上回る").assertTouchHeightIsEqualTo(48.dp)
    }

    @Test
    fun filterWorksOnSnapshotToo() {
        composeRule.setContent {
            NamedTheme {
                var filter by remember { mutableStateOf(ResultsFilter()) }
                ResultsContent(
                    state = Loadable(
                        problem = ApiProblem.TimedOut,
                        snapshot = Snapshot(filterTargets, "2026-11-30T21:05:00"),
                    ),
                    problemName = "解約の引き止め",
                    onRefresh = {},
                    onOpenConnect = {},
                    filter = filter,
                    onFilterChange = { filter = it },
                )
            }
        }

        chip("下回る").performClick()
        composeRule.onNodeWithText(redImage).assertIsDisplayed()
        composeRule.onAllNodesWithText(greenImage).assertCountEquals(0)
        // 赤で隠す決まりは一覧のキャッシュでも同じ
        composeRule.onNodeWithText("結論はまだ出していません。").assertIsDisplayed()
        composeRule.onNodeWithText("決めた r").assertDoesNotExist()
    }
}
