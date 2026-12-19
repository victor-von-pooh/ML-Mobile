package io.github.victor_von_pooh.mlmobile.ui.screenshot

import android.app.Application
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.victor_von_pooh.mlmobile.data.Brief
import io.github.victor_von_pooh.mlmobile.data.InferenceResult
import io.github.victor_von_pooh.mlmobile.ui.common.Loadable
import io.github.victor_von_pooh.mlmobile.ui.results.ResultDetailContent
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 結果の詳細の画面を, 明るい表示と暗い表示で撮影するテスト. ML-Provide の結果の画面と同じ並び
 * (ラベル, 結論, 理由の箇条, 元の学習の曲線, 詳しく) が写る. 撮影の設定と画像の置き場は `ProblemsScreenshotTest` と同じ.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = Screenshots.QUALIFIERS)
class ResultDetailScreenshotTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val result = InferenceResult(
        id = "20261205-125100-a1b2c3", bundle = "解約の引き止め (2)", kind = "table", kindName = "表", createdAt = "2026-12-05T12:51:00",
        brief = Brief(
            decided = "12 行のうち 7 行を「解約」と判断しました.",
            verdict = "unknown",
            level = "unclear",
            reason = "差がはっきりしない。学習の評価で比べる相手と差があるとは言えません.",
            next = "正解のある表で確認してください.",
            headline = "12 件のうち 7 件を「解約」と判断した",
            headlineNote = "保留の 1 件は accuracy に数えない。",
            points = listOf("当たった割合は 92% (12 件中 11 件)。", "いつも「解約しない」でも 75% になる。", "確かめた件数が少なく、差があるとは言えない。"),
        ),
        experimentVerdictJson = buildJsonObject {
            put("level", "unclear")
            put("reason", "比べる相手と差があるとは言えません。")
        },
        jobJson = JsonPrimitive("a1b2c3d4e5f6"),
    )

    private fun capture(name: String, darkTheme: Boolean) {
        // 色のリソース (状態の色) は端末の明暗で選ばれるので, 暗い表示の写真では端末も暗い表示にする
        if (darkTheme) RuntimeEnvironment.setQualifiers("+night")
        Screenshots.capture(composeRule, name, darkTheme) {
            ResultDetailContent(
                state = Loadable(value = listOf(result)),
                resultId = result.id,
                problemName = "解約の引き止め",
                acknowledged = false,
                onAcknowledge = {},
                onBack = {},
            )
        }
    }

    @Test
    fun light() = capture("result_detail_light", darkTheme = false)

    @Test
    fun dark() = capture("result_detail_dark", darkTheme = true)
}
