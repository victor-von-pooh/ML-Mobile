package io.github.victor_von_pooh.mlmobile.ui.photo

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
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

/**
 * 写真で推論の画面のテスト. 通信もカメラもギャラリーも使わず, 決めた状態を渡して描画を確認する.
 * (カメラとギャラリーは別のアプリの画面なので, 手元の端末で確認する)
 */
@RunWith(AndroidJUnit4::class)
class PhotoScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val bundles = listOf(
        PhotoBundle("b1", "図形の分類", "image"),
        PhotoBundle("b2", "既製の分類", "ready"),
    )
    private val prediction = PhotoPrediction(
        id = "r1", bundle = "図形の分類",
        classes = listOf(PhotoClass("丸", 0.873), PhotoClass("四角", 0.127)),
        conclusion = "丸の可能性が高いです",
    )

    private var refreshed = 0
    private var openedConnect = 0
    private var taken = 0
    private var picked = 0
    private var resent = 0
    private val selectedIds = mutableListOf<String>()

    private fun show(
        bundles: Loadable<List<PhotoBundle>> = Loadable(value = this.bundles),
        selected: String? = null,
        send: PhotoSend = PhotoSend.Idle,
    ) {
        composeRule.setContent {
            MLMobileTheme {
                PhotoContent(
                    bundles = bundles,
                    selectedBundle = selected,
                    send = send,
                    problemName = "図形の仕分け",
                    onRefresh = { refreshed++ },
                    onOpenConnect = { openedConnect++ },
                    onSelectBundle = { selectedIds += it },
                    onTakePhoto = { taken++ },
                    onPickPhoto = { picked++ },
                    onResend = { resent++ },
                )
            }
        }
    }

    @Test
    fun showsBundlesWithKindsAndSelectsFirstByDefault() {
        show()

        composeRule.onNodeWithText("写真で推論")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        composeRule.onNodeWithText("問題: 図形の仕分け").assertIsDisplayed()
        composeRule.onNodeWithText("図形の分類").assertIsDisplayed()
        composeRule.onNodeWithText("既製の分類").assertIsDisplayed()
        // 種類の名前は結果のタブと同じ
        composeRule.onNodeWithText("種類: 画像").assertIsDisplayed()
        composeRule.onNodeWithText("種類: 既製のモデル").assertIsDisplayed()
        // 選んでいなければ先頭のパッケージに選択のマークが付く
        composeRule.onNodeWithText("図形の分類").assertIsSelected()
        composeRule.onNodeWithText("既製の分類").assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, false))
    }

    @Test
    fun choosesBundleByTapping() {
        show(selected = "b2")

        composeRule.onNodeWithText("既製の分類").assertIsSelected()
        composeRule.onNodeWithText("図形の分類").performClick()

        assertEquals(listOf("b1"), selectedIds)
    }

    @Test
    fun startsCameraOrGalleryFromButtons() {
        show()

        composeRule.onNodeWithText("写真を撮る").assertIsEnabled().performClick()
        composeRule.onNodeWithText("ギャラリーから選ぶ").assertIsEnabled().performClick()

        assertEquals(1, taken)
        assertEquals(1, picked)
    }

    @Test
    fun disablesButtonsWhileSending() {
        show(send = PhotoSend.Sending)

        // 送っている間はタップできず, 二重に送らない. 回るアイコンと文で進捗を伝える
        composeRule.onNodeWithText("写真を撮る").assertIsNotEnabled()
        composeRule.onNodeWithText("ギャラリーから選ぶ").assertIsNotEnabled()
        composeRule.onNodeWithText("推論しています。数十秒かかることがあります…").assertIsDisplayed()
        // パッケージの選び直しもタップできない
        composeRule.onNodeWithText("既製の分類").performClick()
        assertEquals(emptyList<String>(), selectedIds)
    }

    @Test
    fun disablesButtonsWhilePreparing() {
        show(send = PhotoSend.Preparing)

        composeRule.onNodeWithText("写真を撮る").assertIsNotEnabled()
        composeRule.onNodeWithText("写真を縮小しています…").assertIsDisplayed()
    }

    @Test
    fun showsTopClassesInPercentAndConclusion() {
        show(send = PhotoSend.Done(prediction))

        composeRule.onNodeWithText("推論の結果")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        // 種類と確からしさは割合でなく百分率. 読み上げは名前と値を連結して読む
        // 百分率の文字は読み上げから外してあり, testTag で探す. 画面の高さに収まらない端末があるので, 下へ送ってから確認する
        composeRule.onAllNodesWithTag("photo_percent", useUnmergedTree = true)[0].performScrollTo().assertIsDisplayed().assertTextEquals("87.3%")
        composeRule.onAllNodesWithTag("photo_percent", useUnmergedTree = true)[1].performScrollTo().assertIsDisplayed().assertTextEquals("12.7%")
        // 読み上げは名前と値を連結して読む
        composeRule.onNode(hasContentDescription("丸 87.3%")).performScrollTo().assertIsDisplayed()
        composeRule.onNode(hasContentDescription("四角 12.7%")).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("丸の可能性が高いです").performScrollTo().assertIsDisplayed()
        // 結果が表示された後は次の写真を選べる
        composeRule.onNodeWithText("写真を撮る").assertIsEnabled()
    }

    @Test
    fun sharesPredictionAsPlainTextWithoutPhoto() {
        val shared = mutableListOf<String>()
        composeRule.setContent {
            androidx.compose.runtime.CompositionLocalProvider(
                io.github.victor_von_pooh.mlmobile.ui.share.LocalTextSharer provides
                    io.github.victor_von_pooh.mlmobile.ui.share.TextSharer { shared += it },
            ) {
                MLMobileTheme {
                    PhotoContent(
                        bundles = Loadable(value = bundles),
                        selectedBundle = null,
                        send = PhotoSend.Done(prediction, finishedAtMillis = 1_764_549_000_000L),
                        problemName = "図形の仕分け",
                        onRefresh = {}, onOpenConnect = {}, onSelectBundle = {},
                        onTakePhoto = {}, onPickPhoto = {}, onResend = {},
                    )
                }
            }
        }
        composeRule.onNode(hasContentDescription("図形の分類 の結果を共有する")).performScrollTo().performClick()

        assertEquals(1, shared.size)
        // 時刻は ML-Studio の created_at でなく, 推論を終えた端末の時刻 (履歴と同じ書式)
        val time = io.github.victor_von_pooh.mlmobile.ui.photo.millisTimeText(1_764_549_000_000L)
        assertEquals(
            "写真の推論の結果: 図形の分類\n問題: 図形の仕分け\n推論した時刻: $time\n確からしさの高い種類:\n丸 87.3%\n四角 12.7%\n結論: 丸の可能性が高いです",
            shared[0],
        )
    }

    @Test
    fun showsHeldVerdictInsteadOfClassesAndConclusionForRedResult() {
        val red = PhotoPrediction(
            id = "r2", bundle = "図形の分類",
            experimentVerdictJson = Json.parseToJsonElement(
                """{"level": "bad", "reason": "比べる相手を明らかに下回りました。", "text": "20 枚中 3 枚だけ当たりました"}""",
            ),
        )
        show(send = PhotoSend.Done(red))

        composeRule.onNodeWithText("比べる相手を明らかに下回りました。").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("結論はまだ出していません。", substring = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("20 枚中 3 枚だけ当たりました").performScrollTo().assertIsDisplayed()
        // 種類の確からしさと結論は出さない. 結論そのものが応答に無いので「承知の上で結論を見る」も出さない
        composeRule.onNodeWithText("確からしさの高い種類").assertDoesNotExist()
        composeRule.onAllNodesWithTag("photo_percent", useUnmergedTree = true).assertCountEquals(0)
        composeRule.onNodeWithText("結論").assertDoesNotExist()
        composeRule.onNodeWithText("承知の上で結論を見る").assertDoesNotExist()
    }

    @Test
    fun showsDefaultHeadlineWhenRedReasonIsMissing() {
        val red = PhotoPrediction(id = "r4", bundle = "図形の分類", experimentVerdictJson = Json.parseToJsonElement("""{"level": "bad"}"""))
        show(send = PhotoSend.Done(red))

        // 見出しが無い赤は, 結果のタブと同じ既定の見出しを表示する
        composeRule.onNodeWithText("比べる相手を明らかに下回りました。").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("結論はまだ出していません。", substring = true).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun omitsHeldSentenceWhenTextIsNull() {
        val red = PhotoPrediction(
            id = "r3", bundle = "図形の分類",
            experimentVerdictJson = Json.parseToJsonElement("""{"level": "bad", "reason": "比べる相手を明らかに下回りました。", "text": null}"""),
        )
        show(send = PhotoSend.Done(red))

        composeRule.onNodeWithText("比べる相手を明らかに下回りました。").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("結論はまだ出していません。", substring = true).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun hidesConclusionWhenEmpty() {
        show(send = PhotoSend.Done(prediction.copy(conclusion = "")))

        composeRule.onAllNodesWithTag("photo_percent", useUnmergedTree = true)[0].performScrollTo().assertIsDisplayed().assertTextEquals("87.3%")
        composeRule.onNodeWithText("結論").assertDoesNotExist()
    }

    @Test
    fun showsRetryableFailureWithResendButton() {
        show(send = PhotoSend.Failed(ApiProblem.Unreachable))

        composeRule.onNodeWithText("ML-Studio から応答がありません", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("もう一度送る").performClick()

        assertEquals(1, resent)
    }

    @Test
    fun explainsEachPhotoErrorWithoutRetry() {
        // 同じ写真を送り直しても成功しない理由は, 何が起きたかと何をするかの文だけで, 送り直すボタンを表示しない
        val cases = mapOf(
            ApiProblem.UnexpectedStatus(413) to "写真が大きすぎて、ML-Studio が受け付けませんでした。別の写真を選ぶか、撮り直してください。",
            ApiProblem.UnexpectedStatus(415) to "ML-Studio が対応していない形式の写真です。JPEG か PNG の写真を選んでください。",
            ApiProblem.UnexpectedStatus(400) to "ML-Studio が写真を読めないか、この推論パッケージが写真を受け付けません。別の写真を選ぶか、写真を受け付けるパッケージを選び直してください。",
            ApiProblem.NotFound to "選んだ推論パッケージが ML-Studio に見つかりません。画面を下にスワイプして一覧を再読み込みし、選び直してください。",
        )
        // 理由を状態に持ち, 同じ画面の理由を順に差し替える (理由ごとに画面を組み直さないため)
        val problem = mutableStateOf<ApiProblem>(ApiProblem.NotFound)
        composeRule.setContent {
            MLMobileTheme {
                PhotoContent(
                    bundles = Loadable(value = bundles),
                    selectedBundle = null,
                    send = PhotoSend.Failed(problem.value),
                    problemName = "図形の仕分け",
                    onRefresh = {},
                    onOpenConnect = {},
                    onSelectBundle = {},
                    onTakePhoto = {},
                    onPickPhoto = {},
                    onResend = {},
                )
            }
        }
        for ((reason, text) in cases) {
            composeRule.runOnIdle { problem.value = reason }

            composeRule.onNodeWithText(text).assertIsDisplayed()
            composeRule.onNodeWithText("もう一度送る").assertDoesNotExist()
        }
    }

    @Test
    fun explainsTimeoutAfterSendingWithResend() {
        show(send = PhotoSend.Failed(ApiProblem.TimedOut))

        composeRule.onNodeWithText("推論が時間内に終わりませんでした", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("もう一度送る").assertIsDisplayed()
    }

    @Test
    fun showsBusyMessageForTooManyRequestsWithResend() {
        show(send = PhotoSend.Failed(ApiProblem.TooManyFailures))

        composeRule.onNodeWithText("ML-Studio がいま写真を受け付けられません", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("もう一度送る").assertIsDisplayed()
    }

    @Test
    fun showsPrepareFailureWithoutResend() {
        show(send = PhotoSend.Rejected(PrepareFailure.TooLarge))

        composeRule.onNodeWithText("写真を縮小しても大きすぎて送れません。別の写真を選んでください。").assertIsDisplayed()
        composeRule.onNodeWithText("もう一度送る").assertDoesNotExist()
        // 別の写真を選び直せる
        composeRule.onNodeWithText("写真を撮る").assertIsEnabled()
    }

    @Test
    fun opensConnectWhenUnauthorized() {
        show(send = PhotoSend.Failed(ApiProblem.Unauthorized))

        composeRule.onNodeWithText("ML-Studio との接続を開く").performClick()

        assertEquals(1, openedConnect)
    }

    @Test
    fun explainsWhenNoBundleAcceptsPhotos() {
        show(bundles = Loadable(value = emptyList()))

        composeRule.onNodeWithText("この問題に写真を受け付ける推論パッケージがありません", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("写真を撮る").assertDoesNotExist()
    }

    @Test
    fun showsLoadingProblemAndRetries() {
        show(bundles = Loadable(problem = ApiProblem.Unreachable))

        composeRule.onNodeWithText("再読み込み").performClick()

        assertEquals(1, refreshed)
    }
}
