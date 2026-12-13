package io.github.victor_von_pooh.mlmobile.ui.training

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.victor_von_pooh.mlmobile.data.Curve
import io.github.victor_von_pooh.mlmobile.data.CurveSeries
import io.github.victor_von_pooh.mlmobile.ui.common.LocalOnceHints
import io.github.victor_von_pooh.mlmobile.ui.common.OnceHints
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** loss の曲線の操作の説明を, 初めてのときだけ出すことのテスト. 見たかの記録はメモリの上に置く. */
@RunWith(AndroidJUnit4::class)
class CurveHintTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val hint = "ピンチで拡大、ドラッグで移動、タップで値を表示します。"

    /** エポック 1 から 21 まで (拡大のボタンが出る長さ). */
    private val curve = Curve(
        series = listOf(CurveSeries("train/loss", (1..21).map { listOf(it.toDouble(), 1.0 / it) })),
    )

    /** 見た説明のキー. 端末の保存の代わり. */
    private val seen = MutableStateFlow(emptySet<String>())

    private val hints = OnceHints(seen) { key -> seen.update { it + key } }

    /** 曲線を「開く」「閉じる」のボタンで出し入れできる画面を表示する (学習のタブで曲線を開き直すのと同じ). */
    private fun show() {
        composeRule.setContent {
            var open by remember { mutableStateOf(true) }
            MLMobileTheme {
                CompositionLocalProvider(LocalOnceHints provides hints) {
                    Column {
                        Button(onClick = { open = !open }) { Text(if (open) "閉じる曲線" else "開く曲線") }
                        if (open) CurveChart(curve)
                    }
                }
            }
        }
    }

    @Test
    fun showsHintUntilCurveIsOperatedOnce() {
        show()
        composeRule.onNodeWithText(hint).assertIsDisplayed()

        // 操作しても, 開いている間は説明を消さない (下の部品が動かないように)
        composeRule.onNodeWithText("拡大する").performClick()
        composeRule.waitForIdle()
        assertEquals(setOf(OnceHints.CURVE_TOUCH), seen.value)
        composeRule.onNodeWithText(hint).assertIsDisplayed()

        // 開き直すと出さない
        composeRule.onNodeWithText("閉じる曲線").performClick()
        composeRule.onNodeWithText("開く曲線").performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText(hint).assertCountEquals(0)
        // 説明を出さないときも, 拡大のボタンは使える
        composeRule.onNodeWithText("拡大する").assertIsDisplayed()
    }

    @Test
    fun keepsShowingHintWhenCurveIsOnlyOpened() {
        show()
        composeRule.onNodeWithText(hint).assertIsDisplayed()

        // 開いただけで操作していなければ, 開き直しても出す
        composeRule.onNodeWithText("閉じる曲線").performClick()
        composeRule.onNodeWithText("開く曲線").performClick()
        composeRule.onNodeWithText(hint).assertIsDisplayed()
        assertEquals(emptySet<String>(), seen.value)
    }

    @Test
    fun doesNotShowTouchHintSeenBefore() {
        seen.value = setOf(OnceHints.CURVE_TOUCH)
        show()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText(hint).assertCountEquals(0)
    }
}
