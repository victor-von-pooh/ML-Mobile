package io.github.victor_von_pooh.mlmobile.ui.training

import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.victor_von_pooh.mlmobile.data.Curve
import io.github.victor_von_pooh.mlmobile.data.CurveSeries
import io.github.victor_von_pooh.mlmobile.NamedTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 曲線の読み上げのテスト. 比べていないときと, 比べているときを確認する. TalkBack は動かさず, TalkBack が読むセマンティクスを確認する.
 * 確認するのは contentDescription, stateDescription, カスタムアクションの一覧, 役割と状態.
 *
 * 読み上げの文は, アプリの関数を使わず固定の文字列で書く. アプリ側が壊れたときに, 期待値も一緒に壊れてテストが成功してしまわないようにするため.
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

    private val intro = "loss の曲線のグラフ。横はエポック、縦は loss。選んだ学習は 11/30 21:05 の実線、比べる学習は j1 の破線。"
    private val ownTrain = "11/30 21:05 の 学習用の loss: 最新 0.300 (エポック 3 / 20)、最初は 0.900 (エポック 1)"
    private val ownValid = "11/30 21:05 の 検証用の loss: 最新 0.200 (エポック 3 / 20)、最初は 0.800 (エポック 1)"
    private val partnerTrain = "j1 の 学習用の loss: 最新 0.400 (エポック 2)、最初は 0.500 (エポック 1)"
    private val partnerValid = "j1 の 検証用の loss: 最新 0.350 (エポック 2)、最初は 0.450 (エポック 1)"

    private fun showComparing() {
        composeRule.setContent {
            NamedTheme {
                CurveChart(own, totalEpochs = 20.0, compare = CurveCompare("11/30 21:05", "j1", partner))
            }
        }
    }

    /** 比べない曲線. エポック 1, 6, 12 の 3 点. 学習全体は 20 エポック. */
    private val single = Curve(
        series = listOf(
            CurveSeries("train/loss", listOf(listOf(1.0, 0.9), listOf(6.0, 0.5), listOf(12.0, 0.31))),
            CurveSeries("valid/loss", listOf(listOf(1.0, 0.95), listOf(6.0, 0.55), listOf(12.0, 0.36))),
        ),
    )

    /** 拡大できる長さの曲線. エポック 1 から 21. */
    private val long = Curve(
        series = listOf(CurveSeries("train/loss", (1..21).map { listOf(it.toDouble(), 1.0 / it) })),
    )

    private fun showSingle(curve: Curve = single, totalEpochs: Double? = 20.0) {
        composeRule.setContent { NamedTheme { CurveChart(curve, totalEpochs = totalEpochs) } }
    }

    private fun chart() = composeRule.onNode(hasContentDescription("loss の曲線のグラフ", substring = true))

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

    /** 値の表示 (TalkBack が 1 まとまりで読む部分) の文のリスト. 表示されていなければ null. */
    private fun readoutTexts(): List<String>? =
        composeRule.onAllNodes(
            SemanticsMatcher("値の表示") { it.liveRegionOf() == LiveRegionMode.Polite && it.texts().any { t -> epochTitle.matches(t) } },
        ).fetchSemanticsNodes().singleOrNull()?.texts()

    /** 値の表示の 1 行目「エポック 12」. 範囲の文「エポック 1 から 12 を見ています」とは区別する. */
    private val epochTitle = Regex("エポック [0-9.]+")

    private fun SemanticsNode.texts(): List<String> =
        config.getOrNull(SemanticsProperties.Text)?.map { it.text } ?: emptyList()

    private fun SemanticsNode.liveRegionOf() = config.getOrNull(SemanticsProperties.LiveRegion)

    @Test
    fun descriptionReadsBothJobsLatestValuesAndWhichIsWhich() {
        showComparing()

        assertEquals(
            "$intro$ownTrain。$ownValid。$partnerTrain。$partnerValid",
            chartDescription(),
        )
    }

    @Test
    fun descriptionDropsHiddenSeriesAndLegendButtonsReadTheirState() {
        showComparing()
        // 凡例のボタンは, 4 つとも「表示中」と読まれる. 「最後の 1 つは非表示にできません」は読まれない
        for (name in listOf("11/30 21:05 の 学習用の loss", "11/30 21:05 の 検証用の loss", "j1 の 学習用の loss", "j1 の 検証用の loss")) {
            composeRule.onNodeWithText(name).assertStateDescription("表示中")
            composeRule.onNodeWithText(name).assertSelected(true)
        }

        // 比べる側の「学習用の loss」を隠すと, 読み上げからその系列が消え, ボタンは「非表示」と読まれる
        composeRule.onNodeWithText("j1 の 学習用の loss").performClick()
        composeRule.onNodeWithText("j1 の 学習用の loss").assertStateDescription("非表示")
        composeRule.onNodeWithText("j1 の 学習用の loss").assertSelected(false)
        composeRule.onNodeWithText("j1 の 検証用の loss").assertStateDescription("表示中")
        assertEquals("$intro$ownTrain。$ownValid。$partnerValid", chartDescription())
    }

    @Test
    fun customActionsReadValuesOfBothJobsAndAnnounceTheEnd() {
        showComparing()
        assertEquals(
            listOf("前のエポックの値を読む", "次のエポックの値を読む"),
            chart().fetchSemanticsNode().config[SemanticsActions.CustomActions].map { it.label },
        )
        // 最初は値の表示が現れていない
        composeRule.onAllNodesWithText("閉じる").assertCountEquals(0)

        // 「次のエポックの値を読む」を実行すると, 最初のエポックの値が 1 まとまりで表示される. 2 つのジョブの値が並ぶ
        assertEquals(true, runCustomAction("次のエポックの値を読む"))
        assertEquals(
            listOf(
                "エポック 1",
                "11/30 21:05 の 学習用の loss: 0.900",
                "11/30 21:05 の 検証用の loss: 0.800",
                "j1 の 学習用の loss: 0.500",
                "j1 の 検証用の loss: 0.450",
            ),
            readoutTexts(),
        )

        assertEquals(true, runCustomAction("次のエポックの値を読む"))
        assertEquals("エポック 2", readoutTexts()?.first())

        // 比べる側はエポック 3 に点が無いので, 「点なし」と読まれる
        assertEquals(true, runCustomAction("次のエポックの値を読む"))
        assertEquals(
            listOf(
                "エポック 3",
                "11/30 21:05 の 学習用の loss: 0.300",
                "11/30 21:05 の 検証用の loss: 0.200",
                "j1 の 学習用の loss: 点なし",
                "j1 の 検証用の loss: 点なし",
            ),
            readoutTexts(),
        )

        // 最後で「次のエポックの値を読む」をもう一度実行すると, 値はそのままで「最後のエポックです」と知らされる
        assertEquals(true, runCustomAction("次のエポックの値を読む"))
        composeRule.waitUntil(5_000) {
            composeRule.onNodeWithTag(EDGE_NOTICE_TAG).fetchSemanticsNode()
                .config.getOrNull(SemanticsProperties.ContentDescription)?.singleOrNull() == "最後のエポックです。"
        }
        assertEquals("エポック 3", readoutTexts()?.first())

        // 「前のエポックの値を読む」を実行すると, エポック 2 に戻る
        assertEquals(true, runCustomAction("前のエポックの値を読む"))
        assertEquals("エポック 2", readoutTexts()?.first())
    }

    @Test
    fun readoutIsReadAsOneBlockAndCanBeClosed() {
        showComparing()
        runCustomAction("次のエポックの値を読む")

        // 値の表示は, 変わったときに TalkBack が読む (Polite). 閉じるボタンは単独でクリックできる
        val readout = composeRule.onAllNodes(
            SemanticsMatcher("値の表示") { it.liveRegionOf() == LiveRegionMode.Polite && it.texts().any { t -> t == "エポック 1" } },
        ).fetchSemanticsNodes().single()
        assertEquals(LiveRegionMode.Polite, readout.config.getOrNull(SemanticsProperties.LiveRegion))
        composeRule.onNodeWithText("閉じる").performClick()
        composeRule.onAllNodesWithText("エポック 1").assertCountEquals(0)
    }

    /** 選んだ状態と役割 (チェックボックス) を確認する. クリックできることは, 状態と役割が TalkBack に渡ることで伝わる. */
    private fun androidx.compose.ui.test.SemanticsNodeInteraction.assertSelected(expected: Boolean) {
        val config = fetchSemanticsNode().config
        assertEquals(expected, config.getOrNull(SemanticsProperties.Selected))
        assertEquals(Role.Checkbox, config.getOrNull(SemanticsProperties.Role))
    }

    private fun androidx.compose.ui.test.SemanticsNodeInteraction.assertStateDescription(expected: String) {
        assertEquals(expected, fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription))
    }

    @Test
    fun descriptionReadsLatestAndFirstValueOfEachSeries() {
        showSingle()
        assertEquals(
            "loss の曲線のグラフ。横はエポック、縦は loss。" +
                "学習用の loss: 最新 0.310 (エポック 12 / 20)、最初は 0.900 (エポック 1)。" +
                "検証用の loss: 最新 0.360 (エポック 12 / 20)、最初は 0.950 (エポック 1)",
            chartDescription(),
        )
    }

    @Test
    fun descriptionOmitsTotalEpochsWhenUnknown() {
        showSingle(totalEpochs = null)
        assertEquals(
            "loss の曲線のグラフ。横はエポック、縦は loss。" +
                "学習用の loss: 最新 0.310 (エポック 12)、最初は 0.900 (エポック 1)。" +
                "検証用の loss: 最新 0.360 (エポック 12)、最初は 0.950 (エポック 1)",
            chartDescription(),
        )
    }

    @Test
    fun hidingSeriesRemovesItsSummaryAndLastOneIsDisabledWithReason() {
        showSingle()
        composeRule.onNodeWithText("学習用の loss").assertStateDescription("表示中")
        composeRule.onNodeWithText("検証用の loss").assertStateDescription("表示中")

        composeRule.onNodeWithText("検証用の loss").performClick()

        // 隠した系列の要約は読まれない. ボタンは非表示と読まれる
        composeRule.onNodeWithText("検証用の loss").assertStateDescription("非表示")
        composeRule.onNodeWithText("検証用の loss").assertSelected(false)
        assertEquals(
            "loss の曲線のグラフ。横はエポック、縦は loss。" +
                "学習用の loss: 最新 0.310 (エポック 12 / 20)、最初は 0.900 (エポック 1)",
            chartDescription(),
        )
        // 最後の 1 系列は, 操作できない理由を状態として読ませる
        composeRule.onNodeWithText("学習用の loss").assertStateDescription("表示中。最後の 1 つは非表示にできません。")
        composeRule.onNodeWithText("学習用の loss").assertIsNotEnabled()
        composeRule.onNodeWithText("検証用の loss").assertIsEnabled()
    }

    @Test
    fun zoomButtonsChangeRangeAndAnnounceItWithoutGestures() {
        showSingle(long, totalEpochs = null)
        val intro = "loss の曲線のグラフ。横はエポック、縦は loss。"
        composeRule.onAllNodesWithText("全体を見る").assertCountEquals(0)

        composeRule.onNodeWithText("拡大する").performClick()
        // 表示範囲の文は, 変わったときに読み上げられる (Polite). 曲線の説明にも入る
        assertEquals(LiveRegionMode.Polite, rangeNode("エポック 6 から 16 を見ています。").liveRegionOf())
        assertEquals(
            "${intro}エポック 6 から 16 を見ています。学習用の loss: 最新 0.048 (エポック 21)、最初は 1.00 (エポック 1)",
            chartDescription(),
        )

        composeRule.onNodeWithText("後のエポックへ").performClick()
        rangeNode("エポック 11 から 21 を見ています。")
        composeRule.onNodeWithText("前のエポックへ").performClick()
        rangeNode("エポック 6 から 16 を見ています。")

        composeRule.onNodeWithText("全体を見る").performClick()
        rangeNode("エポック 1 から 21 を見ています。")
        composeRule.onAllNodesWithText("全体を見る").assertCountEquals(0)
        assertEquals(
            "${intro}学習用の loss: 最新 0.048 (エポック 21)、最初は 1.00 (エポック 1)",
            chartDescription(),
        )
    }

    @Test
    fun customActionsReadValueOfEachEpochAndAnnounceBothEnds() {
        showSingle()
        assertEquals(
            listOf("前のエポックの値を読む", "次のエポックの値を読む"),
            chart().fetchSemanticsNode().config[SemanticsActions.CustomActions].map { it.label },
        )

        // 次へ: 点があるエポック 1, 6, 12 の順. 値は 1 まとまりで表示される
        assertEquals(true, runCustomAction("次のエポックの値を読む"))
        assertEquals(listOf("エポック 1", "学習用の loss: 0.900", "検証用の loss: 0.950"), readoutTexts())
        runCustomAction("次のエポックの値を読む")
        assertEquals(listOf("エポック 6", "学習用の loss: 0.500", "検証用の loss: 0.550"), readoutTexts())
        runCustomAction("次のエポックの値を読む")
        assertEquals(listOf("エポック 12", "学習用の loss: 0.310", "検証用の loss: 0.360"), readoutTexts())

        // 最後で「次のエポックの値を読む」をもう一度実行すると, 値は変わらず「最後のエポックです」と知らされる
        runCustomAction("次のエポックの値を読む")
        waitForEdgeNotice("最後のエポックです。")
        assertEquals("エポック 12", readoutTexts()?.first())

        // 「前のエポックの値を読む」で最初まで戻り, さらにもう一度実行すると「最初のエポックです」
        runCustomAction("前のエポックの値を読む")
        assertEquals("エポック 6", readoutTexts()?.first())
        runCustomAction("前のエポックの値を読む")
        assertEquals("エポック 1", readoutTexts()?.first())
        runCustomAction("前のエポックの値を読む")
        waitForEdgeNotice("最初のエポックです。")
        assertEquals("エポック 1", readoutTexts()?.first())
    }

    /** 範囲の文のノード. 見つからなければテストが落ちる. */
    private fun rangeNode(text: String): SemanticsNode =
        composeRule.onNode(hasText(text)).fetchSemanticsNode()

    private fun waitForEdgeNotice(expected: String) {
        composeRule.waitUntil(5_000) {
            composeRule.onNodeWithTag(EDGE_NOTICE_TAG).fetchSemanticsNode()
                .config.getOrNull(SemanticsProperties.ContentDescription)?.singleOrNull() == expected
        }
    }
}
