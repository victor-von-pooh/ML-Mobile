package io.github.victor_von_pooh.mlmobile.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * アプリの見た目 (Material 3 の色と文字).
 *
 * 色は ML-Studio のロゴの青 (#2a78d6) を元にした決まった配色を使い, 端末の暗い表示の設定に合わせて明るい色と暗い色を切り替える.
 * 端末の壁紙から作る色 (dynamic color) は使わない. 壁紙で色が変わると, ML-Studio と同じアプリの仲間に見えなくなるため.
 */
@Composable
fun MLMobileTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(colorScheme = appColorScheme(darkTheme), content = content)
}

/**
 * [MLMobileTheme] とホーム画面のウィジェットが使う配色を選ぶ. 画面を描かずにテストできるよう切り出している.
 */
internal fun appColorScheme(darkTheme: Boolean): ColorScheme = if (darkTheme) DarkColors else LightColors

// 配色は Material Color Utilities で作った. 元の色は青 #2a78d6 で, 役割ごとの明るさは Material 3 の標準 (tonal spot) の決まりに従う.
// primary は元の色の鮮やかさを保ち, ML-Studio の青に近づける. tertiary は ML-Studio のグラフの 2 番目の系列のオレンジ (#eb6834) から作る.
// tertiary は loss の曲線の 2 本目の線に使うので, primary の青と見分けやすい色にするため

private val LightColors = lightColorScheme(
    primary = Color(0xFF005EB4),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD5E3FF),
    onPrimaryContainer = Color(0xFF00468A),
    inversePrimary = Color(0xFFA8C8FF),
    secondary = Color(0xFF495F84),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFD5E3FF),
    onSecondaryContainer = Color(0xFF31476B),
    tertiary = Color(0xFFA83902),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFDBCF),
    onTertiaryContainer = Color(0xFF812900),
    background = Color(0xFFF9F9FF),
    onBackground = Color(0xFF191C22),
    surface = Color(0xFFF9F9FF),
    onSurface = Color(0xFF191C22),
    surfaceVariant = Color(0xFFDDE2F1),
    onSurfaceVariant = Color(0xFF414752),
    surfaceTint = Color(0xFF005EB4),
    inverseSurface = Color(0xFF2E3037),
    inverseOnSurface = Color(0xFFEFF0F9),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF93000A),
    outline = Color(0xFF727784),
    outlineVariant = Color(0xFFC1C6D4),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFFF9F9FF),
    surfaceContainer = Color(0xFFECEDF6),
    surfaceContainerHigh = Color(0xFFE6E8F0),
    surfaceContainerHighest = Color(0xFFE1E2EA),
    surfaceContainerLow = Color(0xFFF2F3FC),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceDim = Color(0xFFD8DAE2),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFA8C8FF),
    onPrimary = Color(0xFF003062),
    primaryContainer = Color(0xFF00468A),
    onPrimaryContainer = Color(0xFFD5E3FF),
    inversePrimary = Color(0xFF005EB4),
    secondary = Color(0xFFB0C7F2),
    onSecondary = Color(0xFF183153),
    secondaryContainer = Color(0xFF31476B),
    onSecondaryContainer = Color(0xFFD5E3FF),
    tertiary = Color(0xFFFFB59B),
    onTertiary = Color(0xFF5B1A00),
    tertiaryContainer = Color(0xFF812900),
    onTertiaryContainer = Color(0xFFFFDBCF),
    background = Color(0xFF101319),
    onBackground = Color(0xFFE1E2EA),
    surface = Color(0xFF101319),
    onSurface = Color(0xFFE1E2EA),
    surfaceVariant = Color(0xFF414752),
    onSurfaceVariant = Color(0xFFC1C6D4),
    surfaceTint = Color(0xFFA8C8FF),
    inverseSurface = Color(0xFFE1E2EA),
    inverseOnSurface = Color(0xFF2E3037),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    outline = Color(0xFF8B919E),
    outlineVariant = Color(0xFF414752),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFF363940),
    surfaceContainer = Color(0xFF1D2026),
    surfaceContainerHigh = Color(0xFF272A30),
    surfaceContainerHighest = Color(0xFF32353B),
    surfaceContainerLow = Color(0xFF191C22),
    surfaceContainerLowest = Color(0xFF0B0E14),
    surfaceDim = Color(0xFF101319),
)
