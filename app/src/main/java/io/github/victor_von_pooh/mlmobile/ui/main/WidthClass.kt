package io.github.victor_von_pooh.mlmobile.ui.main

import androidx.compose.runtime.Composable
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.window.core.layout.WindowSizeClass

/**
 * 画面の幅の区分. 縦の電話 (600dp 未満) は [Compact], 小さなタブレットや縦向きの折りたたみ (600dp 以上 840dp 未満) は [Medium],
 * 横向きの電話 (Pixel 8 で約 915dp), 大きなタブレット, 開いた折りたたみ (840dp 以上) は [Expanded].
 *
 * Android の決めた区分をそのまま使う.
 * 端末の種類でなく幅で分けるのは, 横向きや分割画面で同じ端末の幅が変わるため.
 * 高さの低い横向きの電話 (360dp から 411dp) でも幅の区分の作りのままにし, 帯と各列を縦にスクロールできるようにして収める.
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
