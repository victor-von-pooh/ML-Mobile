package io.github.victor_von_pooh.mlmobile.ui.screenshot

import androidx.compose.runtime.CompositionLocalProvider
import io.github.victor_von_pooh.mlmobile.testing.SAMPLE_SCREEN_NAMES
import io.github.victor_von_pooh.mlmobile.ui.common.LocalScreenNames
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onRoot
import com.dropbox.differ.SimpleImageComparator
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.ThresholdValidator
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme
import org.robolectric.RuntimeEnvironment

/**
 * スクリーンショットのテストで共通の設定.
 *
 * 画像は `app/src/test/screenshots` に置く.
 */
internal object Screenshots {
    /**
     * 撮影する `@Config` の qualifiers. 言語は日本語, 画面は Pixel 8 と同じ 411 x 891 dp の縦向き,
     * 密度は xxhdpi (480dpi). 表示は明るい表示にして, 暗い表示は `darkTheme` の引数で切り替える.
     */
    const val QUALIFIERS = "ja-w411dp-h891dp-port-notnight-xxhdpi"

    /**
     * 許容する差. 1 ピクセルの色の距離 (0 から 1) がこの値以下なら, 同じ色と見なす. 全ての画像で同じ値.
     * 文字の縁のわずかな色の揺れだけを吸収する. 距離がこれより大きいピクセルが 1 つでもあれば失敗する
     * (文字 1 つの変更は全体の約 0.01% のピクセルしか変えず, 割合で許容すると見逃すため).
     */
    const val MAX_DISTANCE = 0.02f

    val OPTIONS = RoborazziOptions(
        compareOptions = RoborazziOptions.CompareOptions(
            imageComparator = SimpleImageComparator(maxDistance = MAX_DISTANCE),
            // 色の距離が MAX_DISTANCE を超えたピクセルの割合の許容. 0 なら 1 つでも超えたら失敗する
            resultValidator = ThresholdValidator(0f),
        ),
    )

    /** 画面 [content] を, 明るい表示か暗い表示で描画して, 画像 `$name.png` を撮る. [beforeCapture] で画面を操作できる. */
    fun capture(
        rule: ComposeContentTestRule,
        name: String,
        darkTheme: Boolean,
        fontScale: Float = 1f,
        beforeCapture: () -> Unit = {},
        content: @Composable () -> Unit,
    ) {
        RuntimeEnvironment.setFontScale(fontScale)
        rule.setContent {
            MLMobileTheme(darkTheme = darkTheme) {
                // アプリでは Scaffold がテーマの背景色を描く. テストでは Surface が同じ役を担う (無いと暗い表示でも背景が白のままになる)
                // 名前の表はアプリでは ML-Studio から受け取る. テストは ML-Studio と同じ名前の見本を渡す
                CompositionLocalProvider(LocalScreenNames provides SAMPLE_SCREEN_NAMES) {
                    Surface(color = MaterialTheme.colorScheme.background) { content() }
                }
            }
        }
        beforeCapture()
        rule.onRoot().captureRoboImage("src/test/screenshots/$name.png", roborazziOptions = OPTIONS)
    }
}
