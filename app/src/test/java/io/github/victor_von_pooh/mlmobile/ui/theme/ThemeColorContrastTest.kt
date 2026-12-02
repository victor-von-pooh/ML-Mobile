package io.github.victor_von_pooh.mlmobile.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 設定のスイッチと絞り込みのチップの色の差のテスト. 明るい表示と暗い表示のそれぞれで確認する.
 * スイッチは, オンとオフが色で見分けられること. チップは, 選んだ状態と選ばない状態のどちらも文字が読めること.
 * 壁紙から作る色は端末ごとに違うので, Material 3 の既定の色で確認する. 無効のスイッチは, WCAG でコントラストの対象外.
 * 基準は, 文字でない部品に求められる 3 対 1.
 */
class ThemeColorContrastTest {
    private fun contrast(a: Color, b: Color): Double {
        val hi = maxOf(a.luminance(), b.luminance()).toDouble()
        val lo = minOf(a.luminance(), b.luminance()).toDouble()
        return (hi + 0.05) / (lo + 0.05)
    }

    private fun assertAtLeast3(name: String, a: Color, b: Color) {
        val ratio = contrast(a, b)
        assertTrue("$name のコントラストが 3 未満です: $ratio", ratio >= 3.0)
    }

    private fun checkSwitchColors(scheme: ColorScheme, mode: String) {
        // オン: 背景に対してトラックが見え, トラックに対してつまみが見える
        assertAtLeast3("$mode のオンのトラックと背景", scheme.primary, scheme.surface)
        assertAtLeast3("$mode のオンのつまみとトラック", scheme.onPrimary, scheme.primary)
        // オフ: トラックに対してつまみと枠が見える
        assertAtLeast3("$mode のオフのつまみとトラック", scheme.outline, scheme.surfaceContainerHighest)
        assertAtLeast3("$mode のオフの枠と背景", scheme.outline, scheme.surface)
    }

    @Test
    fun lightSwitchColorsAreDistinguishable() = checkSwitchColors(lightColorScheme(), "明るい表示")

    @Test
    fun darkSwitchColorsAreDistinguishable() = checkSwitchColors(darkColorScheme(), "暗い表示")

    @Test
    fun onAndOffTracksDifferInLightAndDark() {
        listOf(lightColorScheme() to "明るい表示", darkColorScheme() to "暗い表示").forEach { (scheme, mode) ->
            assertAtLeast3("$mode のオンとオフのトラック", scheme.primary, scheme.surfaceContainerHighest)
        }
    }

    @Test
    fun filterChipLabelsAreReadableWhenSelectedAndNot() {
        listOf(lightColorScheme() to "明るい表示", darkColorScheme() to "暗い表示").forEach { (scheme, mode) ->
            val selected = contrast(scheme.onSecondaryContainer, scheme.secondaryContainer)
            val unselected = contrast(scheme.onSurfaceVariant, scheme.surface)
            assertTrue("$mode の選んだチップの文字が 4.5 未満です: $selected", selected >= 4.5)
            assertTrue("$mode の選ばないチップの文字が 4.5 未満です: $unselected", unselected >= 4.5)
        }
    }
}
