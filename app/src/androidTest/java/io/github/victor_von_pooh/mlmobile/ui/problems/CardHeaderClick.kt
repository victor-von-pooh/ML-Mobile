package io.github.victor_von_pooh.mlmobile.ui.problems

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.click
import androidx.compose.ui.test.performTouchInput

/**
 * 問題の札の上の余白を押して, 問題を選ぶ.
 *
 * 札の真ん中を押すと, 段階の行 (押すと詳細が開く) に当たって問題が選ばれない.
 * そこで, どの段階の行にも当たらない, 札の上の余白の真ん中 ([CARD_PADDING] の半分の高さ) を押す.
 */
internal fun SemanticsNodeInteraction.clickCardHeader(): SemanticsNodeInteraction =
    performTouchInput { click(Offset(centerX, (CARD_PADDING / 2).toPx())) }
