package io.github.victor_von_pooh.mlmobile.ui.theme

import android.content.Context
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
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
    val colorScheme = appColorScheme(darkTheme, dynamicColor, LocalContext.current)
    MaterialTheme(colorScheme = colorScheme, content = content)
}

/**
 * [MLMobileTheme] が使う配色を選ぶ. 配色の分岐を, 画面を描かずにテストできるよう切り出している.
 *
 * @param context dynamic color の配色を作るときだけ使う. [dynamicColor] が false なら null でよい
 */
internal fun appColorScheme(darkTheme: Boolean, dynamicColor: Boolean, context: Context? = null): ColorScheme {
    val dynamic = dynamicColor && context != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    return when {
        dynamic && darkTheme -> dynamicDarkColorScheme(context!!)
        dynamic -> dynamicLightColorScheme(context!!)
        darkTheme -> darkColorScheme()
        else -> lightColorScheme()
    }
}
