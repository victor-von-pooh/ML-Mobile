package io.github.victor_von_pooh.mlmobile.ui.photo

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.core.app.ActivityOptionsCompat
import androidx.core.content.ContextCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.victor_von_pooh.mlmobile.data.ApiResult
import io.github.victor_von_pooh.mlmobile.data.PhotoBundle
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 写真のタブで「写真を撮る」をタップしたとき, カメラの許可が無いと案内が表示されることのテスト (docs/DEVICE_CHECK.md 5 章の手順 1).
 *
 * 許可のダイアログは [ActivityResultRegistry] を差し替えて断る. このテストのアプリにはカメラの許可を与えないので,
 * 許可の求め方 (CameraPermissionGate) は本物の流れのまま, ダイアログの結果だけが「断った」になる.
 * 画面は本物の [PhotoScreen] で, ML-Studio には接続しない.
 */
@RunWith(AndroidJUnit4::class)
class PhotoCameraDeniedTest {
    @get:Rule
    val composeRule = createComposeRule()

    /** 許可の求めを [requested] に記録して断り, 他の入り口 (カメラのアプリなど) は開かずに記録する. */
    private class DenyingRegistry : ActivityResultRegistry() {
        val requested = mutableListOf<String>()
        val otherLaunches = mutableListOf<ActivityResultContract<*, *>>()

        override fun <I, O> onLaunch(
            requestCode: Int,
            contract: ActivityResultContract<I, O>,
            input: I,
            options: ActivityOptionsCompat?,
        ) {
            if (contract is ActivityResultContracts.RequestPermission) {
                requested += input as String
                // RequestPermission の結果は Boolean (許可されたか)
                @Suppress("UNCHECKED_CAST")
                dispatchResult(requestCode, false as O)
            } else {
                otherLaunches += contract
            }
        }
    }

    @Test
    fun showsGuidanceWhenCameraPermissionIsDenied() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assertEquals(
            "このテストはカメラの許可が無い状態を前提にする",
            PackageManager.PERMISSION_DENIED,
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA),
        )
        val registry = DenyingRegistry()
        val owner = object : ActivityResultRegistryOwner {
            override val activityResultRegistry: ActivityResultRegistry = registry
        }
        val viewModel = PhotoViewModel(
            loadBundles = { ApiResult.Ok(listOf(PhotoBundle("b1", "既製の分類", "ready"))) },
            upload = { _, _, _ -> error("送らない") },
        )
        composeRule.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) {
                MLMobileTheme {
                    PhotoScreen(viewModel = viewModel, problemName = "図形の仕分け", onOpenConnect = {})
                }
            }
        }

        // パッケージの一覧が読み込まれて, ボタンが有効になってからタップする
        val take = hasText("写真を撮る")
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodes(take and isEnabled()).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNode(take).performScrollTo().performClick()

        composeRule.waitUntil(10_000) {
            composeRule.onAllNodes(hasText("カメラを使う許可がありません", substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNode(hasText("カメラを使う許可がありません", substring = true)).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("設定を開く").performScrollTo().assertIsDisplayed()
        // 許可を求めたのは 1 回だけで, カメラのアプリは開いていない
        assertEquals(listOf(Manifest.permission.CAMERA), registry.requested)
        assertEquals(emptyList<ActivityResultContract<*, *>>(), registry.otherLaunches.filterIsInstance<ActivityResultContracts.TakePicture>())
    }
}
