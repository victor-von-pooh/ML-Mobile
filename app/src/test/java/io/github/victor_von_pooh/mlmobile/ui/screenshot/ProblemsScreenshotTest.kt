package io.github.victor_von_pooh.mlmobile.ui.screenshot

import android.app.Application
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.victor_von_pooh.mlmobile.data.Problem
import io.github.victor_von_pooh.mlmobile.data.StageProgress
import io.github.victor_von_pooh.mlmobile.ui.common.Loadable
import io.github.victor_von_pooh.mlmobile.ui.problems.ProblemsContent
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
@Config(sdk = [35], application = Application::class, qualifiers = Screenshots.QUALIFIERS)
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

    // 必須の問いを残して書き出した問題の設定は途中 (段階の帯に左半分を塗った灰の丸)
    private val umbrella = Problem(
        id = "fedcba987654",
        name = "傘を持っていくかの判断",
        progress = mapOf(
            "problem" to StageProgress("partial", "答えていない必須の問いが 2 件残っています。"),
            "data" to StageProgress("none"),
        ),
    )

    private fun capture(name: String, darkTheme: Boolean, fontScale: Float = 1f) {
        // 色のリソース (状態の色, 行の背景) は端末の明暗で選ばれるので, 暗い表示の写真では端末も暗い表示にする
        if (darkTheme) RuntimeEnvironment.setQualifiers("+night")
        Screenshots.capture(composeRule, name, darkTheme, fontScale) {
            ProblemsContent(
                state = Loadable(value = listOf(churn, shapes, umbrella)),
                selectedId = churn.id,
                onRefresh = {},
                onSelect = {},
                onOpenConnect = {},
            )
        }
    }

    @Test
    fun light() = capture("problems_light", darkTheme = false)

    @Test
    fun dark() = capture("problems_dark", darkTheme = true)

    @Test
    fun largeFont() = capture("problems_large_font", darkTheme = false, fontScale = 2f)
}
