package io.github.victor_von_pooh.mlmobile.ui.problems

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.victor_von_pooh.mlmobile.data.ApiProblem
import io.github.victor_von_pooh.mlmobile.data.ApiResult
import io.github.victor_von_pooh.mlmobile.data.PartProgress
import io.github.victor_von_pooh.mlmobile.data.Problem
import io.github.victor_von_pooh.mlmobile.data.Snapshot
import io.github.victor_von_pooh.mlmobile.data.StageProgress
import io.github.victor_von_pooh.mlmobile.ui.common.Loadable
import io.github.victor_von_pooh.mlmobile.ui.common.PARTIAL_MARK_TAG
import io.github.victor_von_pooh.mlmobile.ui.common.StatusMeaning
import io.github.victor_von_pooh.mlmobile.ui.common.statusMarkTag
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** 問題の一覧と進捗の画面のテスト. */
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

    /** 段階が済み, 実行中, 未着手のどれかだけで, 手を入れる段階が無い問題. */
    private val calm = Problem(
        id = "fedcba987654",
        name = "売上の予測",
        progress = mapOf("problem" to StageProgress("done"), "data" to StageProgress("running"), "model" to StageProgress("none")),
    )

    @Test
    fun listsProblemsWithActionFirst() {
        // ML-Studio が返した順は, 売上の予測 (手を入れる段階が無い), 解約の引き止め (古い), 図形の写真の仕分け (前提が不足).
        // 手を入れる 2 件を上に, 返した順のまま並べる
        show(Loadable(value = listOf(calm, churn, shapes)))

        val top = listOf("解約の引き止め", "図形の写真の仕分け", "売上の予測").map { name ->
            composeRule.onNodeWithText(name).fetchSemanticsNode().positionInRoot.y
        }
        assertEquals(top.sorted(), top)
    }

    /** タップされた問題の記録. */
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

    /** 問題 [name] のカード. タップできるカードは中の文を 1 つにまとめるので, 名前を含むタップできる部品で探す. */
    private fun card(name: String) = composeRule.onNode(hasText(name, substring = true) and hasClickAction())

    private fun SemanticsNodeInteraction.assertStateDescription(expected: String): SemanticsNodeInteraction =
        assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, expected))

    /**
     * 段階の行. タップできる行は中の文を 1 つにまとめるので, 段階の名前を含むタップできる部品で探す. [index] は一覧の何番目のカードか.
     * 段階の名前が text でなく contentDescription に入る行 (状態が無い段階) もあるので, どちらでも探す.
     * 別の行の説明文に名前が入っていても拾わないよう, 名前は完全一致で探す.
     */
    private fun stageRow(stage: String, index: Int = 0) =
        composeRule.onAllNodes(
            (hasText(stage) or hasContentDescription("$stage なし")) and hasClickAction(),
        )[index]

    /** 段階の行の中の文を読み上げの順に並べたもの. */
    private fun rowTexts(stage: String, index: Int = 0): List<String> =
        stageRow(stage, index).fetchSemanticsNode().config[SemanticsProperties.Text].map { it.text }

    @Test
    fun showsStagesAndStates() {
        show(Loadable(value = listOf(churn, shapes)))

        card("解約の引き止め").assertIsDisplayed()
        card("図形の写真の仕分け").assertIsDisplayed()
        // 段階の名前の直後にその段階の状態の名前を読む (ML-Studio と同じ語)
        listOf(
            "問題の設定" to "済み",
            "データの分析" to "古い",
            "モデルの作成・選定" to "未着手",
            "推論" to "不明",
        ).forEach { (stage, state) ->
            assertEquals(stage, state, rowTexts(stage)[1])
        }
        // 状態の短い文は状態の名前の後に表示する
        assertEquals("学習のプロジェクトを書き出しました", rowTexts("問題の設定")[2])
        assertEquals("前提が不足", rowTexts("問題の設定", 1)[1])
        assertEquals("不要", rowTexts("データの分析", 1)[1])
    }

    @Test
    fun showsDashForUnreadableStage() {
        show(Loadable(value = listOf(churn)))

        // 状態が無い段階は, 画面には「-」を表示し, 読み上げは「学習・評価 なし」になる
        assertEquals(listOf("-"), rowTexts("学習・評価"))
        val spoken = stageRow("学習・評価").fetchSemanticsNode().config[SemanticsProperties.ContentDescription]
        assertEquals(listOf("学習・評価 なし"), spoken)
    }

    @Test
    fun readsReasonInDetailOfUnreadableStage() {
        show(Loadable(value = listOf(churn)))

        stageRow("学習・評価").performClick()
        // 詳細の読み上げは「なし」で終わらず, 理由の行も含む
        composeRule.onNodeWithContentDescription("なし。この段階の進捗を読み込めませんでした。").assertIsDisplayed()
    }

    @Test
    fun showsPartsAndOpensPartProgress() {
        val umbrella = Problem(
            id = "abcdefabcdef",
            name = "傘を持っていくか",
            progress = mapOf("data" to StageProgress("none", "「傘」の段: データの分析がまだです")),
            parts = listOf("天気", "傘"),
            partProgress = listOf(
                PartProgress("天気", mapOf("data" to StageProgress("done"), "train" to StageProgress("running"))),
                PartProgress("傘", mapOf("data" to StageProgress("none"))),
            ),
        )
        // 2 件目は手を入れる段階が無い問題にする (手を入れる問題は上に並ぶので, 段の行の位置がずれないため)
        show(Loadable(value = listOf(umbrella, calm)))

        // 段の名前を並べ, 段を選ばない進捗の文は段の名前付きのまま
        composeRule.onNodeWithText("段: 天気、傘").assertIsDisplayed()
        assertEquals("「傘」の段: データの分析がまだです", rowTexts("データの分析")[2])
        // 段ごとの進捗は既定で閉じる. 段が 1 つの問題には欄が無い
        composeRule.onNodeWithText("1 段目「天気」").assertDoesNotExist()
        composeRule.onAllNodesWithText("段ごとの進捗を見る").assertCountEquals(1)

        composeRule.onNodeWithText("段ごとの進捗を見る").assertStateDescription("閉じています").performClick()
        // 段の見出しは ML-Studio の段のカードの題と同じ呼び名
        composeRule.onNodeWithText("1 段目「天気」").assertIsDisplayed()
        composeRule.onNodeWithText("2 段目「傘」").assertIsDisplayed()
        composeRule.onNodeWithText("段ごとの進捗を閉じる").assertStateDescription("開いています")
        // 段ごとの行は 4 つの段階 (推論は段ごとに無い). 上の 5 行に続いて, 天気, 傘の順
        assertEquals("済み", rowTexts("データの分析", 1)[1])
        assertEquals("実行中", rowTexts("学習・評価", 1)[1])
        assertEquals("未着手", rowTexts("データの分析", 2)[1])
        composeRule.onAllNodes((hasText("推論") or hasContentDescription("推論 なし")) and hasClickAction()).assertCountEquals(2)
        // 段の行も単独で詳細を開ける. 問題は選ばれない
        stageRow("データの分析", 1).performClick()
        stageRow("データの分析", 1).assertStateDescription("開いています")
        stageRow("データの分析", 0).assertStateDescription("閉じています")
        assertEquals(emptyList<String>(), selected)
    }

    @Test
    fun opensAndClosesStageDetail() {
        show(Loadable(value = listOf(churn)))

        // 開く前は, 理由の全文も戻る段階も表示されない
        composeRule.onNodeWithText("理由:", substring = true).assertDoesNotExist()
        stageRow("データの分析").assertStateDescription("閉じています").performClick()

        composeRule.onNodeWithText("理由: 問題の答えが変わりました").assertIsDisplayed()
        stageRow("データの分析").assertStateDescription("開いています")
        // カードをタップしたのではないので, 問題は選ばれない
        assertEquals(emptyList<String>(), selected)

        stageRow("データの分析").performClick()
        composeRule.onNodeWithText("理由:", substring = true).assertDoesNotExist()
    }

    @Test
    fun stageRowReadsNameStateAndReasonAsOneButtonThatIsAtLeast48dp() {
        show(Loadable(value = listOf(churn)))

        // 名前, 状態, 理由の 1 行を 1 つのボタンとして読み, 開閉は stateDescription で伝える.
        // ダブルタップで開いて「開いています」と読まれることは, opensAndClosesStageDetail で確認している
        val row = stageRow("データの分析")
        row.assertStateDescription("閉じています").assertHeightIsAtLeast(48.dp)
        assertEquals(Role.Button, row.fetchSemanticsNode().config.getOrNull(SemanticsProperties.Role))
        assertEquals(listOf("データの分析", "古い", "問題の答えが変わりました"), rowTexts("データの分析"))
    }

    @Test
    fun keepsDetailOpenWhenSnapshotIsReplacedByFreshList() {
        // 最後に読めた一覧で開いた行は, 再読み込みに成功して新しい一覧に替わっても開いたままにする
        var state by mutableStateOf(
            Loadable(problem = ApiProblem.Unreachable, snapshot = Snapshot(listOf(churn), "2026-11-30T21:05:00")),
        )
        composeRule.setContent {
            MLMobileTheme {
                ProblemsContent(
                    state = state,
                    selectedId = null,
                    onRefresh = {},
                    onSelect = {},
                    onOpenConnect = {},
                )
            }
        }
        stageRow("データの分析").performClick()
        composeRule.onNodeWithText("理由: 問題の答えが変わりました").assertIsDisplayed()

        composeRule.runOnIdle { state = Loadable(value = listOf(churn)) }

        composeRule.onNodeWithText("理由: 問題の答えが変わりました").assertIsDisplayed()
    }

    @Test
    fun keepsStageDetailOpenAfterRestorationAndRefresh() {
        var state by mutableStateOf(Loadable(value = listOf(churn)))
        val tester = StateRestorationTester(composeRule)
        tester.setContent {
            MLMobileTheme {
                ProblemsContent(state = state, selectedId = null, onRefresh = {}, onSelect = {}, onOpenConnect = {})
            }
        }
        stageRow("データの分析").performClick()
        composeRule.onNodeWithText("理由: 問題の答えが変わりました").assertIsDisplayed()

        // 横向きから縦向きへ戻るときのように, 画面を再生成する
        tester.emulateSavedInstanceStateRestore()

        composeRule.onNodeWithText("理由: 問題の答えが変わりました").assertIsDisplayed()
        stageRow("データの分析").assertStateDescription("開いています")
        // タップしていない行は閉じたまま
        stageRow("モデルの作成・選定").assertStateDescription("閉じています")
        assertEquals(1, composeRule.onAllNodesWithText("理由:", substring = true).fetchSemanticsNodes().size)

        // プルダウンで再取得して新しい一覧になっても, 開いたまま
        composeRule.runOnIdle { state = Loadable(value = listOf(churn.copy(name = "解約の引き止め"))) }

        composeRule.onNodeWithText("理由: 問題の答えが変わりました").assertIsDisplayed()
        stageRow("データの分析").assertStateDescription("開いています")
        stageRow("モデルの作成・選定").assertStateDescription("閉じています")
    }

    @Test
    fun explainsMissingReasonAndUnreadableStage() {
        show(Loadable(value = listOf(churn)))

        stageRow("モデルの作成・選定").performClick()
        composeRule.onNodeWithText("理由は ML-Studio から返っていません。").assertIsDisplayed()
        stageRow("学習・評価").performClick()
        composeRule.onNodeWithText("この段階の進捗を読み込めませんでした。").assertIsDisplayed()
        // ML-Studio で行う操作の案内は作らない. 「ML-Studio」を含む文は, 理由が無いときの 1 つだけ
        composeRule.onAllNodesWithText("ML-Studio", substring = true).assertCountEquals(1)
        composeRule.onAllNodesWithText("手順", substring = true).assertCountEquals(0)
    }

    @Test
    fun showsBackStageOnlyWhenResponseHasIt() {
        val stale = Problem(
            id = "ffffeeeedddd",
            name = "古い問題",
            progress = mapOf("model" to StageProgress("blocked", "データの分析のデータがありません", "data")),
        )
        show(Loadable(value = listOf(stale)))

        stageRow("モデルの作成・選定").performClick()
        composeRule.onNodeWithText("戻る段階: データの分析").assertIsDisplayed()
        stageRow("問題の設定").performClick()
        composeRule.onAllNodesWithText("戻る段階", substring = true).assertCountEquals(1)
    }

    @Test
    fun opensDetailOfSnapshotList() {
        // 最後に読めた一覧を表示している間も開ける (読めた時点の値)
        show(
            Loadable(
                problem = ApiProblem.Unreachable,
                snapshot = Snapshot(listOf(churn), "2026-11-30T21:05:00"),
            ),
        )

        stageRow("データの分析").performClick()
        composeRule.onNodeWithText("理由: 問題の答えが変わりました").assertIsDisplayed()
    }

    @Test
    fun showsEmptyList() {
        show(Loadable(value = emptyList()))

        composeRule.onNodeWithText("問題がありません", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("問題をタップして選ぶと", substring = true).assertDoesNotExist()
    }

    @Test
    fun showsHintOnlyBeforeSelecting() {
        show(Loadable(value = listOf(churn, shapes)))
        composeRule.onNodeWithText("問題をタップして選ぶと", substring = true).assertIsDisplayed()
    }

    @Test
    fun hidesHintAfterSelecting() {
        show(Loadable(value = listOf(churn, shapes)), selectedId = churn.id)
        composeRule.onNodeWithText("問題をタップして選ぶと", substring = true).assertDoesNotExist()
    }

    @Test
    fun marksEachStageByState() {
        show(Loadable(value = listOf(churn)))

        val inStrip = hasAnyAncestor(hasTestTag(STAGE_STRIP_TAG))
        fun marks(meaning: StatusMeaning, strip: Boolean) = composeRule.onAllNodes(
            hasTestTag(statusMarkTag(meaning)) and if (strip) inStrip else !inStrip,
            useUnmergedTree = true,
        )
        // 段階の行: 済みは緑の印, 古いは黄の印, 未着手と不明と「-」は灰の印
        marks(StatusMeaning.Good, strip = false).assertCountEquals(1)
        marks(StatusMeaning.Caution, strip = false).assertCountEquals(1)
        marks(StatusMeaning.Neutral, strip = false).assertCountEquals(3)
        // 段階の帯: 同じ印を出すが, 未着手と読めない段階 (「-」) は印を出さず灰の番号だけにする. 灰の印は不明の 1 つだけ
        marks(StatusMeaning.Good, strip = true).assertCountEquals(1)
        marks(StatusMeaning.Caution, strip = true).assertCountEquals(1)
        marks(StatusMeaning.Neutral, strip = true).assertCountEquals(1)
    }

    @Test
    fun marksPartialStageWithHalfCircle() {
        // 必須の問いを残して書き出した問題の設定は「途中」. 段階の帯と行の両方に半分の丸の印を出し, 済みの印は出さない
        val partial = Problem(
            id = "fedcba987654",
            name = "傘の判断",
            progress = mapOf(
                "problem" to StageProgress("partial", "答えていない必須の問いが 2 件残っています。"),
                "data" to StageProgress("none"),
            ),
        )
        show(Loadable(value = listOf(partial)))

        val inStrip = hasAnyAncestor(hasTestTag(STAGE_STRIP_TAG))
        composeRule.onAllNodes(hasTestTag(PARTIAL_MARK_TAG) and inStrip, useUnmergedTree = true).assertCountEquals(1)
        composeRule.onAllNodes(hasTestTag(PARTIAL_MARK_TAG) and !inStrip, useUnmergedTree = true).assertCountEquals(1)
        composeRule.onAllNodes(hasTestTag(statusMarkTag(StatusMeaning.Good)), useUnmergedTree = true).assertCountEquals(0)
        composeRule.onNodeWithText("途中").assertIsDisplayed()
    }

    @Test
    fun marksBlockedStageGrayNotRed() {
        // 問題の設定を書き出した直後は, データを入れる前のデータの分析が前提が不足になる. まだ始めていないだけなので,
        // 失敗の赤の印でなく灰で出す (ML-Studio の段階の並びと同じ). 帯では未着手と同じく印を出さず灰の番号だけにする
        val fresh = Problem(
            id = "abcabcabcabc",
            name = "書き出した直後の問題",
            progress = mapOf(
                "problem" to StageProgress("done"),
                "data" to StageProgress("blocked", "データセットがありません", "data"),
                "model" to StageProgress("blocked"),
            ),
        )
        show(Loadable(value = listOf(fresh)))

        val inStrip = hasAnyAncestor(hasTestTag(STAGE_STRIP_TAG))
        composeRule.onAllNodes(hasTestTag(statusMarkTag(StatusMeaning.Alert)), useUnmergedTree = true).assertCountEquals(0)
        // 段階の行: 前提が不足の 2 つと読めない 2 つ (「-」) が灰の印
        composeRule.onAllNodes(hasTestTag(statusMarkTag(StatusMeaning.Neutral)) and !inStrip, useUnmergedTree = true)
            .assertCountEquals(4)
        composeRule.onAllNodes(hasTestTag(statusMarkTag(StatusMeaning.Neutral)) and inStrip, useUnmergedTree = true)
            .assertCountEquals(0)
        composeRule.onAllNodesWithText("前提が不足").assertCountEquals(2)
    }

    @Test
    fun selectsProblem() {
        show(Loadable(value = listOf(churn, shapes)), selectedId = shapes.id)

        card("図形の写真の仕分け").assertIsSelected()
        card("解約の引き止め").assertIsNotSelected()
        composeRule.onNodeWithText("選択中", substring = true).assertIsDisplayed()
        card("解約の引き止め").clickCardHeader()

        assertEquals(listOf("a1b2c3d4e5f6"), selected)
    }

    @Test
    fun keepsListBelowProblem() {
        // 再読み込みが失敗しても, 前に読めた一覧はカードの下に残し, 再読み込みできる
        show(Loadable(value = listOf(churn), problem = ApiProblem.Unreachable))

        composeRule.onNodeWithText("ML-Studio に接続できません", substring = true).assertIsDisplayed()
        card("解約の引き止め").assertIsDisplayed()
        composeRule.onNodeWithText("再読み込み").performClick()

        assertEquals(1, refreshed)
    }

    /**
     * 寿命 (Lifecycle) を手で進められる持ち主. 画面が裏に回って前に戻る動きを, タブを移らずに起こすために使う.
     * createUnsafe は画面のスレッドの確認を省く作り方 (テストのスレッドから状態を変えるため).
     */
    private class TestLifecycleOwner : LifecycleOwner {
        val registry = LifecycleRegistry.createUnsafe(this)
        override val lifecycle: Lifecycle get() = registry
    }

    @Test
    fun refreshesWhenShownAgain() {
        var loads = 0
        val viewModel = ProblemsViewModel {
            loads++
            ApiResult.Ok(listOf(churn))
        }
        val owner = TestLifecycleOwner()
        owner.registry.currentState = Lifecycle.State.RESUMED
        composeRule.setContent {
            // LocalLifecycleOwner を差し替え, 画面が見えた, 裏に回ったの出来事をテストから起こす
            CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                MLMobileTheme {
                    ProblemsScreen(viewModel = viewModel, selectedId = null, onSelect = {}, onLoaded = {}, onOpenConnect = {})
                }
            }
        }

        // 初めて見えたときに読む
        card("解約の引き止め").assertIsDisplayed()
        composeRule.runOnIdle { assertEquals(1, loads) }

        // 他のタブへ移って (前面に無い状態で) 戻ると再読み込みし, 一覧は表示したまま
        composeRule.runOnIdle { owner.registry.currentState = Lifecycle.State.STARTED }
        composeRule.runOnIdle { owner.registry.currentState = Lifecycle.State.RESUMED }
        card("解約の引き止め").assertIsDisplayed()
        composeRule.runOnIdle { assertEquals(2, loads) }
    }

    @Test
    fun showsSnapshotOfProblemsWithBanner() {
        show(
            Loadable(
                problem = ApiProblem.Unreachable,
                snapshot = Snapshot(listOf(Problem(id = "a1b2c3d4e5f6", name = "解約の引き止め")), "2026-11-30T21:05:00"),
            ),
        )

        composeRule.onNodeWithText("ML-Studio に接続できません。11/30 21:05 の時点の一覧です。").assertIsDisplayed()
        composeRule.onNodeWithText("解約の引き止め").assertIsDisplayed()
        composeRule.onNodeWithText("再読み込み").assertIsDisplayed()
    }

    @Test
    fun stripReadsStageNamesAndStates() {
        show(Loadable(value = listOf(churn)), selectedId = churn.id)

        val strip = composeRule.onNode(hasTestTag(STAGE_STRIP_TAG), useUnmergedTree = true).assertIsDisplayed()
        // 読み上げは段階の名前と状態. 読めない段階は「なし」. 印と番号は読ませない
        strip.assert(
            SemanticsMatcher.expectValue(
                SemanticsProperties.Text,
                listOf(AnnotatedString("段階の進み: 問題の設定 済み、データの分析 古い、モデルの作成・選定 未着手、学習・評価 なし、推論 不明")),
            ),
        )
        // 番号は読ませない (帯の文が段階の名前で読む). 印は読み上げの文を持たない
        composeRule.onAllNodes(hasAnyAncestor(hasTestTag(STAGE_STRIP_TAG)) and hasText("1"), useUnmergedTree = true).assertCountEquals(0)
        // 帯はカードの読み上げに含まれ, カードの名前と一緒に読む
        card("解約の引き止め").assert(hasText("段階の進み: ", substring = true))
    }

    @Test
    fun unselectedCardShowsSelectAndSelectedCardShowsSelected() {
        show(Loadable(value = listOf(churn, shapes)), selectedId = churn.id)

        // 選んだカードは「選択中」, 選んでいないカードは「選ぶ」
        card("解約の引き止め").assert(hasText("選択中", substring = true))
        card("図形の写真の仕分け").assert(hasText("選ぶ", substring = true))
        composeRule.onAllNodesWithText("選ぶ", useUnmergedTree = true).assertCountEquals(1)

        card("図形の写真の仕分け").clickCardHeader()
        assertEquals(listOf(shapes.id), selected)
    }
}

