package io.github.victor_von_pooh.mlmobile.ui.problems

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.click
import androidx.compose.ui.test.performTouchInput

/**
 * 問題のカードの上の余白をタップして, 問題を選ぶ.
 *
 * カードの真ん中をタップすると, 段階の行 (タップすると詳細が開く) に当たって問題が選ばれない.
 * そこで, どの段階の行にも当たらない, カードの上の余白の真ん中 ([CARD_PADDING] の半分の高さ) をタップする.
 */
internal fun SemanticsNodeInteraction.clickCardHeader(): SemanticsNodeInteraction =
    performTouchInput { click(Offset(centerX, (CARD_PADDING / 2).toPx())) }
