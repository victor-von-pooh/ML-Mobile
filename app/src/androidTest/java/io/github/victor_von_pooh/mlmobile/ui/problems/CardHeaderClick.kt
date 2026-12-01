package io.github.victor_von_pooh.mlmobile.ui.problems

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.click
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp

/**
 * 問題の札の上の余白を押して, 問題を選ぶ.
 *
 * 札の真ん中を押すと, 段階の行 (押すと詳細が開く) に当たって問題が選ばれないので, どの段階の行にも当たらない上の余白を押す.
 */
internal fun SemanticsNodeInteraction.clickCardHeader(): SemanticsNodeInteraction =
    performTouchInput { click(Offset(centerX, 8.dp.toPx())) }
