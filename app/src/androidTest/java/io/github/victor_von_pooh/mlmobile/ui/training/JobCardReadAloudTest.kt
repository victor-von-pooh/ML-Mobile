package io.github.victor_von_pooh.mlmobile.ui.training

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.victor_von_pooh.mlmobile.data.ApiProblem
import io.github.victor_von_pooh.mlmobile.data.Curve
import io.github.victor_von_pooh.mlmobile.data.EpochProgress
import io.github.victor_von_pooh.mlmobile.data.ItemCount
import io.github.victor_von_pooh.mlmobile.data.Snapshot
import io.github.victor_von_pooh.mlmobile.data.TrainingJob
import io.github.victor_von_pooh.mlmobile.ui.common.Loadable
import io.github.victor_von_pooh.mlmobile.ui.largefont.talkBackOrderOfAll
import io.github.victor_von_pooh.mlmobile.NamedTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 学習のタブにあるジョブのカードについて, TalkBack が読む情報 (セマンティクス) を確認するテスト.
 * 読み上げの文はアプリの関数を使わず固定の文字列で書く.
 * TalkBack を動かさないので, 実際の聞こえ方は実機で確認する.
 */
@RunWith(AndroidJUnit4::class)
class JobCardReadAloudTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val running = TrainingJob(
        job = "j2", state = "running", stateName = "実行中", startedAt = "2026-11-30T21:05:00",
        epoch = EpochProgress(12.0, 20.0), elapsedSec = 125.0, remainingSec = 700.0,
    )

    private fun show(jobs: Loadable<List<TrainingJob>>, nowMs: Long = 0L, selectedJob: String? = null) {
        composeRule.setContent {
            NamedTheme {
                TrainingContent(
                    state = jobs,
                    problemName = "解約の引き止め",
                    selectedJob = selectedJob,
                    curve = Loadable(value = Curve()),
                    stop = StopState(),
                    onRefresh = {}, onRefreshCurve = {}, onSelect = {}, onStop = {},
                    onDismissStopProblem = {}, onOpenConnect = {},
                    nowMs = nowMs,
                )
            }
        }
    }

    private fun SemanticsNode.descriptions() = config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()

    private fun SemanticsNode.texts() = config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }

    /** liveRegion を持つ部品が読み上げる文を, 画面の上から順に並べた一覧. 中身が空の部品は含めない. */
    private fun liveRegionSentences(): List<String> =
        composeRule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion))
            .fetchSemanticsNodes()
            .sortedBy { it.positionInRoot.y }
            .flatMap { it.descriptions().ifEmpty { it.texts() } }
            .filter { it.isNotEmpty() }

    private val card = SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected)

    @Test
    fun cardIsOneButtonThatReadsStateStartTimeAndEpoch() {
        show(Loadable(value = listOf(running)))

        val node = composeRule.onNode(card)
        node.assertHeightIsAtLeast(48.dp)
        val config = node.fetchSemanticsNode().config
        assertEquals(Role.Button, config.getOrNull(SemanticsProperties.Role))
        assertEquals(false, config.getOrNull(SemanticsProperties.Selected))
        // 画面の並び (頭の行の状態の名前と開始時刻, 大きな値のエポック) の順に 1 まとまりで読み上げる. 経過時間と残り時間は含まない
        assertEquals(listOf("実行中", "開始時刻 11/30 21:05", "エポック 12 / 20"), node.fetchSemanticsNode().descriptions())
    }

    @Test
    fun itemsCardIsOneGroupButNotAButton() {
        // 件数で数える学習には開く曲線が無いので, 1 まとまりで読み上げるが, タップできる欄にしない
        show(Loadable(value = listOf(running.copy(progressUnit = "items", itemCount = ItemCount(300.0, 1200.0)))))

        composeRule.onAllNodes(card).assertCountEquals(0)
        val node = composeRule.onNode(hasContentDescription("終えた件数 300 / 1,200 件")).fetchSemanticsNode()
        assertEquals(listOf("実行中", "開始時刻 11/30 21:05", "終えた件数 300 / 1,200 件"), node.descriptions())
        assertEquals(null, node.config.getOrNull(SemanticsActions.OnClick))
        // エポックと残り時間は読み上げない
        assertEquals(0, spokenCountContaining("エポック"))
        assertEquals(0, spokenCountContaining("残り時間"))
    }

    @Test
    fun itemsCardOpenedFromElsewhereIsReadAsSelected() {
        // 通知や実行中の学習の欄から開いたときは, どのジョブを開いたかが分かるように「選択済み」と伝える
        show(
            Loadable(value = listOf(running.copy(progressUnit = "items", itemCount = ItemCount(300.0, 1200.0)))),
            selectedJob = "j2",
        )

        assertEquals(true, composeRule.onNode(card).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Selected))
    }

    /**
     * 読み上げの順に並べた名前のうち, [text] を含む名前の数. 1 つの名前の中で何回現れるかは数えない.
     * 警告が別の要素として 2 回目に読み上げられていないかを確認する.
     */
    private fun spokenCountContaining(text: String): Int = composeRule.talkBackOrderOfAll().count { it.contains(text) }

    @Test
    fun warningIsReadOnceRightAfterTheHeader() {
        show(Loadable(value = listOf(running.copy(warning = "loss_not_finite"))))

        val node = composeRule.onNode(card).fetchSemanticsNode()
        // 頭の行 (状態の名前と開始時刻) の次に「警告: …」を読み上げ, その後にエポックを読み上げる
        assertEquals(
            listOf("実行中", "開始時刻 11/30 21:05", "警告: loss が NaN か無限大になりました。", "エポック 12 / 20"),
            node.descriptions(),
        )
        // 警告のテキストは Text にも設定する. 子の Text が contentDescription を持つので, まとめたカードではその内容が読み上げられ, Text は読み上げられない
        assertTrue(node.texts().contains("loss が NaN か無限大になりました。"))
        // カードの外に, 警告を読み上げる要素が別に無い
        assertEquals(1, spokenCountContaining("loss が NaN か無限大になりました。"))
    }

    @Test
    fun warningOfSelectedCardIsReadAfterTheHeaderAndSelectedIsNotRead() {
        show(Loadable(value = listOf(running.copy(warning = "loss_stalled"))), selectedJob = "j2")

        val node = composeRule.onNode(card).fetchSemanticsNode()
        assertEquals(true, node.config.getOrNull(SemanticsProperties.Selected))
        // 「選択中」のテキストは読み上げず (選択状態で伝わる), 頭の行の次に警告を読み上げる
        assertEquals(
            listOf("実行中", "開始時刻 11/30 21:05", "警告: loss が下がっていません。", "エポック 12 / 20"),
            node.descriptions(),
        )
        assertEquals(1, spokenCountContaining("loss が下がっていません。"))
    }

    @Test
    fun warningIsReadAfterTheHeaderInSnapshotCard() {
        show(
            Loadable(
                problem = ApiProblem.Unreachable,
                snapshot = Snapshot(listOf(running.copy(warning = "loss_not_finite")), "2026-11-30T21:05:00"),
            ),
        )

        assertEquals(
            listOf("実行中", "開始時刻 11/30 21:05", "警告: loss が NaN か無限大になりました。", "エポック 12 / 20"),
            composeRule.onNode(card).fetchSemanticsNode().descriptions(),
        )
        assertEquals(1, spokenCountContaining("loss が NaN か無限大になりました。"))
    }

    @Test
    fun elapsedAndRemainingAreReadAsSeparateLinesOutsideTheCard() {
        show(Loadable(value = listOf(running)))

        listOf("経過時間 2 分", "残り時間 約 12 分").forEach { line ->
            val node = composeRule.onNode(hasContentDescription(line))
            node.assertExists()
            val config = node.fetchSemanticsNode().config
            assertTrue("$line はタップできる部分に入らない", !config.contains(SemanticsProperties.Selected))
            assertTrue(line, !config.contains(SemanticsActions.OnClick))
        }
    }

    @Test
    fun missingValuesAreReadAsNone() {
        show(Loadable(value = listOf(TrainingJob(job = "j3", state = "failed", stateName = "失敗"))))

        assertEquals(
            listOf("失敗", "開始時刻 なし", "エポック なし", "所要時間 なし", "終了時刻 なし"),
            composeRule.onNode(card).fetchSemanticsNode().descriptions(),
        )
    }

    @Test
    fun progressBarReadsOnlyThePercentage() {
        show(Loadable(value = listOf(running)))

        val bar = composeRule.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo))
        val config = bar.fetchSemanticsNode().config
        assertEquals("60%", config.getOrNull(SemanticsProperties.StateDescription))
        assertEquals(0.6f, config.getOrNull(SemanticsProperties.ProgressBarRangeInfo)?.current)
        // エポックの数は別の行が読み上げるので, 進捗バーは文を持たない
        assertEquals(emptyList<String>(), bar.fetchSemanticsNode().descriptions())
        assertEquals(emptyList<String>(), bar.fetchSemanticsNode().texts())
    }

    @Test
    fun elapsedTimeChangingDoesNotInterrupt() {
        var nowMs by mutableStateOf(1_000L)
        composeRule.setContent {
            NamedTheme {
                TrainingContent(
                    state = Loadable(value = listOf(running), loadedAtMs = 1_000L),
                    problemName = "解約の引き止め",
                    selectedJob = null,
                    curve = Loadable(value = Curve()),
                    stop = StopState(),
                    onRefresh = {}, onRefreshCurve = {}, onSelect = {}, onStop = {},
                    onDismissStopProblem = {}, onOpenConnect = {},
                    nowMs = nowMs,
                )
            }
        }
        composeRule.onAllNodesWithContentDescription("経過時間 2 分").assertCountEquals(1)

        composeRule.runOnIdle { nowMs = 121_000L }
        composeRule.waitForIdle()

        // 経過時間は変わったが, liveRegion を持つ部品は何も読み上げない
        composeRule.onAllNodesWithContentDescription("経過時間 4 分").assertCountEquals(1)
        assertEquals(emptyList<String>(), liveRegionSentences())
        // カードのタップできる部分にも, 経過時間の行にも liveRegion は付かない
        val withLiveRegion = composeRule.onAllNodes(
            SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion) and (card or hasClickAction() or hasContentDescription("経過時間 4 分")),
        ).fetchSemanticsNodes()
        assertEquals(0, withLiveRegion.size)
    }

    @Test
    fun announcesStateNameOnlyWhenTheStateChanges() {
        var jobs by mutableStateOf(listOf(running))
        composeRule.setContent {
            NamedTheme {
                TrainingContent(
                    state = Loadable(value = jobs),
                    problemName = "解約の引き止め",
                    selectedJob = null,
                    curve = Loadable(value = Curve()),
                    stop = StopState(),
                    onRefresh = {}, onRefreshCurve = {}, onSelect = {}, onStop = {},
                    onDismissStopProblem = {}, onOpenConnect = {},
                )
            }
        }
        // 最初に表示したときは読み上げない
        assertEquals(emptyList<String>(), liveRegionSentences())

        // エポックが進んでも読み上げない
        composeRule.runOnIdle { jobs = listOf(running.copy(epoch = EpochProgress(13.0, 20.0))) }
        composeRule.waitForIdle()
        assertEquals(emptyList<String>(), liveRegionSentences())

        // 状態が「実行中」から「完了」に変わったときだけ, 状態の名前を読み上げる
        composeRule.runOnIdle { jobs = listOf(running.copy(state = "completed", stateName = "完了", epoch = EpochProgress(20.0, 20.0))) }
        composeRule.waitForIdle()
        assertEquals(listOf("完了"), liveRegionSentences())
        val live = composeRule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion)).fetchSemanticsNodes()
        assertTrue(live.all { it.config.getOrNull(SemanticsProperties.LiveRegion) == LiveRegionMode.Polite })
    }

    @Test
    fun snapshotBannerIsReadAfterTheErrorMessage() {
        show(
            Loadable(
                problem = ApiProblem.Unreachable,
                snapshot = Snapshot(listOf(running), "2026-11-30T21:05:00"),
            ),
        )

        // 届かないときの 1 つの帯の 1 行目と, 使えない操作の案内を, 1 回ずつ読み上げる.
        // 確認することの長い文は帯を開くまで読み上げない
        assertEquals(
            listOf(
                "ML-Studio に接続できません。11/30 21:05 の時点の進捗です。",
                "接続するまで「学習を止める」は使えません。",
            ),
            liveRegionSentences(),
        )
        val banner = composeRule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion))
            .fetchSemanticsNodes().first { node -> node.texts().any { it.startsWith("ML-Studio に接続できません") } }
        assertEquals(LiveRegionMode.Polite, banner.config.getOrNull(SemanticsProperties.LiveRegion))
    }
}
