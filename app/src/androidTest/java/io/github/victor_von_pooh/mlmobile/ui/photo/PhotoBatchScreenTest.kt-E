package io.github.victor_von_pooh.mlmobile.ui.photo

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.victor_von_pooh.mlmobile.data.ApiProblem
import io.github.victor_von_pooh.mlmobile.data.PhotoBundle
import io.github.victor_von_pooh.mlmobile.data.PhotoClass
import io.github.victor_von_pooh.mlmobile.data.PhotoPrediction
import io.github.victor_von_pooh.mlmobile.ui.common.Loadable
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** 複数枚をまとめて推論したときの結果の一覧のテスト. 通信もギャラリーも使わず, 決めた様子を渡して描きを確かめる. */
@RunWith(AndroidJUnit4::class)
class PhotoBatchScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val bundles = listOf(PhotoBundle("b1", "図形の分類", "image"))
    private fun done(number: Int, name: String, conclusion: String?) = BatchItem(
        number,
        BatchOutcome.Done(
            PhotoPrediction(id = "r$number", bundle = "図形の分類", classes = listOf(PhotoClass(name, 0.873)), conclusion = conclusion),
            finishedAtMillis = 1_764_549_000_000L,
        ),
        thumbnail = null,
    )

    private var cancelled = 0

    private fun show(batch: PhotoBatch) {
        composeRule.setContent {
            MLMobileTheme {
                PhotoContent(
                    bundles = Loadable(value = bundles),
                    selectedBundle = null,
                    send = PhotoSend.Batch(batch),
                    problemName = "図形の仕分け",
                    onRefresh = {}, onOpenConnect = {}, onSelectBundle = {},
                    onTakePhoto = {}, onPickPhoto = {}, onResend = {},
                    onCancelBatch = { cancelled++ },
                )
            }
        }
    }

    @Test
    fun showsProgressAndCancelWhileRunning() {
        show(PhotoBatch(total = 3, items = listOf(done(1, "丸", "丸です"), done(2, "四角", null))))

        composeRule.onNodeWithText("3 枚中 3 枚目を推論しています…").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("1 枚目: 丸 87.3%").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("2 枚目: 四角 87.3%").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("やめる").performScrollTo().performClick()
        assertEquals(1, cancelled)
    }

    @Test
    fun listsResultsAndOpensDetail() {
        show(
            PhotoBatch(
                total = 3,
                items = listOf(
                    done(1, "丸", "丸の可能性が高いです"),
                    BatchItem(2, BatchOutcome.Failed(ApiProblem.UnexpectedStatus(413)), null),
                    BatchItem(3, BatchOutcome.Rejected(PrepareFailure.Unreadable), null),
                ),
                running = false,
            ),
        )

        composeRule.onNodeWithText("3 枚のうち 1 枚で結果が出ました. 推論できなかったのは 2 枚です").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("写真ごとの結果").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("2 枚目: 推論できませんでした").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("写真が大きすぎて", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("この写真を読めませんでした", substring = true).performScrollTo().assertIsDisplayed()
        // 終わった後は「やめる」を出さない
        composeRule.onNodeWithText("やめる").assertDoesNotExist()

        composeRule.onNodeWithText("1 枚目: 丸 87.3%").performScrollTo().performClick()
        composeRule.onNodeWithText("1 枚目の結果").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("結論").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("閉じる").performClick()
        composeRule.onNodeWithText("1 枚目の結果").assertDoesNotExist()
    }

    @Test
    fun explainsWhyStopped() {
        show(
            PhotoBatch(
                total = 5,
                items = listOf(done(1, "丸", null), BatchItem(2, BatchOutcome.Failed(ApiProblem.TooManyFailures), null)),
                running = false,
                stoppedBy = ApiProblem.TooManyFailures,
            ),
        )

        // 止めた理由は読み上げの知らせの 1 行に入る
        composeRule.onNodeWithText("続けられないため, 途中で止めました (ML-Studio が他の写真を処理中です)", substring = true).performScrollTo().assertIsDisplayed()
        // 止めた写真の行には「写真を選び直してください」で終わる文が出る (押す物は無い)
        composeRule.onNodeWithText("ML-Studio がいま他の写真を処理中で, 受け付けられません", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("3 枚目から後は送っていません", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("3 枚目: 送っていません").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("5 枚目: 送っていません").performScrollTo().assertIsDisplayed()
    }
}
