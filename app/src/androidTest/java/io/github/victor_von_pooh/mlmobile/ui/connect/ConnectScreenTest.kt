package io.github.victor_von_pooh.mlmobile.ui.connect

import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import io.github.victor_von_pooh.mlmobile.ui.common.DANGER_BUTTON_TAG
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.victor_von_pooh.mlmobile.data.ConnectProblem
import io.github.victor_von_pooh.mlmobile.data.StudioInfo
import io.github.victor_von_pooh.mlmobile.ui.camera.CameraPermissionDenied
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * ML-Studio との接続の画面のテスト. 端末かエミュレータの上で動く (`./gradlew connectedDebugAndroidTest`).
 *
 * 描くだけの部品 (ConnectContent) に状態を渡し, 利用者に見える文で部品を探して確認する.
 * カメラは使わず, 代わりにタップすると決まった文字を「読み取った」とする部品を渡す.
 */
@RunWith(AndroidJUnit4::class)
class ConnectScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    /** タップされた操作の記録. */
    private val calls = mutableListOf<String>()

    private fun show(state: ConnectUiState) {
        composeRule.setContent {
            MLMobileTheme {
                ConnectContent(
                    state = state,
                    onOpenMain = { calls += "main" },
                    onStartScan = { calls += "scan" },
                    onCancelScan = { calls += "cancel" },
                    onScanned = { calls += "scanned:$it" },
                    onRetry = { calls += "retry" },
                    onForget = { calls += "forget" },
                    scanner = { scanned, _ ->
                        Button(onClick = { scanned("mlstudio://connect?v=2") }) { Text("読んだことにする") }
                    },
                )
            }
        }
    }

    @Test
    fun showsAppNameAndHeading() {
        show(ConnectUiState(status = ConnectStatus.NoConnection))

        composeRule.onNodeWithText("ML-Mobile").assertIsDisplayed()
        // 見出しは読み上げでも見出しとして扱われる
        composeRule.onNodeWithText("ML-Studio との接続")
            .assertIsDisplayed()
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
    }

    @Test
    fun startsScanWhenNoConnection() {
        show(ConnectUiState(status = ConnectStatus.NoConnection))

        composeRule.onNodeWithText("QR コードを読み取る").performClick()

        assertEquals(listOf("scan"), calls)
        // 保存した接続先が無いので「接続先を削除」は表示されない
        composeRule.onNodeWithText("接続先を削除").assertDoesNotExist()
    }

    @Test
    fun passesScannedText() {
        show(ConnectUiState(status = ConnectStatus.NoConnection, scanning = true))

        composeRule.onNodeWithText("読んだことにする").performClick()

        assertEquals(listOf("scanned:mlstudio://connect?v=2"), calls)
    }

    @Test
    fun showsShellWhenConnected() {
        show(
            ConnectUiState(
                status = ConnectStatus.Connected(StudioInfo(name = "ML-Studio", version = "0.4.0", machine = null)),
                url = "http://mac.example.ts.net:8000",
                hasSaved = true,
            ),
        )

        composeRule.onNodeWithText("接続しました。").assertIsDisplayed()
        composeRule.onNodeWithText("ML-Studio").assertIsDisplayed()
        composeRule.onNodeWithText("0.4.0").assertIsDisplayed()
        // Mac の名前が無いときは「-」. 名前と値は読み上げで 1 つにまとめた行なので, 「Mac の名前」の行の値として確認する
        composeRule.onNode(hasText("Mac の名前") and hasText("-")).assertIsDisplayed()
        composeRule.onNodeWithText("http://mac.example.ts.net:8000").assertIsDisplayed()
        composeRule.onNodeWithText("もう一度接続する").assertDoesNotExist()

        composeRule.onNodeWithText("問題を見る").performScrollTo().performClick()
        assertEquals(listOf("main"), calls)
    }

    private val connected = ConnectUiState(
        status = ConnectStatus.Connected(StudioInfo(name = "家の Mac", version = "0.4.0", machine = null)),
        url = "http://mac.example.ts.net:8000",
        hasSaved = true,
    )

    @Test
    fun forgetAsksBeforeRemoving() {
        show(connected)

        // 「接続先を削除」だけでは消さず, 確認のダイアログを出す. ダイアログには消す ML-Studio の名前が出る
        composeRule.onNodeWithText("接続先を削除").performScrollTo().performClick()
        composeRule.onNode(hasText("この ML-Studio を削除しますか") and hasAnyAncestor(isDialog())).assertIsDisplayed()
        composeRule.onNode(hasText("「家の Mac」の接続情報を", substring = true) and hasAnyAncestor(isDialog())).assertIsDisplayed()
        assertEquals(emptyList<String>(), calls)

        // 確認のボタンは赤の文字のボタン. タップすると消す
        composeRule.onNode(hasText("削除する") and hasTestTag(DANGER_BUTTON_TAG) and hasAnyAncestor(isDialog())).performClick()
        assertEquals(listOf("forget"), calls)
        composeRule.onNode(isDialog()).assertDoesNotExist()
    }

    @Test
    fun forgetCanBeCancelled() {
        show(connected)

        composeRule.onNodeWithText("接続先を削除").performScrollTo().performClick()
        composeRule.onNode(hasText("やめる") and hasAnyAncestor(isDialog())).performClick()

        // 「やめる」では消さない
        composeRule.onNode(isDialog()).assertDoesNotExist()
        assertEquals(emptyList<String>(), calls)
    }

    @Test
    fun forgetDialogUsesUrlWhenNotConnected() {
        // 接続できず名前が分からないときは, 宛先で消す相手を示す
        show(ConnectUiState(status = ConnectStatus.Failed(ConnectProblem.Unreachable), url = "http://mac.example.ts.net:8000", hasSaved = true))

        composeRule.onNodeWithText("接続先を削除").performScrollTo().performClick()
        composeRule.onNode(hasText("「http://mac.example.ts.net:8000」の接続情報を", substring = true) and hasAnyAncestor(isDialog()))
            .assertIsDisplayed()
    }

    @Test
    fun showsWhatToDoWhenTokenIsWrong() {
        show(ConnectUiState(status = ConnectStatus.Failed(ConnectProblem.Unauthorized), hasSaved = true))

        composeRule.onNodeWithText("ML-Studio との接続が切れました", substring = true).assertIsDisplayed()
        // 同じトークンで試し直しても同じなので「もう一度接続する」は表示せず, 再読み込みを表示する
        composeRule.onNodeWithText("もう一度接続する").assertDoesNotExist()
        composeRule.onNodeWithText("QR コードをもう一度読み取る").assertIsDisplayed()
        // 接続していないので, 接続した後の画面へは進めない
        composeRule.onNodeWithText("問題を見る").assertDoesNotExist()
    }

    @Test
    fun showsWhatToDoWhenCodeIsRejected() {
        show(ConnectUiState(status = ConnectStatus.Failed(ConnectProblem.CodeRejected)))

        composeRule.onNodeWithText("QR コードに含まれる接続コードが使えません", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("Enter が効かないときは ML-Studio を起動し直してください", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("QR コードをもう一度読み取る").assertIsDisplayed()
        // 使えない接続コードで試し直しても同じなので「もう一度接続する」は表示しない
        composeRule.onNodeWithText("もう一度接続する").assertDoesNotExist()
    }

    @Test
    fun showsWhatToDoWhenLinkIsOld() {
        show(ConnectUiState(status = ConnectStatus.Failed(ConnectProblem.OldLink)))

        composeRule.onNodeWithText("古い形式の QR コードです", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("ML-Studio を最新のバージョンに更新してから", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("もう一度接続する").assertDoesNotExist()
    }

    @Test
    fun retriesWhenRequestsAreStopped() {
        show(ConnectUiState(status = ConnectStatus.Failed(ConnectProblem.TooManyFailures)))

        composeRule.onNodeWithText("60 秒の間は受け付けていません", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("もう一度接続する").performClick()

        assertEquals(listOf("retry"), calls)
    }

    @Test
    fun retriesWhenUnreachable() {
        show(ConnectUiState(status = ConnectStatus.Failed(ConnectProblem.Unreachable)))

        composeRule.onNodeWithText("ML-Studio に接続できません", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("もう一度接続する").performClick()

        assertEquals(listOf("retry"), calls)
    }

    @Test
    fun showsVersionsWhenApiVersionDiffers() {
        show(ConnectUiState(status = ConnectStatus.Failed(ConnectProblem.UnsupportedApiVersion(listOf(2)))))

        composeRule.onNodeWithText("(ML-Studio: 2、アプリ: 1)", substring = true).assertIsDisplayed()
    }

    @Test
    fun hidesButtonsWhileChecking() {
        show(ConnectUiState(status = ConnectStatus.Checking, hasSaved = true))

        composeRule.onNodeWithText("ML-Studio に接続しています…").assertIsDisplayed()
        composeRule.onNodeWithText("QR コードをもう一度読み取る").assertDoesNotExist()
        composeRule.onNodeWithText("接続先を削除").assertDoesNotExist()
    }

    @Test
    fun showsNextStepWhenCameraIsDenied() {
        composeRule.setContent {
            MLMobileTheme {
                CameraPermissionDenied(
                    onOpenSettings = { calls += "settings" },
                    onCancel = { calls += "cancel" },
                )
            }
        }

        composeRule.onNodeWithText("カメラを使う許可がありません", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("設定を開く").performClick()
        composeRule.onNodeWithText("やめる").performClick()

        assertEquals(listOf("settings", "cancel"), calls)
    }

    /** 塗りのボタンが 1 つだけで, その文字が [label] であることを確認する. */
    private fun assertOnlyPrimary(label: String) {
        composeRule.onAllNodesWithTag(PRIMARY_BUTTON_TAG).assertCountEquals(1)
        composeRule.onNodeWithTag(PRIMARY_BUTTON_TAG).assert(hasText(label))
    }

    @Test
    fun primaryIsOpenMainWhenConnected() {
        show(
            ConnectUiState(
                status = ConnectStatus.Connected(StudioInfo(name = "ML-Studio", version = "0.4.0", machine = null)),
                url = "https://mac.example.ts.net:8765",
                hasSaved = true,
            ),
        )

        assertOnlyPrimary("問題を見る")
        // 読み取り直しは枠のボタン, 接続先の削除は赤の枠のボタン
        composeRule.onNode(hasText("QR コードをもう一度読み取る") and hasTestTag(PRIMARY_BUTTON_TAG)).assertDoesNotExist()
        composeRule.onNode(hasText("接続先を削除") and hasTestTag(DANGER_BUTTON_TAG)).assertExists()
    }

    @Test
    fun primaryIsRetryWhenRetryHelps() {
        show(ConnectUiState(status = ConnectStatus.Failed(ConnectProblem.Unreachable), hasSaved = true))

        assertOnlyPrimary("もう一度接続する")
    }

    @Test
    fun primaryIsScanWhenRetryDoesNotHelp() {
        // 401 は待っても同じなので「もう一度接続する」を出さず, 読み取り直しが次に押すボタンになる
        show(ConnectUiState(status = ConnectStatus.Failed(ConnectProblem.Unauthorized), hasSaved = true))

        assertOnlyPrimary("QR コードをもう一度読み取る")
    }

    @Test
    fun primaryIsScanWhenNoConnection() {
        show(ConnectUiState(status = ConnectStatus.NoConnection))

        assertOnlyPrimary("QR コードを読み取る")
    }
}
