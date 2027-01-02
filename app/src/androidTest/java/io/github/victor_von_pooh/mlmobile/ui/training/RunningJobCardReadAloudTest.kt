package io.github.victor_von_pooh.mlmobile.ui.training

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.victor_von_pooh.mlmobile.data.EpochProgress
import io.github.victor_von_pooh.mlmobile.data.ItemCount
import io.github.victor_von_pooh.mlmobile.data.RunningJob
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
 * 学習のタブの「実行中の学習」の欄にあるカードについて, TalkBack が読む情報 (セマンティクス) を確認するテスト.
 * 読み上げの文はアプリの関数を使わず固定の文字列で書く.
 */
@RunWith(AndroidJUnit4::class)
class RunningJobCardReadAloudTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val job = TrainingJob("job-a", "running", stateName = "実行中", epoch = EpochProgress(3.0, 20.0), elapsedSec = 125.0)

    @Test
    fun cardReadsProblemNameStateAndEpochAsOneButton() {
        composeRule.setContent {
            NamedTheme {
                RunningJobsContent(
                    state = Loadable(value = listOf(RunningJob("p1", "解約の引き止め", job)), loadedAtMs = 0L),
                    failed = 0,
                    nowMs = 0L,
                    onOpen = {}, onRetry = {}, onOpenConnect = {},
                )
            }
        }

        val node = composeRule.onNode(hasClickAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.Text))
        node.assertHeightIsAtLeast(48.dp)
        val config = node.fetchSemanticsNode().config
        assertEquals(Role.Button, config.getOrNull(SemanticsProperties.Role))
        // 問題の名前, 状態, エポックの順に 1 つのボタンとして読み上げる
        assertEquals(
            listOf("解約の引き止め", "実行中", "エポック 3 / 20"),
            config.getOrNull(SemanticsProperties.ContentDescription),
        )
        // 経過時間はボタンとは別に読み上げる
        composeRule.onNode(hasContentDescription("経過時間 2 分")).assertExists()
        // カードには liveRegion を付けない (付けると, 経過時間が変わるたびにカードが読み上げ直される)
        assertEquals(0, composeRule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion)).fetchSemanticsNodes().size)
    }

    @Test
    fun itemsCardReadsCountAndDoesNotPromiseACurve() {
        val items = job.copy(job = "job-i", epoch = EpochProgress(1.0, 1.0), progressUnit = "items", itemCount = ItemCount(300.0, 1200.0))
        composeRule.setContent {
            NamedTheme {
                RunningJobsContent(
                    state = Loadable(value = listOf(RunningJob("p1", "解約の引き止め", items)), loadedAtMs = 0L),
                    failed = 0,
                    nowMs = 0L,
                    onOpen = {}, onRetry = {}, onOpenConnect = {},
                )
            }
        }

        val node = composeRule.onNode(hasClickAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.Text)).fetchSemanticsNode()
        assertEquals(
            listOf("解約の引き止め", "実行中", "終えた件数 300 / 1,200 件"),
            node.config.getOrNull(SemanticsProperties.ContentDescription),
        )
        assertEquals("この問題を選ぶ", node.config.getOrNull(SemanticsActions.OnClick)?.label)
        composeRule.onNodeWithText("タップすると、その問題を選びます。loss の曲線がある学習では曲線も表示します。").assertExists()
    }

    @Test
    fun warningIsReadOnceRightAfterTheStateNameOnlyInItsOwnCard() {
        composeRule.setContent {
            NamedTheme {
                RunningJobsContent(
                    state = Loadable(
                        value = listOf(
                            RunningJob("p1", "解約の引き止め", job.copy(warning = "loss_not_finite")),
                            RunningJob("p2", "図形の仕分け", job.copy(job = "job-b", warning = "loss_stalled")),
                            RunningJob("p3", "需要の予測", job.copy(job = "job-c")),
                        ),
                        loadedAtMs = 0L,
                    ),
                    failed = 0,
                    nowMs = 0L,
                    onOpen = {}, onRetry = {}, onOpenConnect = {},
                )
            }
        }

        val cards = composeRule.onAllNodes(hasClickAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.Text))
            .fetchSemanticsNodes()
            .sortedBy { it.positionInRoot.y }
        // 問題名と状態名の次に「警告: …」を読み上げ, その後にエポックを読み上げる. 警告の無いカードは警告を読み上げない
        assertEquals(
            listOf(
                listOf("解約の引き止め", "実行中", "警告: loss が NaN か無限大になりました。", "エポック 3 / 20"),
                listOf("図形の仕分け", "実行中", "警告: loss が下がっていません。", "エポック 3 / 20"),
                listOf("需要の予測", "実行中", "エポック 3 / 20"),
            ),
            cards.map { it.config.getOrNull(SemanticsProperties.ContentDescription) },
        )
        // 警告のテキストは Text にも設定する. 子の Text が contentDescription を持つので, まとめたカードではその内容が読み上げられ, Text は読み上げられない
        assertTrue(cards[0].config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == "loss が NaN か無限大になりました。" })
        // カードの外に, 警告を読み上げる要素が別に無い
        val order = composeRule.talkBackOrderOfAll()
        assertEquals(1, order.count { it.contains("loss が NaN か無限大になりました。") })
        assertEquals(1, order.count { it.contains("loss が下がっていません。") })
    }
}
