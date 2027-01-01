package io.github.victor_von_pooh.mlmobile.ui.screenshot

import android.app.Application
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.victor_von_pooh.mlmobile.data.ApiProblem
import io.github.victor_von_pooh.mlmobile.data.Brief
import io.github.victor_von_pooh.mlmobile.data.BundleKind
import io.github.victor_von_pooh.mlmobile.data.InferenceResult
import io.github.victor_von_pooh.mlmobile.data.Snapshot
import io.github.victor_von_pooh.mlmobile.data.VerdictLevel
import io.github.victor_von_pooh.mlmobile.ui.common.Loadable
import io.github.victor_von_pooh.mlmobile.ui.results.ResultsContent
import io.github.victor_von_pooh.mlmobile.ui.results.ResultsFilter
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 結果のタブの画面を, 明るい表示と暗い表示で撮影するテスト. 次の 3 つを撮る.
 *
 * - 絞り込みのチップを選んでいない画面 (判定の色の違いと, 隠した赤の結論が写る)
 * - 絞り込みのチップを選んだ画面 (DEVICE_CHECK から外した, チップの暗い表示の確認)
 * - 接続できないときの帯 (同じく外した, 帯の暗い表示の確認)
 *
 * 撮影の設定と画像の置き場は `ProblemsScreenshotTest` と同じ. データは `ResultsScreenTest` と同じ形のダミーを渡す.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = Screenshots.QUALIFIERS)
class ResultsScreenshotTest {
    @get:Rule
    val composeRule = createComposeRule()

    /** ML-Studio が返す種類の名前 (見本のデータ). */
    private val kindNames = mapOf("image" to "画像", "ready" to "学習済みのモデル")

    private fun result(id: String, kind: String, level: String?, reason: String, createdAt: String) = InferenceResult(
        id = id, bundle = "解約の予測 ", kind = kind, kindName = kindNames[kind], createdAt = createdAt,
        brief = Brief(
            decided = "解約しそうな顧客を見分けます",
            verdict = "reliable",
            reason = "当てになる。accuracy は 91% です",
            next = "新しい顧客で試してください",
        ),
        experimentVerdictJson = buildJsonObject {
            put("level", level)
            put("reason", reason)
        },
    )

    private val results = listOf(
        result("a", "image", "bad", "比べる相手を明らかに下回りました。", "2026-12-01T09:30:00"),
        result("b", "image", "good", "比べる相手を上回りました。", "2026-12-01T08:10:00"),
        result("c", "ready", "unclear", "比べる相手と差があるとは言えません。", "2026-11-30T21:05:00"),
        InferenceResult(id = "d", bundle = "学習済みの分類", kind = "ready", kindName = "学習済みのモデル", createdAt = null),
    )

    private fun capture(name: String, darkTheme: Boolean, state: Loadable<List<InferenceResult>>, filter: ResultsFilter = ResultsFilter()) {
        // 色のリソース (状態の色, 行の背景) は端末の明暗で選ばれるので, 暗い表示の写真では端末も暗い表示にする
        if (darkTheme) RuntimeEnvironment.setQualifiers("+night")
        Screenshots.capture(composeRule, name, darkTheme) {
            ResultsContent(
                state = state, problemName = "解約の引き止め",
                onRefresh = {}, onOpenConnect = {},
                filter = filter,
            )
        }
    }

    private val live = Loadable(value = results)
    private val snapshot = Loadable(
        problem = ApiProblem.Unreachable,
        snapshot = Snapshot(results, "2026-11-30T21:05:00"),
    )
    private val filterSelected = ResultsFilter(levels = setOf(VerdictLevel.Bad, VerdictLevel.Good), kinds = setOf(BundleKind.Image))

    @Test
    fun light() = capture("results_light", darkTheme = false, state = live)

    @Test
    fun dark() = capture("results_dark", darkTheme = true, state = live)

    @Test
    fun filteredLight() = capture("results_filtered_light", darkTheme = false, state = live, filter = filterSelected)

    @Test
    fun filteredDark() = capture("results_filtered_dark", darkTheme = true, state = live, filter = filterSelected)

    @Test
    fun snapshotLight() = capture("results_snapshot_light", darkTheme = false, state = snapshot)

    @Test
    fun snapshotDark() = capture("results_snapshot_dark", darkTheme = true, state = snapshot)
}
