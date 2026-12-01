package io.github.victor_von_pooh.mlmobile.ui.screenshot

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.ThresholdValidator
import com.dropbox.differ.SimpleImageComparator
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.victor_von_pooh.mlmobile.data.Problem
import io.github.victor_von_pooh.mlmobile.data.StageProgress
import io.github.victor_von_pooh.mlmobile.ui.common.Loadable
import io.github.victor_von_pooh.mlmobile.ui.problems.ProblemsContent
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 問題のタブの画面を, 明るい表示, 暗い表示, 文字の最大の 3 通りで撮影し, 保存した画像と比較するテスト.
 *
 * 画像は `app/src/test/screenshots` に置く. 更新は `./gradlew recordRoborazziDebug`, 比較は `./gradlew verifyRoborazziDebug`
 * (使い方は docs/DESIGN.md の 6 の節).
 *
 * 撮影の条件は [Config] で固定する. 画面の大きさ (dp) は Pixel 8 と同じ 411 x 891 dp, 密度は xxhdpi (480dpi), 言語は日本語, Android は API 35.
 * アプリ本体の Application は WorkManager などを起動してしまうため使わず, 何もしない Application に差し替える.
 * 時刻や乱数は使わない. データは `ProblemsScreenTest` と同じダミーの問題を渡す.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "ja-w411dp-h891dp-port-notnight-xxhdpi")
class ProblemsScreenshotTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val churn = Problem(
        id = "a1b2c3d4e5f6",
        name = "解約の引き止め",
        progress = mapOf(
            "problem" to StageProgress("done", "学習のプロジェクトを書き出しました"),
            "data" to StageProgress("stale", "問題の答えが変わりました"),
            "model" to StageProgress("none"),
            "train" to null,
            "infer" to StageProgress("paused"),
        ),
    )
    private val shapes = Problem(
        id = "0123456789ab",
        name = "図形の写真の仕分け",
        progress = mapOf("problem" to StageProgress("blocked"), "data" to StageProgress("skip")),
    )

    private fun capture(name: String, darkTheme: Boolean, fontScale: Float = 1f) {
        RuntimeEnvironment.setFontScale(fontScale)
        composeRule.setContent {
            MLMobileTheme(darkTheme = darkTheme) {
                // アプリでは Scaffold がテーマの背景色を描く. テストでは Surface が同じ役を担う (無いと暗い表示でも背景が白のままになる)
                Surface(color = MaterialTheme.colorScheme.background) {
                    ProblemsContent(
                        state = Loadable(value = listOf(churn, shapes)),
                        selectedId = churn.id,
                        onRefresh = {},
                        onSelect = {},
                        onOpenConnect = {},
                    )
                }
            }
        }
        composeRule.onRoot().captureRoboImage("src/test/screenshots/$name.png", roborazziOptions = OPTIONS)
    }

    @Test
    fun light() = capture("problems_light", darkTheme = false)

    @Test
    fun dark() = capture("problems_dark", darkTheme = true)

    @Test
    fun largeFont() = capture("problems_large_font", darkTheme = false, fontScale = 2f)

    private companion object {
        /**
         * 許容する差. 1 ピクセルの色の距離 (0 から 1) がこの値以下なら, 同じ色と見なす. 3 枚とも同じ値.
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
    }
}
