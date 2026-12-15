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
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** 複数枚をまとめて推論したときの結果の一覧のテスト. 通信もギャラリーも使わず, 決めた状態を渡して描画を確認する. */
@RunWith(AndroidJUnit4::class)
class PhotoBatchScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val bundles = listOf(PhotoBundle("b1", "図形の分類", "image", kindName = "画像"))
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

        composeRule.onNodeWithText("3 枚のうち 1 枚の推論が成功しました。推論できなかったのは 2 枚です。").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("写真ごとの結果").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("2 枚目: 推論できませんでした。").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("写真が大きすぎて", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("この写真を読めませんでした", substring = true).performScrollTo().assertIsDisplayed()
        // 終わった後は「やめる」を表示しない
        composeRule.onNodeWithText("やめる").assertDoesNotExist()

        composeRule.onNodeWithText("1 枚目: 丸 87.3%").performScrollTo().performClick()
        composeRule.onNodeWithText("1 枚目の結果").assertIsDisplayed()
        composeRule.onNodeWithText("結論").assertIsDisplayed()
        composeRule.onNodeWithText("閉じる").performClick()
        composeRule.onNodeWithText("1 枚目の結果").assertDoesNotExist()
    }

    @Test
    fun showsHeldVerdictForRedResultInBatch() {
        val red = BatchItem(
            2,
            BatchOutcome.Done(
                PhotoPrediction(
                    id = "r2", bundle = "図形の分類",
                    experimentVerdictJson = Json.parseToJsonElement("""{"level": "bad", "reason": "比べる相手を明らかに下回りました。", "text": "20 枚中 3 枚だけ当たりました"}"""),
                ),
                finishedAtMillis = 1_764_549_000_000L,
            ),
            thumbnail = null,
        )
        show(PhotoBatch(total = 2, items = listOf(done(1, "丸", "丸の可能性が高いです"), red), running = false))

        // 一覧の行には種類ではなく「結論はまだ出していません」と判定の見出しを表示する. 緑などの行は今のまま
        composeRule.onNodeWithText("1 枚目: 丸 87.3%").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("2 枚目: 結論はまだ出していません。").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("比べる相手を明らかに下回りました。").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithText("2 枚目: 結論はまだ出していません。").performClick()
        composeRule.onNodeWithText("2 枚目の結果").assertIsDisplayed()
        composeRule.onNodeWithText("20 枚中 3 枚だけ当たりました").assertIsDisplayed()
        composeRule.onNodeWithText("確からしさの高い種類").assertDoesNotExist()
        composeRule.onNodeWithText("承知の上で結論を見る").assertDoesNotExist()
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

        // 止めた理由は読み上げのアナウンスの 1 行に入る
        composeRule.onNodeWithText("続けられないため、途中で止めました (ML-Studio が他の写真を処理中です)", substring = true).performScrollTo().assertIsDisplayed()
        // 止めた写真の行には「写真を選び直してください」で終わる文が表示される (タップできる部品は無い)
        composeRule.onNodeWithText("ML-Studio がいま他の写真を処理中で、受け付けられません", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("3 枚目から後は送っていません", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("3 枚目: 送っていません。").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("5 枚目: 送っていません。").performScrollTo().assertIsDisplayed()
    }
}
