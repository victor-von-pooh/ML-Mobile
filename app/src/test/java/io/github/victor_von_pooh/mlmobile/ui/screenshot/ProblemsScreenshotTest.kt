package io.github.victor_von_pooh.mlmobile.ui.screenshot

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RoborazziOptions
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
 * 問題のタブの画面を, 明るい表示, 暗い表示, 文字の最大の 3 通りで撮って, 保存した画像と比べるテスト.
 *
 * 画像は `app/src/test/screenshots` に置く. 更新は `./gradlew recordRoborazziDebug`, 比較は `./gradlew verifyRoborazziDebug`
 * (使い方は docs/DESIGN.md の 6 の節).
 *
 * 撮る環境は [Config] で固定する. 機種は Pixel 8 と同じ大きさ (411 x 891 dp), 密度は xxhdpi (420dpi 相当), 言語は日本語, Android は API 35.
 * アプリ本体の Application は使わず (WorkManager などを起動するため), 何もしない Application に替える.
 * 時刻や乱数は使わず, データは画面のテスト (`ProblemsScreenTest`) と同じ偽の問題を渡す.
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
        /** 許容する差. 全ての画素のうち, 違う画素の割合がこの値以下なら同じ画像と見なす (0.01 は 1%). 3 枚とも同じ値. */
        const val CHANGE_THRESHOLD = 0.01f

        val OPTIONS = RoborazziOptions(
            compareOptions = RoborazziOptions.CompareOptions(changeThreshold = CHANGE_THRESHOLD),
        )
    }
}
