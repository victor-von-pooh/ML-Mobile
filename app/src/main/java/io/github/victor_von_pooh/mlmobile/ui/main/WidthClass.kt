package io.github.victor_von_pooh.mlmobile.ui.main

import androidx.compose.runtime.Composable
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.window.core.layout.WindowSizeClass

/**
 * 画面の幅の区分. 縦の電話は [Compact], 横向きの電話や小さなタブレットは [Medium], 大きなタブレットや開いた折りたたみは [Expanded].
 *
 * Android の決めた区分 (幅が 600dp 未満, 840dp 未満, それ以上) をそのまま使う.
 * 端末の種類でなく幅で分けるのは, 横向きや分割画面で同じ端末の幅が変わるため.
 */
enum class WidthClass {
    Compact,
    Medium,
    Expanded,
    ;

    /** 下の帯でなく, 左端の縦の帯 (NavigationRail) でタブを切り替える幅か. */
    val usesRail: Boolean get() = this != Compact

    /** 結果などを左右 2 列に並べる幅か. */
    val isExpanded: Boolean get() = this == Expanded
}

/** 今の画面の幅の区分. 回転や折りたたみの開閉で幅が変わると新しい値になり, 画面を描き直す. */
@Composable
fun currentWidthClass(): WidthClass {
    val sizeClass = currentWindowAdaptiveInfo().windowSizeClass
    return when {
        sizeClass.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_EXPANDED_LOWER_BOUND) -> WidthClass.Expanded
        sizeClass.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND) -> WidthClass.Medium
        else -> WidthClass.Compact
    }
}
