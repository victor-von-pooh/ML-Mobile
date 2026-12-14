package io.github.victor_von_pooh.mlmobile.ui.screenshot

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.victor_von_pooh.mlmobile.ui.notification.NotificationPrompt
import io.github.victor_von_pooh.mlmobile.ui.notification.NotificationPromptCard
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 学習のタブの通知の案内 ([NotificationPromptCard]) を撮影し, 保存した画像と比較するテスト. 明るい表示と暗い表示の 2 枚を撮る.
 * 許可を求める案内 (エミルの絵と文) を撮る. 断った後の案内はエミルを置かない文だけなので撮らない.
 *
 * 画像は `app/src/test/screenshots` に置く. 撮影の条件は [ProblemsScreenshotTest] と同じ.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = Screenshots.QUALIFIERS)
class NotificationPromptScreenshotTest {
    @get:Rule
    val composeRule = createComposeRule()

    private fun capture(name: String, darkTheme: Boolean) {
        Screenshots.capture(composeRule, name, darkTheme) {
            Column(modifier = Modifier.padding(16.dp)) {
                NotificationPromptCard(NotificationPrompt.Ask, onAllow = {}, onLater = {}, onClose = {})
            }
        }
    }

    @Test
    fun light() = capture("notification_prompt_light", darkTheme = false)

    @Test
    fun dark() = capture("notification_prompt_dark", darkTheme = true)
}
