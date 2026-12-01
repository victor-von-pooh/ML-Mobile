package io.github.victor_von_pooh.mlmobile.ui.problems

import android.app.Application
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.height
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.victor_von_pooh.mlmobile.data.Problem
import io.github.victor_von_pooh.mlmobile.data.StageProgress
import io.github.victor_von_pooh.mlmobile.ui.common.Loadable
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 狭い端末 (幅 360dp) で, 段階の行の段階名が途中で折り返されないことと,
 * 文字の倍率が [STAGE_ROW_STACK_MIN_FONT_SCALE] を超えたときに状態が段階名の下へ移ることを確認する.
 *
 * 画面の幅は Robolectric の `qualifiers` で固定する (エミュレータの幅は CI で変わるため).
 * 段階名が 1 行に収まることは, 1 行の段階名 (「推論」) と高さが同じことで確認する.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "ja-w360dp-h891dp-port-notnight-xxhdpi")
class StageRowWrapTest {
    @get:Rule
    val composeRule = createComposeRule()

    // 「モデルの作成・選定」の状態を最長の「前提が不足」にする
    private val problem = Problem(
        id = "a1b2c3d4e5f6",
        name = "解約の引き止め",
        progress = mapOf(
            "problem" to StageProgress("done"),
            "data" to StageProgress("done"),
            "model" to StageProgress("blocked"),
            "train" to StageProgress("none"),
            "infer" to StageProgress("none"),
        ),
    )

    private fun show(fontScale: Float) {
        RuntimeEnvironment.setFontScale(fontScale)
        composeRule.setContent {
            MLMobileTheme {
                ProblemsContent(
                    state = Loadable(value = listOf(problem)),
                    selectedId = problem.id,
                    onRefresh = {}, onSelect = {}, onOpenConnect = {},
                )
            }
        }
    }

    private fun check(fontScale: Float, stacked: Boolean) {
        show(fontScale)
        val name = composeRule.onNodeWithText("モデルの作成・選定", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val oneLine = composeRule.onNodeWithText("推論", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val state = composeRule.onNodeWithText("前提が不足", useUnmergedTree = true).getUnclippedBoundsInRoot()
        // dp の誤差 (0.0001 ほど) を吸収する. 折り返せば 1 行分 (20dp 以上) 変わる
        assertEquals("倍率 $fontScale で段階名が折り返された", oneLine.height.value, name.height.value, 0.5f)
        if (stacked) {
            assertNotEquals("倍率 $fontScale で状態が段階名の下に表示されない", name.top, state.top)
        } else {
            assertEquals("倍率 $fontScale で状態が段階名と横に並ばない", name.top, state.top)
        }
    }

    @Test
    fun standard() = check(1f, stacked = false)

    @Test
    fun atThreshold() = check(STAGE_ROW_STACK_MIN_FONT_SCALE, stacked = false)

    @Test
    fun justOverThreshold() = check(STAGE_ROW_STACK_MIN_FONT_SCALE + 0.01f, stacked = true)

    @Test
    fun scale1_3() = check(1.3f, stacked = true)

    @Test
    fun largest() = check(2f, stacked = true)
}
