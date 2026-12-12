package io.github.victor_von_pooh.mlmobile.ui.problems

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.victor_von_pooh.mlmobile.data.Problem
import io.github.victor_von_pooh.mlmobile.data.StageProgress
import io.github.victor_von_pooh.mlmobile.ui.common.Loadable
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Pixel 8 の縦向きで, 問題の一覧に 2 件の問題が 1 画面に収まることを確認する.
 *
 * 一覧が使える高さは, 画面の高さ (891dp) から上の帯 (64dp) と下のタブの帯 (80dp) を引いた 747dp.
 * 2 件目のカードの段階の帯と, 最後の段階の行 (推論) が, その高さの中にあることを見る.
 * 問題は, 段階の理由の文が付いた行を含む 2 件 (写真のテストと同じ形) にする.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "ja-w411dp-h891dp-port-notnight-xxhdpi")
class ProblemsFitTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val churn = Problem(
        id = "a1b2c3d4e5f6",
        name = "解約の引き止め",
        progress = mapOf(
            "problem" to StageProgress("done", "学習のプロジェクトを書き出しました"),
            "data" to StageProgress("stale", "問題の答えが変わりました"),
            "model" to StageProgress("none"),
            "train" to StageProgress("none"),
            "infer" to StageProgress("none"),
        ),
    )
    private val shapes = Problem(
        id = "0123456789ab",
        name = "図形の写真の仕分け",
        progress = mapOf(
            "problem" to StageProgress("done", "学習のプロジェクトを書き出しました"),
            "data" to StageProgress("done", "データを確認しました"),
            "model" to StageProgress("blocked", "データの分析が済んでいません"),
            "train" to StageProgress("none"),
            "infer" to StageProgress("none"),
        ),
    )

    @Test
    fun twoProblemsFitOneScreen() {
        composeRule.setContent {
            MLMobileTheme {
                Box(Modifier.fillMaxWidth().height(LIST_HEIGHT)) {
                    ProblemsContent(
                        state = Loadable(value = listOf(churn, shapes)),
                        selectedId = churn.id,
                        onRefresh = {}, onSelect = {}, onOpenConnect = {},
                    )
                }
            }
        }
        val strips = composeRule.onAllNodesWithTag(STAGE_STRIP_TAG, useUnmergedTree = true)
        assertEquals(2, strips.fetchSemanticsNodes().size)
        val second = strips[1].getUnclippedBoundsInRoot()
        assertTrue("2 件目の段階の帯が 1 画面に入らない: ${second.bottom}", second.bottom <= LIST_HEIGHT)
        // 最後の段階の行 (推論) は, 各カードの 5 行目. 2 件目のカードの推論の行の下端が 1 画面に入る
        val lastRow = composeRule.onAllNodesWithTag(STAGE_ROW_TAG, useUnmergedTree = true)[9].getUnclippedBoundsInRoot()
        assertTrue("2 件目の最後の段階の行が 1 画面に入らない: ${lastRow.bottom}", lastRow.bottom <= LIST_HEIGHT)
    }

    private companion object {
        val LIST_HEIGHT = 747.dp
    }
}
