package io.github.victor_von_pooh.mlmobile.ui.training

import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.victor_von_pooh.mlmobile.data.Curve
import io.github.victor_von_pooh.mlmobile.data.CurveSeries
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 比べているときの曲線の読み上げのテスト. TalkBack は動かさず, TalkBack が読むセマンティクスを確認する.
 * 確認するのは contentDescription, stateDescription, カスタムアクションの一覧, 役割と状態.
 *
 * 読み上げの文は, 本体の関数を使わず固定の文字列で書く. 本体が壊れたときに, 期待値も一緒に壊れて通ってしまわないようにするため.
 */
@RunWith(AndroidJUnit4::class)
class CurveReadAloudTest {
    @get:Rule
    val composeRule = createComposeRule()

    /** 選んだ学習の曲線. エポック 1 から 3. */
    private val own = Curve(
        series = listOf(
            CurveSeries("train/loss", listOf(listOf(1.0, 0.9), listOf(2.0, 0.6), listOf(3.0, 0.3))),
            CurveSeries("valid/loss", listOf(listOf(1.0, 0.8), listOf(2.0, 0.5), listOf(3.0, 0.2))),
        ),
    )

    /** 比べる学習の曲線. エポック 1 から 2 まで (選んだ学習より短い). */
    private val partner = Curve(
        series = listOf(
            CurveSeries("train/loss", listOf(listOf(1.0, 0.5), listOf(2.0, 0.4))),
            CurveSeries("valid/loss", listOf(listOf(1.0, 0.45), listOf(2.0, 0.35))),
        ),
    )

    private val intro = "損失の曲線のグラフ. 横はエポック, 縦は損失. 選んだ学習は 11/30 21:05 の実線, 比べる学習は j1 の破線"
    private val ownTrain = "11/30 21:05 の 学習の損失: 最新 0.300 (エポック 3 / 20), 最初は 0.900 (エポック 1)"
    private val ownValid = "11/30 21:05 の 検証の損失: 最新 0.200 (エポック 3 / 20), 最初は 0.800 (エポック 1)"
    private val partnerTrain = "j1 の 学習の損失: 最新 0.400 (エポック 2), 最初は 0.500 (エポック 1)"
    private val partnerValid = "j1 の 検証の損失: 最新 0.350 (エポック 2), 最初は 0.450 (エポック 1)"

    private fun showComparing() {
        composeRule.setContent {
            MLMobileTheme {
                CurveChart(own, totalEpochs = 20.0, compare = CurveCompare("11/30 21:05", "j1", partner))
            }
        }
    }

    private fun chart() = composeRule.onNode(hasContentDescription("損失の曲線のグラフ", substring = true))

    private fun chartDescription(): String =
        chart().fetchSemanticsNode().config[SemanticsProperties.ContentDescription].single()

    /** 曲線のカスタムアクションを, 表示されている名前で探して実行する. 実行した結果 (戻り値) を返す. */
    private fun runCustomAction(label: String): Boolean {
        val actions = chart().fetchSemanticsNode().config[SemanticsActions.CustomActions]
        val action = actions.single { it.label == label }
        var result = false
        composeRule.runOnUiThread { result = action.action() }
        composeRule.waitForIdle()
        return result
    }

    /** 値の表示 (TalkBack が 1 まとまりで読む部分) の文の並び. 出ていなければ null. */
    private fun readoutTexts(): List<String>? =
        composeRule.onAllNodes(
            SemanticsMatcher("値の表示") { it.liveRegionOf() == LiveRegionMode.Polite && it.texts().any { t -> t.startsWith("エポック ") } },
        ).fetchSemanticsNodes().singleOrNull()?.texts()

    private fun SemanticsNode.texts(): List<String> =
        config.getOrNull(SemanticsProperties.Text)?.map { it.text } ?: emptyList()

    private fun SemanticsNode.liveRegionOf() = config.getOrNull(SemanticsProperties.LiveRegion)

    @Test
    fun descriptionReadsBothJobsLatestValuesAndWhichIsWhich() {
        showComparing()

        assertEquals(
            "$intro. $ownTrain. $ownValid. $partnerTrain. $partnerValid",
            chartDescription(),
        )
    }

    @Test
    fun descriptionDropsHiddenSeriesAndLegendButtonsReadTheirState() {
        showComparing()
        // 凡例のボタンは, 4 つとも表示中と読まれる. 最後の 1 つの文は出ない
        for (name in listOf("11/30 21:05 の 学習の損失", "11/30 21:05 の 検証の損失", "j1 の 学習の損失", "j1 の 検証の損失")) {
            composeRule.onNodeWithText(name).assertStateDescription("表示中")
            composeRule.onNodeWithText(name).assertSelected(true)
        }

        // 比べる学習の学習の損失を隠すと, 読み上げからその系列が消え, ボタンは非表示と読まれる
        composeRule.onNodeWithText("j1 の 学習の損失").performClick()
        composeRule.onNodeWithText("j1 の 学習の損失").assertStateDescription("非表示")
        composeRule.onNodeWithText("j1 の 学習の損失").assertSelected(false)
        composeRule.onNodeWithText("j1 の 検証の損失").assertStateDescription("表示中")
        assertEquals("$intro. $ownTrain. $ownValid. $partnerValid", chartDescription())
    }

    @Test
    fun customActionsReadValuesOfBothJobsAndAnnounceTheEnd() {
        showComparing()
        assertEquals(
            listOf("前のエポックの値を読む", "次のエポックの値を読む"),
            chart().fetchSemanticsNode().config[SemanticsActions.CustomActions].map { it.label },
        )
        // 最初は値の表示が出ていない
        composeRule.onAllNodesWithText("閉じる").assertCountEquals(0)

        // 次のエポックを読むと, 最初のエポックの値が 1 まとまりで出る. 2 つの学習の値が並ぶ
        assertEquals(true, runCustomAction("次のエポックの値を読む"))
        assertEquals(
            listOf(
                "エポック 1",
                "11/30 21:05 の 学習の損失: 0.900",
                "11/30 21:05 の 検証の損失: 0.800",
                "j1 の 学習の損失: 0.500",
                "j1 の 検証の損失: 0.450",
            ),
            readoutTexts(),
        )

        assertEquals(true, runCustomAction("次のエポックの値を読む"))
        assertEquals("エポック 2", readoutTexts()?.first())

        // 比べる学習はエポック 3 に点が無いので, 「点なし」と読まれる
        assertEquals(true, runCustomAction("次のエポックの値を読む"))
        assertEquals(
            listOf(
                "エポック 3",
                "11/30 21:05 の 学習の損失: 0.300",
                "11/30 21:05 の 検証の損失: 0.200",
                "j1 の 学習の損失: 点なし",
                "j1 の 検証の損失: 点なし",
            ),
            readoutTexts(),
        )

        // 最後で更に次を読むと, 値はそのままで「最後のエポックです」と知らされる
        assertEquals(true, runCustomAction("次のエポックの値を読む"))
        composeRule.waitUntil(5_000) {
            composeRule.onNodeWithTag(EDGE_NOTICE_TAG).fetchSemanticsNode()
                .config.getOrNull(SemanticsProperties.ContentDescription)?.singleOrNull() == "最後のエポックです"
        }
        assertEquals("エポック 3", readoutTexts()?.first())

        // 前のエポックを読むと, エポック 2 に戻る
        assertEquals(true, runCustomAction("前のエポックの値を読む"))
        assertEquals("エポック 2", readoutTexts()?.first())
    }

    @Test
    fun readoutIsReadAsOneBlockAndCanBeClosed() {
        showComparing()
        runCustomAction("次のエポックの値を読む")

        // 値の表示は, 変わったときに TalkBack が読む (Polite). 閉じるボタンは別に押せる
        val readout = composeRule.onAllNodes(
            SemanticsMatcher("値の表示") { it.liveRegionOf() == LiveRegionMode.Polite && it.texts().any { t -> t == "エポック 1" } },
        ).fetchSemanticsNodes().single()
        assertNotNull(readout.config.getOrNull(SemanticsProperties.LiveRegion))
        composeRule.onNodeWithText("閉じる").performClick()
        composeRule.onAllNodesWithText("エポック 1").assertCountEquals(0)
    }

    /** 選んだ状態と役割 (チェックボックス) を確認する. 押せることは, 状態と役割が TalkBack に渡ることで伝わる. */
    private fun androidx.compose.ui.test.SemanticsNodeInteraction.assertSelected(expected: Boolean) {
        val config = fetchSemanticsNode().config
        assertEquals(expected, config.getOrNull(SemanticsProperties.Selected))
        assertEquals(Role.Checkbox, config.getOrNull(SemanticsProperties.Role))
    }

    private fun androidx.compose.ui.test.SemanticsNodeInteraction.assertStateDescription(expected: String) {
        assertEquals(expected, fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription))
    }
}
