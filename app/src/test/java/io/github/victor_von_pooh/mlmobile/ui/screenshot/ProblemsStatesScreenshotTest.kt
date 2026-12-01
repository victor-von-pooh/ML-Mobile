package io.github.victor_von_pooh.mlmobile.ui.screenshot

import android.app.Application
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.victor_von_pooh.mlmobile.data.ApiProblem
import io.github.victor_von_pooh.mlmobile.data.Problem
import io.github.victor_von_pooh.mlmobile.data.Snapshot
import io.github.victor_von_pooh.mlmobile.data.StageProgress
import io.github.victor_von_pooh.mlmobile.ui.common.Loadable
import io.github.victor_von_pooh.mlmobile.ui.problems.ProblemsContent
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 問題のタブのうち, `ProblemsScreenshotTest` に無い 2 つの画面を, 明るい表示と暗い表示で撮影するテスト.
 *
 * - 段階の行を開いて詳細を出した画面 (DEVICE_CHECK の 4 章で外した手順 24 の暗い表示)
 * - つながらないときの最後に読めた一覧と帯 (同 13 章で外した手順 10 の暗い表示)
 *
 * 撮影の条件と画像の置き場は `ProblemsScreenshotTest` と同じ. データは `ProblemsScreenTest` と同じダミーの問題を渡す.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "ja-w411dp-h891dp-port-notnight-xxhdpi")
class ProblemsStatesScreenshotTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val churn = Problem(
        id = "a1b2c3d4e5f6",
        name = "解約の引き止め",
        progress = mapOf(
            "problem" to StageProgress("done", "学習のプロジェクトを書き出しました"),
            "data" to StageProgress("stale", "データセットを書き出した後に問題の答えが変わりました"),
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

    private fun capture(name: String, darkTheme: Boolean, state: Loadable<List<Problem>>, openStage: String? = null) =
        Screenshots.capture(
            composeRule, name, darkTheme,
            beforeCapture = {
                // 押せる行は中の文を 1 つにまとめるので, 段階の名前を含む押せる物で探す
                if (openStage != null) {
                    composeRule.onAllNodes(hasText(openStage, substring = true) and hasClickAction())[0].performClick()
                }
            },
        ) {
            ProblemsContent(state = state, selectedId = churn.id, onRefresh = {}, onSelect = {}, onOpenConnect = {})
        }

    private val live = Loadable(value = listOf(churn, shapes))
    private val snapshot = Loadable(
        problem = ApiProblem.Unreachable,
        snapshot = Snapshot(listOf(churn, shapes), "2026-11-30T21:05:00"),
    )

    @Test
    fun stageDetailLight() = capture("problems_stage_detail_light", darkTheme = false, state = live, openStage = "データの分析")

    @Test
    fun stageDetailDark() = capture("problems_stage_detail_dark", darkTheme = true, state = live, openStage = "データの分析")

    @Test
    fun snapshotLight() = capture("problems_snapshot_light", darkTheme = false, state = snapshot)

    @Test
    fun snapshotDark() = capture("problems_snapshot_dark", darkTheme = true, state = snapshot)
}
