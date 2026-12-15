package io.github.victor_von_pooh.mlmobile.ui.theme

import android.app.Application
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.victor_von_pooh.mlmobile.R
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * 設定のスイッチと絞り込みのチップの色のコントラストのテスト. 明るい表示と暗い表示のそれぞれで確認する.
 * スイッチは, オンとオフの部品どうしの比が 3 対 1 以上 (文字でない部品の基準). 無効のスイッチは WCAG の対象外.
 * チップは, 選んだチップと選ばないチップのどちらも, 文字と背景の比が 4.5 対 1 以上 (文字の基準).
 * 選んだチップと選ばないチップの背景の差は確認しない. 選んだチップはチェックのアイコンでも見分ける.
 * 状態の印と文字の緑, 黄, 赤 (`colors.xml` と `values-night/colors.xml`) は背景の上で, 黄と灰の印は行の背景 (薄い黄と薄い灰) の上で確認する.
 * 次に押すボタンの緑は, 文字と地の比と, 画面の背景との比を確認する.
 * 配色は `appColorScheme` から取る. アプリは端末の壁紙から作る色 (dynamic color) を使わないので, 実機の色もこのテストで確認できる.
 * 色のリソースを明るい表示と暗い表示で読み分けるため, Robolectric で動かす.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = Application::class, qualifiers = "notnight")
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
    fun lightSwitchColorsAreDistinguishable() = checkSwitchColors(appColorScheme(darkTheme = false), "明るい表示")

    @Test
    fun darkSwitchColorsAreDistinguishable() = checkSwitchColors(appColorScheme(darkTheme = true), "暗い表示")

    @Test
    fun onAndOffTracksDifferInLightAndDark() {
        listOf(appColorScheme(darkTheme = false) to "明るい表示", appColorScheme(darkTheme = true) to "暗い表示").forEach { (scheme, mode) ->
            assertAtLeast3("$mode のオンとオフのトラック", scheme.primary, scheme.surfaceContainerHighest)
        }
    }

    @Test
    fun filterChipLabelsAreReadableWhenSelectedAndNot() {
        listOf(appColorScheme(darkTheme = false) to "明るい表示", appColorScheme(darkTheme = true) to "暗い表示").forEach { (scheme, mode) ->
            val selected = contrast(scheme.onSecondaryContainer, scheme.secondaryContainer)
            val unselected = contrast(scheme.onSurfaceVariant, scheme.surface)
            assertTrue("$mode の選んだチップの文字が 4.5 未満です: $selected", selected >= 4.5)
            assertTrue("$mode の選ばないチップの文字が 4.5 未満です: $unselected", unselected >= 4.5)
        }
    }

    /** 色のリソース [id] を, 明るい表示か暗い表示 ([night]) の値で読む. */
    private fun colorOf(id: Int, night: Boolean): Color {
        RuntimeEnvironment.setQualifiers(if (night) "+night" else "+notnight")
        return Color(RuntimeEnvironment.getApplication().getColor(id))
    }

    private fun checkStatusColors(night: Boolean) {
        val mode = if (night) "暗い表示" else "明るい表示"
        val scheme = appColorScheme(darkTheme = night)
        val good = colorOf(R.color.verdict_good, night)
        val caution = colorOf(R.color.verdict_unclear, night)
        val alert = colorOf(R.color.verdict_bad, night)
        val cautionRow = colorOf(R.color.status_row_caution, night)
        val neutralRow = colorOf(R.color.status_row_neutral, night)
        // 状態のチップは文字も状態の色にするので, 背景に対して文字の基準 (4.5 対 1) を満たす
        listOf("緑" to good, "黄" to caution, "赤" to alert, "主色" to scheme.primary, "灰" to scheme.onSurfaceVariant).forEach { (name, color) ->
            val ratio = contrast(color, scheme.surface)
            assertTrue("$mode の $name の文字と背景のコントラストが 4.5 未満です: $ratio", ratio >= 4.5)
        }
        // 行の背景の上でも, 印 (文字でない部品の基準 3 対 1) と文字 (4.5 対 1) が見える
        assertAtLeast3("$mode の黄の印と薄い黄の行", caution, cautionRow)
        assertAtLeast3("$mode の灰の印と薄い灰の行", scheme.onSurfaceVariant, neutralRow)
        listOf("薄い黄" to cautionRow, "薄い灰" to neutralRow).forEach { (name, row) ->
            val ratio = contrast(scheme.onSurface, row)
            assertTrue("$mode の $name の行の文字のコントラストが 4.5 未満です: $ratio", ratio >= 4.5)
        }
    }

    @Test
    fun lightStatusColorsAreReadable() = checkStatusColors(night = false)

    @Test
    fun darkStatusColorsAreReadable() = checkStatusColors(night = true)

    @Test
    fun readsNightValuesInDarkTheme() {
        // 暗い表示のテストが values-night の値を読めていることを確認する (読めないと明るい表示の値を 2 度確認してしまうため)
        assertTrue(colorOf(R.color.verdict_unclear, night = true) != colorOf(R.color.verdict_unclear, night = false))
        assertTrue(colorOf(R.color.status_row_neutral, night = true) != colorOf(R.color.status_row_neutral, night = false))
    }

    /**
     * 取り消せない操作のボタン (`DangerOutlinedButton`) の赤 (`colorScheme.error`) が, 置く場所の背景で見えるか.
     * 枠は 3 対 1 以上, 文字は 4.5 対 1 以上. 背景は画面 (`surface`) とカード (`surfaceContainerHighest`. 学習のジョブのカード) の 2 つ.
     */
    private fun checkDangerColors(scheme: ColorScheme, mode: String) {
        listOf("画面" to scheme.surface, "カード" to scheme.surfaceContainerHighest).forEach { (place, background) ->
            assertAtLeast3("$mode の$place の赤の枠", scheme.error, background)
            val ratio = contrast(scheme.error, background)
            assertTrue("$mode の$place の赤の文字のコントラストが 4.5 未満です: $ratio", ratio >= 4.5)
        }
    }

    @Test
    fun lightDangerButtonIsVisible() = checkDangerColors(appColorScheme(darkTheme = false), "明るい表示")

    @Test
    fun darkDangerButtonIsVisible() = checkDangerColors(appColorScheme(darkTheme = true), "暗い表示")

    /**
     * 次に押すボタン (`PrimaryButton`) の緑と文字 (`nextButtonColors`).
     * 文字は地に対して 4.5 対 1 以上. 緑の地は画面 (`surface`) に対して 3 対 1 以上 (文字でない部品の基準).
     */
    private fun checkNextButtonColors(night: Boolean) {
        val mode = if (night) "暗い表示" else "明るい表示"
        val scheme = appColorScheme(darkTheme = night)
        val colors = nextButtonColors(darkTheme = night)
        val text = contrast(colors.content, colors.container)
        assertTrue("$mode の次に押すボタンの文字のコントラストが 4.5 未満です: $text", text >= 4.5)
        assertAtLeast3("$mode の次に押すボタンの緑と画面", colors.container, scheme.surface)
    }

    @Test
    fun lightNextButtonIsReadable() = checkNextButtonColors(night = false)

    @Test
    fun darkNextButtonIsReadable() = checkNextButtonColors(night = true)
}
