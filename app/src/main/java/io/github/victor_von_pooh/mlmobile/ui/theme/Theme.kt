package io.github.victor_von_pooh.mlmobile.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

/**
 * アプリの見た目 (Material 3 の色と文字).
 *
 * Android 12 (API 31) 以上では端末の壁紙から作る色 (dynamic color) を使い, それより前は Material 3 の既定の色を使う.
 * 端末の暗い表示の設定に合わせて, 明るい色と暗い色を切り替える.
 * [dynamicColor] を false にすると, 端末の壁紙によらず Material 3 の既定の色を使う (スクリーンショットのテスト用).
 */
@Composable
fun MLMobileTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && darkTheme -> dynamicDarkColorScheme(context)
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> dynamicLightColorScheme(context)
        darkTheme -> darkColorScheme()
        else -> lightColorScheme()
    }
    MaterialTheme(colorScheme = colorScheme, content = content)
}
