package io.github.victor_von_pooh.mlmobile.ui.screenshot

import android.app.Application
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.victor_von_pooh.mlmobile.data.StudioInfo
import io.github.victor_von_pooh.mlmobile.ui.connect.ConnectContent
import io.github.victor_von_pooh.mlmobile.ui.connect.ConnectStatus
import io.github.victor_von_pooh.mlmobile.ui.connect.ConnectUiState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * ML-Studio との接続の画面 ([ConnectContent]) を, 接続できた状態で撮影するテスト. 明るい表示と暗い表示の 2 枚を撮る.
 * 次に押す「問題を見る」(緑の塗り), 2 番目の「QR コードを読み直す」(枠), 「接続先を削除」(赤の枠) の 3 つの強さが並ぶ所を撮る.
 *
 * 撮影の設定と画像の置き場は `ProblemsScreenshotTest` と同じ.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = Screenshots.QUALIFIERS)
class ConnectScreenshotTest {
    @get:Rule
    val composeRule = createComposeRule()

    private fun capture(name: String, darkTheme: Boolean) {
        // 色のリソース (状態の色) は端末の明暗で選ばれるので, 暗い表示の写真では端末も暗い表示にする
        if (darkTheme) RuntimeEnvironment.setQualifiers("+night")
        Screenshots.capture(composeRule, name, darkTheme) {
            ConnectContent(
                state = ConnectUiState(
                    status = ConnectStatus.Connected(StudioInfo(name = "ML-Studio", version = "0.1.0", machine = "mac")),
                    url = "http://mac.example.ts.net:8000",
                    hasSaved = true,
                ),
                onOpenMain = {},
                onStartScan = {},
                onCancelScan = {},
                onScanned = {},
                onRetry = {},
                onForget = {},
            )
        }
    }

    @Test
    fun light() = capture("connect_light", darkTheme = false)

    @Test
    fun dark() = capture("connect_dark", darkTheme = true)
}
