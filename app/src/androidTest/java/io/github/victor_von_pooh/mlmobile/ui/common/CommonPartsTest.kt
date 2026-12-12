package io.github.victor_von_pooh.mlmobile.ui.common

import androidx.compose.material3.Text
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.victor_von_pooh.mlmobile.data.ApiProblem
import io.github.victor_von_pooh.mlmobile.data.Snapshot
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

    private fun show(state: Loadable<String>, snapshotNote: String? = null, snapshotSubject: SnapshotSubject = SnapshotSubject.List) {
        composeRule.setContent {
            MLMobileTheme {
                LoadableColumn(
                    title = "問題の一覧と進捗",
                    state = state,
                    onRefresh = { calls += "refresh" },
                    onOpenConnect = { calls += "connect" },
                    snapshotNote = snapshotNote,
                    snapshotSubject = snapshotSubject,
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

    // ---- 届かないときの帯 ----

    private val checkText = "Mac の ML-Studio が動いていることと、この端末と Mac が Tailscale で接続されていることを確認してください。"

    @Test
    fun unreachableWithSnapshotShowsOneBannerThatOpensTheCheck() {
        show(
            Loadable(problem = ApiProblem.Unreachable, snapshot = Snapshot("保存した一覧", "2026-11-30T21:05:00")),
            snapshotNote = "接続するまで結果の詳細は開けません。",
        )

        // 赤のカードと別の帯は出さず, 1 つの帯の 2 行と一覧のキャッシュだけを表示する
        composeRule.onNodeWithText("ML-Studio に接続できません。11/30 21:05 の時点の一覧です。").assertIsDisplayed()
        composeRule.onNodeWithText("接続するまで結果の詳細は開けません。").assertIsDisplayed()
        composeRule.onNodeWithText("保存した一覧").assertIsDisplayed()
        composeRule.onNodeWithText("ML-Studio に接続すると更新されます", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText(checkText).assertDoesNotExist()

        // 帯の文をタップすると確認することが開き, もう一度タップすると閉じる
        val banner = composeRule.onNode(hasContentDescription("確認すること") and hasClickAction())
        banner.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "閉じています"))
        // 帯の文は 1 つの読み上げの単位で, 表示されたときに 1 度読む. 開閉の状態を持つボタンには liveRegion を付けない
        val spoken = listOf("ML-Studio に接続できません。11/30 21:05 の時点の一覧です。 接続するまで結果の詳細は開けません。")
        assertEquals(spoken, composeRule.liveRegionAnnouncements())
        banner.assert(!SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion))
        banner.performClick()
        composeRule.onNodeWithText(checkText).assertIsDisplayed()
        banner.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "開いています"))
        // 開いても, liveRegion の文は変わらない (開いた文は liveRegion の外にある)
        assertEquals(spoken, composeRule.liveRegionAnnouncements())
        banner.performClick()
        composeRule.onNodeWithText(checkText).assertDoesNotExist()

        // 右の「再読み込み」は帯を開かずに読み直す
        composeRule.onNodeWithText("再読み込み").performClick()
        assertEquals(listOf("refresh"), calls)
        composeRule.onNodeWithText(checkText).assertDoesNotExist()
    }

    @Test
    fun unreachableWithDataOnScreenShowsBannerWithoutTime() {
        show(Loadable(value = "前の一覧", problem = ApiProblem.TimedOut), snapshotNote = "接続するまで結果の詳細は開けません。")

        // 読めたデータが残っているときは, 時刻と案内を付けない (今表示しているのは最後に読めた一覧ではないため)
        composeRule.onNodeWithText("ML-Studio に接続できません。").assertIsDisplayed()
        composeRule.onNodeWithText("の時点の一覧です", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("接続するまで結果の詳細は開けません。").assertDoesNotExist()
        composeRule.onNodeWithText("前の一覧").assertIsDisplayed()
    }

    @Test
    fun serverErrorWithSnapshotKeepsTheCardAndTheSnapshotBanner() {
        show(Loadable(problem = ApiProblem.ServerError(502), snapshot = Snapshot("保存した一覧", "2026-11-30T21:05:00")))

        // ML-Studio が返したエラーは, 赤のカードと「<時刻> の時点の一覧です」の帯のまま
        composeRule.onNodeWithText("ML-Studio が応答を返せませんでした", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("11/30 21:05 の時点の一覧です。ML-Studio に接続すると更新されます。").assertIsDisplayed()
        composeRule.onNodeWithText("ML-Studio に接続できません", substring = true).assertDoesNotExist()
    }

    @Test
    fun progressSubjectSaysProgressInBothBanners() {
        // 学習のタブ (SnapshotSubject.Progress) では, 届かないときの帯を「…の時点の進捗です。」にする
        show(
            Loadable(problem = ApiProblem.Unreachable, snapshot = Snapshot("保存した進捗", "2026-11-30T21:05:00")),
            snapshotSubject = SnapshotSubject.Progress,
        )
        composeRule.onNodeWithText("ML-Studio に接続できません。11/30 21:05 の時点の進捗です。").assertIsDisplayed()
        composeRule.onNodeWithText("の時点の一覧です", substring = true).assertDoesNotExist()
    }

    @Test
    fun progressSubjectSaysProgressInSnapshotBannerAndWithoutTime() {
        composeRule.setContent {
            MLMobileTheme {
                androidx.compose.foundation.layout.Column {
                    // ML-Studio が返したエラーのときの帯と, 時刻が読めないときの帯
                    SnapshotBanner(savedAt = "2026-11-30T21:05:00", subject = SnapshotSubject.Progress)
                    SnapshotBanner(savedAt = "", subject = SnapshotSubject.Progress)
                    OfflineBanner(onRetry = {}, savedAt = "", subject = SnapshotSubject.Progress)
                }
            }
        }
        composeRule.onNodeWithText("11/30 21:05 の時点の進捗です。ML-Studio に接続すると更新されます。").assertIsDisplayed()
        composeRule.onNodeWithText("前に読めた進捗です。ML-Studio に接続すると更新されます。").assertIsDisplayed()
        composeRule.onNodeWithText("ML-Studio に接続できません。前に読めた進捗です。").assertIsDisplayed()
    }
}
