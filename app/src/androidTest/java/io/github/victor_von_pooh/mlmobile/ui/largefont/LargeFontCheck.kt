package io.github.victor_von_pooh.mlmobile.ui.largefont

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.fail

/** 端末の文字の大きさを最大 (fontScale 2.0) にした状態で [content] を描く. 画面の密度 (dp と px の比) は今の端末のまま. */
@Composable
fun LargeFont(content: @Composable () -> Unit) {
    val base = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale = LARGE_FONT_SCALE), content = content)
}

const val LARGE_FONT_SCALE = 2f

/** 押せる物の高さの下限 (dp). docs/DESIGN.md の読み上げと大きさの決まりと同じ値. */
private const val MIN_TOUCH_DP = 48

private val hasTextLayout = SemanticsMatcher("文の配置を持つ") { it.config.contains(SemanticsActions.GetTextLayoutResult) }

/**
 * 今描いている画面が, 大きな文字で崩れていないかを調べる. 次のどれかがあれば, 全ての場所をまとめて失敗として報告する.
 * - 文が切れている. 行数を決めて省略した文 (`maxLines` を指定した文) は対象にしない (全文は読み上げが伝える).
 * - 文が画面の横にはみ出している.
 * - 2 つの文が重なっている.
 * - 押せる物の高さが 48dp 未満.
 */
fun ComposeContentTestRule.assertFitsLargeFont() {
    waitForIdle()
    val failures = mutableListOf<String>()
    val screenWidth = InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics.widthPixels

    val textNodes = onAllNodes(hasTextLayout, useUnmergedTree = true).fetchSemanticsNodes()
    val laidOut = mutableListOf<Pair<SemanticsNode, Rect>>()
    for (node in textNodes) {
        val results = mutableListOf<TextLayoutResult>()
        runOnUiThread { node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results) }
        val result = results.firstOrNull() ?: continue
        val label = node.describe()
        // 大きさの無い文 (空の文) は調べない
        if (node.size.width == 0 || node.size.height == 0) continue
        // 高さが足りず文が切れているか, 1 行が (折り返せない長い語で) 文の幅を超えているか.
        // hasVisualOverflow は使わない (文の幅が配置の幅より小さいだけで真になるため)
        val tooWide = (0 until result.lineCount).any { result.getLineRight(it) > result.multiParagraph.width + 1f }
        if ((result.didOverflowHeight || tooWide) && result.layoutInput.maxLines == Int.MAX_VALUE) failures += "文が切れている: $label"
        // 画面の外へ流す余白 (スクロールで隠れた分) は縦だけなので, 横の位置は切られていない値を使う
        val left = node.positionInRoot.x
        val right = left + node.size.width
        if (left < -1f || right > screenWidth + 1f) failures += "横にはみ出している: $label"
        // 流れる列の外へ隠れている文 (一部だけ見えている文も) は, 重なりを調べない
        val visible = node.boundsInRoot
        if (visible.width >= node.size.width - 1f && visible.height >= node.size.height - 1f) {
            laidOut += node to Rect(left, node.positionInRoot.y, right, node.positionInRoot.y + node.size.height)
        }
    }
    for (i in laidOut.indices) for (j in i + 1 until laidOut.size) {
        val a = laidOut[i].second
        val b = laidOut[j].second
        // 別の窓 (確認の窓や詳細の窓) の文とは, 座標が別なので比べない
        if (laidOut[i].first.root !== laidOut[j].first.root) continue
        val overlap = a.intersect(b)
        if (overlap.width <= 1f || overlap.height <= 1f) continue
        val smaller = minOf(a.width * a.height, b.width * b.height)
        if (overlap.width * overlap.height > smaller * 0.25f) {
            failures += "文が重なっている: ${laidOut[i].first.describe()} と ${laidOut[j].first.describe()}"
        }
    }

    // 押せる物は 1 つずつ画面に出してから高さを見る (流れる列の外にある物の押せる範囲は, 切られた値になるため)
    val clickableCount = onAllNodes(hasClickAction()).fetchSemanticsNodes().size
    for (index in 0 until clickableCount) {
        val target = onAllNodes(hasClickAction())[index]
        try {
            target.performScrollTo()
        } catch (_: Throwable) {
            // 流れる列の中に無い物は, そのままの位置で調べる
        }
        val node = try {
            target.fetchSemanticsNode()
        } catch (_: Throwable) {
            continue
        }
        val minPx = MIN_TOUCH_DP * node.layoutInfo.density.density
        if (node.touchBoundsInRoot.height < minPx - 1f) {
            failures += "押せる高さが 48dp 未満 (${node.touchBoundsInRoot.height / node.layoutInfo.density.density}dp): ${node.describe()}"
        }
    }

    if (failures.isNotEmpty()) fail("fontScale 2.0 で崩れている所:\n" + failures.distinct().joinToString("\n"))
}

private fun SemanticsNode.describe(): String {
    val text = config.getOrNull(SemanticsProperties.Text)?.joinToString(" / ") { it.text }
    val description = config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" / ")
    return "「${text ?: description ?: "(名前なし)"}」"
}
