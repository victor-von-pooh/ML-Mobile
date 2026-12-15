package io.github.victor_von_pooh.mlmobile.ui.largefont

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.victor_von_pooh.mlmobile.data.CheckInterval
import io.github.victor_von_pooh.mlmobile.data.EpochProgress
import io.github.victor_von_pooh.mlmobile.data.PhotoBundle
import io.github.victor_von_pooh.mlmobile.data.SavedStudio
import io.github.victor_von_pooh.mlmobile.data.TrainingJob
import io.github.victor_von_pooh.mlmobile.ui.camera.CameraPermissionDenied
import io.github.victor_von_pooh.mlmobile.ui.common.Loadable
import io.github.victor_von_pooh.mlmobile.ui.connect.CameraScanner
import io.github.victor_von_pooh.mlmobile.ui.photo.PhotoContent
import io.github.victor_von_pooh.mlmobile.ui.photo.PhotoSend
import io.github.victor_von_pooh.mlmobile.ui.settings.SettingsContent
import io.github.victor_von_pooh.mlmobile.ui.settings.SettingsState
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme
import io.github.victor_von_pooh.mlmobile.ui.training.StopState
import io.github.victor_von_pooh.mlmobile.ui.training.TrainingContent
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 文字を最大 (fontScale 2.0) にしたときの, 横向きの低い画面と確認のダイアログのテスト.
 * 横向きは, 高さを [LANDSCAPE_HEIGHT_DP] に絞ったコンテナ (はみ出した所は切る) で描いて確認する.
 */
@RunWith(AndroidJUnit4::class)
class LargeFontLandscapeAndDialogTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun showLarge(content: @Composable () -> Unit) {
        composeRule.setContent { LargeFont { MLMobileTheme { content() } } }
    }

    private fun showLandscape(content: @Composable () -> Unit) = showLarge {
        Box(Modifier.fillMaxWidth().requiredHeight(LANDSCAPE_HEIGHT_DP.dp).clipToBounds()) { content() }
    }

    // ---- カメラの許可が断られた画面 ----

    /** 置く側 ([CameraScanner]) が渡す, 残りの高さでスクロールさせる [Modifier] で描く. */
    @Test
    fun cameraPermissionDeniedInLandscape() {
        showLandscape {
            CameraScanner(
                onScanned = {},
                onCancel = {},
                permissionGate = { cancel, deniedModifier, _ ->
                    CameraPermissionDenied(onOpenSettings = {}, onCancel = cancel, modifier = deniedModifier)
                },
            )
        }

        composeRule.onNodeWithText("設定を開く").performScrollTo().assertIsDisplayed()
        composeRule.onNode(hasText("やめる") and hasClickAction()).performScrollTo().assertIsDisplayed()
        composeRule.assertFitsLargeFont()
    }

    /** 写真の画面 (スクロールする列) の中で許可を断られた画面を表示しても落ちない. */
    @Test
    fun cameraPermissionDeniedInsidePhotoColumn() {
        showLarge {
            PhotoContent(
                bundles = Loadable(value = listOf(PhotoBundle("b1", "図形の分類", "image", kindName = "画像"))),
                selectedBundle = "b1",
                send = PhotoSend.Idle,
                problemName = "図形の仕分け",
                onRefresh = {}, onOpenConnect = {}, onSelectBundle = {}, onTakePhoto = {}, onPickPhoto = {}, onResend = {},
                cameraGate = { CameraPermissionDenied(onOpenSettings = {}, onCancel = {}) },
            )
        }

        composeRule.onNodeWithText("設定を開く").performScrollTo().assertIsDisplayed()
        composeRule.assertFitsLargeFont()
    }

    // ---- QR の読み取り ----

    @Test
    fun cameraScannerInLandscape() {
        var cancelled = 0
        showLandscape {
            CameraScanner(
                onScanned = {},
                onCancel = { cancelled++ },
                permissionGate = { _, _, content -> content() },
                qrScanner = { _, modifier -> Box(modifier) },
            )
        }

        composeRule.onNodeWithText("QR コードを読み取る").assertIsDisplayed()
        composeRule.onNode(hasText("やめる") and hasClickAction()).assertIsDisplayed()
        composeRule.assertFitsLargeFont()
        composeRule.onNode(hasText("やめる") and hasClickAction()).performClick()
        org.junit.Assert.assertEquals(1, cancelled)
    }

    // ---- 確認のダイアログ ----

    @Test
    fun stopConfirmDialog() {
        val running = TrainingJob(
            job = "j2", state = "running", stateName = "実行中", startedAt = "2026-11-30T21:05:00",
            epoch = EpochProgress(3.0, 20.0), elapsedSec = 125.0, remainingSec = 700.0,
        )
        showLarge {
            TrainingContent(
                state = Loadable(value = listOf(running)),
                problemName = "解約の引き止め",
                selectedJob = null,
                curve = Loadable(),
                stop = StopState(),
                onRefresh = {}, onRefreshCurve = {}, onSelect = {}, onStop = {},
                onDismissStopProblem = {}, onOpenConnect = {},
            )
        }
        composeRule.onNode(hasText("学習を止める") and hasClickAction()).performScrollTo().performClick()

        composeRule.onNodeWithText("この学習を止めますか").assertIsDisplayed()
        composeRule.onNodeWithText("エポックの区切りで止まります。").assertIsDisplayed()
        composeRule.assertFitsLargeFont()
    }

    private val longUrl = "https://a-very-long-research-lab-machine-name.tail1234567890.ts.net:8765/studio/api/v1"

    private fun showSettings() {
        val home = SavedStudio(longUrl, "研究室の Mac のとても長い名前", active = true)
        val lab = SavedStudio("https://lab.example.ts.net:8765", "家の Mac", active = false)
        showLarge {
            SettingsContent(
                state = SettingsState(
                    loaded = true,
                    studios = listOf(home, lab),
                    notificationsEnabled = true,
                    checkInterval = CheckInterval.Default,
                ),
                versionName = "0.1.0",
                onNotificationsChange = {}, onKindsChange = { _, _ -> }, onIntervalSelect = {},
                onSwitch = {}, onRemove = {}, onAddStudio = {},
            )
        }
    }

    @Test
    fun switchConfirmDialog() {
        showSettings()
        composeRule.onNode(hasText("切り替える") and hasClickAction()).performScrollTo().performClick()

        composeRule.onNodeWithText("ML-Studio を切り替えますか").assertIsDisplayed()
        composeRule.assertFitsLargeFont()
    }

    @Test
    fun removeConfirmDialogWithLongUrl() {
        showSettings()
        composeRule.onNode(androidx.compose.ui.test.hasContentDescription("研究室の Mac のとても長い名前 を削除")).performScrollTo().performClick()

        composeRule.onNodeWithText("この ML-Studio を削除しますか").assertIsDisplayed()
        composeRule.onNode(hasText("削除する") and hasClickAction()).assertIsDisplayed()
        composeRule.assertFitsLargeFont()
    }

    private companion object {
        /** 横向きの画面の高さの目安 (dp). */
        const val LANDSCAPE_HEIGHT_DP = 360
    }
}
