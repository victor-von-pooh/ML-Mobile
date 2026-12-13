package io.github.victor_von_pooh.mlmobile.ui.screenshot

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.victor_von_pooh.mlmobile.data.ConnectionState
import io.github.victor_von_pooh.mlmobile.ui.main.MainTopBar
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 上の帯 ([MainTopBar]) を, 接続の 4 つの状態 (接続中, 接続できない, 再接続が必要, 確認中) で縦に並べて撮影し,
 * 保存した画像と比較するテスト. 明るい表示と暗い表示の 2 枚を撮る.
 *
 * 画像は `app/src/test/screenshots` に置く. 撮影の条件は [ProblemsScreenshotTest] と同じ.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = Screenshots.QUALIFIERS)
class MainTopBarScreenshotTest {
    @get:Rule
    val composeRule = createComposeRule()

    private fun capture(name: String, darkTheme: Boolean) {
        // 状態の色は端末の明暗で選ばれるので, 暗い表示の写真では端末も暗い表示にする
        if (darkTheme) RuntimeEnvironment.setQualifiers("+night")
        Screenshots.capture(composeRule, name, darkTheme) {
            Column {
                ConnectionState.entries.forEach { state ->
                    MainTopBar(title = "問題の一覧と進捗", useRail = false, onOpenConnect = {}, onOpenSettings = {}, connection = state)
                    HorizontalDivider()
                }
            }
        }
    }

    @Test
    fun light() = capture("top_bar_connection_light", darkTheme = false)

    @Test
    fun dark() = capture("top_bar_connection_dark", darkTheme = true)
}
