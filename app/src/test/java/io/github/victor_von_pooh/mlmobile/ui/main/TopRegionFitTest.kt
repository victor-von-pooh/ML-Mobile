package io.github.victor_von_pooh.mlmobile.ui.main

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.victor_von_pooh.mlmobile.data.Brief
import io.github.victor_von_pooh.mlmobile.data.BundleKind
import io.github.victor_von_pooh.mlmobile.data.InferenceResult
import io.github.victor_von_pooh.mlmobile.data.PhotoBundle
import io.github.victor_von_pooh.mlmobile.data.Problem
import io.github.victor_von_pooh.mlmobile.data.StageProgress
import io.github.victor_von_pooh.mlmobile.data.VerdictLevel
import io.github.victor_von_pooh.mlmobile.ui.common.Loadable
import io.github.victor_von_pooh.mlmobile.ui.photo.PHOTO_BUNDLE_BAR_TAG
import io.github.victor_von_pooh.mlmobile.ui.photo.PhotoContent
import io.github.victor_von_pooh.mlmobile.ui.photo.PhotoSend
import io.github.victor_von_pooh.mlmobile.ui.problems.ProblemsContent
import io.github.victor_von_pooh.mlmobile.ui.problems.STAGE_STRIP_TAG
import io.github.victor_von_pooh.mlmobile.ui.results.FILTER_BAR_TAG
import io.github.victor_von_pooh.mlmobile.ui.results.ResultsContent
import io.github.victor_von_pooh.mlmobile.ui.results.ResultsFilter
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme
import io.github.victor_von_pooh.mlmobile.ui.training.StopState
import io.github.victor_von_pooh.mlmobile.ui.training.TrainingContent
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Pixel 8 の縦向き (高さ 891dp) で, 各タブの上の帯が画面の高さの 4 分の 1 を超えないことを確認する.
 *
 * 上の帯は, アプリの帯 (64dp) と, タブの頭に置く題, 説明, 絞り込みなどの操作を合わせたもの (docs/DESIGN.md の「ボタンの強さと上の帯」).
 * タブの中身は上の帯の下から始まるので, タブの頭の下端が 891 / 4 - 64 dp の中にあることを見る.
 * 帯が一番高くなる形 (絞り込みを選んで件数の文が出ている, 推論パッケージが 2 つあるなど) で測る.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "ja-w411dp-h891dp-port-notnight-xxhdpi")
class TopRegionFitTest {
    @get:Rule
    val composeRule = createComposeRule()

    private fun show(content: @Composable () -> Unit) {
        composeRule.setContent {
            MLMobileTheme {
                Box(Modifier.fillMaxWidth().height(CONTENT_HEIGHT)) { content() }
            }
        }
    }

    private fun assertFits(what: String, bottom: Dp) {
        assertTrue("$what のタブの頭の下端 ($bottom) が, 上の帯の残り ($HEAD_LIMIT) を超えています", bottom <= HEAD_LIMIT)
    }

    @Test
    fun problemsTab() {
        // 問題のタブは頭に何も置かず, 1 件目のカードの段階の帯が上の帯の中から始まる
        val problem = Problem(
            id = "a1b2c3d4e5f6",
            name = "解約の引き止め",
            progress = mapOf("problem" to StageProgress("done", "学習のプロジェクトを書き出しました")),
        )
        show {
            ProblemsContent(
                state = Loadable(value = listOf(problem)),
                selectedId = problem.id,
                onRefresh = {}, onSelect = {}, onOpenConnect = {},
            )
        }
        val strip = composeRule.onAllNodesWithTag(STAGE_STRIP_TAG, useUnmergedTree = true)[0].getUnclippedBoundsInRoot()
        assertFits("問題", strip.top)
    }

    @Test
    fun trainingTab() {
        show {
            TrainingContent(
                state = Loadable(value = emptyList(), loadedAtMs = 0L), problemName = "解約の引き止め", selectedJob = null,
                curve = Loadable(), stop = StopState(),
                onRefresh = {}, onRefreshCurve = {}, onSelect = {}, onStop = {},
                onDismissStopProblem = {}, onOpenConnect = {},
            )
        }
        assertFits("学習", composeRule.onNodeWithText("問題: 解約の引き止め").getUnclippedBoundsInRoot().bottom)
    }

    @Test
    fun resultsTabWithFilterSelected() {
        fun result(id: String, kind: String, level: String) = InferenceResult(
            id = id, bundle = "解約の予測", kind = kind, createdAt = "2026-12-01T09:30:00",
            brief = Brief(decided = "決めたこと", verdict = "reliable", reason = "当てになります", next = "次にすること"),
            experimentVerdictJson = buildJsonObject {
                put("level", level)
                put("reason", "理由")
            },
        )
        val results = listOf(result("a", "image", "bad"), result("b", "image", "good"), result("c", "ready", "unclear"))
        show {
            ResultsContent(
                state = Loadable(value = results), problemName = "解約の引き止め",
                onRefresh = {}, onOpenConnect = {},
                // 選んだ条件のチップと, 件数の文が出る形
                filter = ResultsFilter(levels = setOf(VerdictLevel.Bad, VerdictLevel.Good), kinds = setOf(BundleKind.Image)),
            )
        }
        assertFits("結果", composeRule.onNodeWithTag(FILTER_BAR_TAG).getUnclippedBoundsInRoot().bottom)
    }

    @Test
    fun photoTabWithTwoBundles() {
        show {
            PhotoContent(
                bundles = Loadable(value = listOf(PhotoBundle("b1", "図形の分類", "image"), PhotoBundle("b2", "既製の分類", "ready"))),
                selectedBundle = "b1",
                send = PhotoSend.Idle,
                problemName = "図形の仕分け",
                onRefresh = {}, onOpenConnect = {}, onSelectBundle = {}, onTakePhoto = {}, onPickPhoto = {}, onResend = {},
            )
        }
        // 推論パッケージは 1 行の帯にまとめ, 選択肢はシートに出す
        assertFits("写真", composeRule.onNodeWithTag(PHOTO_BUNDLE_BAR_TAG).getUnclippedBoundsInRoot().bottom)
    }

    private companion object {
        /** Pixel 8 の縦向きの画面の高さ. */
        val SCREEN_HEIGHT = 891.dp

        /** アプリの帯の高さ (`MainTopBarTest` が 1 行に収まることを確認している). */
        val APP_BAR_HEIGHT = 64.dp

        /** 下のタブの帯の高さ. */
        val NAV_BAR_HEIGHT = 80.dp

        /** タブの中身が使える高さ. */
        val CONTENT_HEIGHT = SCREEN_HEIGHT - APP_BAR_HEIGHT - NAV_BAR_HEIGHT

        /** タブの頭が使える高さ. 上の帯の全体を画面の高さの 4 分の 1 に収めるため, アプリの帯の分を引く. */
        val HEAD_LIMIT = SCREEN_HEIGHT / 4 - APP_BAR_HEIGHT
    }
}
