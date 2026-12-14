package io.github.victor_von_pooh.mlmobile.ui.common

import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.github.victor_von_pooh.mlmobile.ui.theme.LocalNextButtonColors

/**
 * 次に押すボタン (緑の塗り). 1 つの画面に 1 つだけ置く.
 *
 * ML-Studio の次に押すボタン (`Button` の variant `primary`) と同じ緑にする. スマホでも, 文字を読まずに次に押すボタンを見つけられるようにするため.
 * ML-Studio を使う人は, PC で「緑の塗りは次に押すボタン」と覚えている.
 * 色はテーマの `primary` (青) を変えずに, このボタンにだけ渡す. テーマの `primary` を緑にすると,
 * スイッチやチップなど他の部品まで緑になるため. 押せないときの色は `Button` の既定 (薄い灰) のままにする.
 * 色は `MLMobileTheme` が渡す [LocalNextButtonColors] から取る (テーマの明暗に合わせて切り替わる).
 */
@Composable
fun PrimaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    val colors = LocalNextButtonColors.current
    Button(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        colors = ButtonDefaults.buttonColors(
            containerColor = colors.container,
            contentColor = colors.content,
        ),
        content = content,
    )
}
