package io.github.victor_von_pooh.mlmobile.ui.largefont

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import android.util.Log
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
import org.junit.Assert.fail

/**
 * 端末の文字の大きさを [scale] (既定は最大の fontScale 2.0) にした状態で [content] を描く.
 * 画面の密度 (dp と px の比) は今の端末のまま.
 */
@Composable
fun LargeFont(scale: Float = LARGE_FONT_SCALE, content: @Composable () -> Unit) {
    val base = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale = scale), content = content)
}

const val LARGE_FONT_SCALE = 2f

/** タップできる部品の高さの下限 (dp). docs/DESIGN.md の読み上げと大きさの決まりと同じ値. */
private const val MIN_TOUCH_DP = 48

private val hasTextLayout = SemanticsMatcher("テキストの配置結果を持つ") { it.config.contains(SemanticsActions.GetTextLayoutResult) }

/** 調べた結果. [problems] は崩れている所の文, [skipped] はタップできるものを取り直せず調べられなかった数. */
data class LargeFontReport(val problems: List<String>, val skipped: Int)

/**
 * 今描いている画面が, 大きな文字で崩れていないかを調べ, 崩れている所を全てまとめて返す (落とさない). 調べる項目は次の 5 つ.
 * - 文が切れている. 高さが足りない文と, 1 行が文の幅を超える文 (`softWrap = false` や折り返せない長い語. `overflow = Clip`)
 *   が対象. 切れて省略する文 (`maxLines` を指定し `overflow = Ellipsis` にした文) だけは対象にしない (全文は読み上げが伝える).
 * - 文が, 画面 (その文を載せたウィンドウの幅) の横にはみ出している.
 * - スクロールする祖先を持たない文が, 親に切られて一部しか見えていない.
 * - 2 つの文が重なっている. 縦の重なりが, 短い方の 1 行の高さの 1 割を超えたら重なりとする.
 * - タップできる部品の高さか幅が 48dp 未満.
 *
 * `TextLayoutResult.didOverflowWidth` は使わない. 文のコンテナが文の幅に縮んだだけでも真になる
 * (折り返す文の配置の幅は上限の幅で, コンテナは一番長い行の幅になるため) ので, 切れていない文まで失敗にしてしまう.
 * 代わりに, 行の右端がコンテナの幅を超えているかで見る.
 *
 * タップできる部品の判定は, 1 つずつ画面に表示してから行い (画面に表示する前は, タップできる部品を取り直せないことがあるため),
 * 取り直せなかった部品は数えて [LargeFontReport.skipped] に入れる. タップできる範囲の下限は高さも幅も 48dp.
 */
fun ComposeContentTestRule.largeFontReport(): LargeFontReport {
    waitForIdle()
    val failures = mutableListOf<String>()

    class Laid(val node: SemanticsNode, val rect: Rect, val lineHeight: Float)

    val textNodes = onAllNodes(hasTextLayout, useUnmergedTree = true).fetchSemanticsNodes()
    val laidOut = mutableListOf<Laid>()
    for (node in textNodes) {
        val results = mutableListOf<TextLayoutResult>()
        runOnUiThread { node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results) }
        val result = results.firstOrNull() ?: continue
        val label = node.describe()
        // 大きさの無い文 (空の文) は調べない
        if (node.size.width == 0 || node.size.height == 0) continue
        val deliberate = result.layoutInput.maxLines != Int.MAX_VALUE && result.layoutInput.overflow == TextOverflow.Ellipsis
        // 右から左へ書く文は, はみ出しが左側に起きるので, 左の端も見る
        val tooWide = (0 until result.lineCount).any { result.lineOverflowsSideways(it, node.size.width) }
        if (!deliberate && (result.didOverflowHeight || tooWide)) failures += "文が切れている: $label (高さ=${result.didOverflowHeight} 横=$tooWide lines=${result.lineCount} 幅=${node.size.width})"

        // 横の位置は, スクロールで切られていない値 (positionInRoot と size) を使う
        val left = node.positionInRoot.x
        val right = left + node.size.width
        val rootWidth = node.layoutInfo.coordinates.findRootCoordinates().size.width
        if (left < -1f || right > rootWidth + 1f) failures += "横にはみ出している: $label"

        val visible = node.boundsInRoot
        val fullyVisible = visible.width >= node.size.width - 1f && visible.height >= node.size.height - 1f
        if (!fullyVisible && !node.isClippedByScrollable()) failures += "親に切られている: $label"
        // スクロールして隠れている文 (一部だけ見えている文も) は, 重なりを調べない
        if (fullyVisible && result.lineCount > 0) {
            val lineHeight = result.getLineBottom(0) - result.getLineTop(0)
            laidOut += Laid(node, Rect(left, node.positionInRoot.y, right, node.positionInRoot.y + node.size.height), lineHeight)
        }
    }
    for (i in laidOut.indices) for (j in i + 1 until laidOut.size) {
        val a = laidOut[i]
        val b = laidOut[j]
        // ダイアログの文とは座標が別なので比べない
        if (a.node.root !== b.node.root) continue
        val overlap = a.rect.intersect(b.rect)
        if (overlap.width <= 1f || overlap.height <= 0f) continue
        if (overlap.height > minOf(a.lineHeight, b.lineHeight) * OVERLAP_RATIO) {
            failures += "文が重なっている: ${a.node.describe()} と ${b.node.describe()}"
        }
    }

    // タップできる部品は 1 つずつ画面に表示してから見る
    var skipped = 0
    val clickableCount = onAllNodes(hasClickAction()).fetchSemanticsNodes().size
    for (index in 0 until clickableCount) {
        val target = onAllNodes(hasClickAction())[index]
        try {
            target.performScrollTo()
        } catch (_: Throwable) {
            // スクロールする列の中に無い部品は, そのままの位置で調べる
        }
        val node = try {
            target.fetchSemanticsNode()
        } catch (_: Throwable) {
            skipped++
            continue
        }
        val density = node.layoutInfo.density.density
        // タップできる範囲 (touchBoundsInRoot) で見る. Compose は, 指の操作を受ける部品のタップできる範囲を 48dp まで自動で広げるので,
        // 広げられない部品 (親に切られた部品, 指の操作を持たず意味だけ持つ部品) と, 広げても足りない部品が見つかる
        val bounds = node.touchBoundsInRoot
        if (isTouchTargetTooSmall(bounds.width, bounds.height, density)) {
            failures += "押せる大きさが 48dp 未満 (${bounds.width / density}dp x ${bounds.height / density}dp): ${node.describe()}"
        }
    }
    if (skipped > 0) Log.w("LargeFont", "タップできるものを取り直せず, 調べなかった数: $skipped")
    return LargeFontReport(failures.distinct(), skipped)
}

/** [largeFontReport] で崩れが 1 つでもあれば, 全ての場所をまとめて失敗にする. 調べなかった部品の数も文に含める. */
fun ComposeContentTestRule.assertFitsLargeFont() {
    val report = largeFontReport()
    if (report.problems.isNotEmpty() || report.skipped > 0) {
        fail("fontScale 2.0 で崩れている所:\n" + report.problems.joinToString("\n") + "\n(調べられなかったタップできるもの: ${report.skipped})")
    }
}

/**
 * タップできる範囲 ([widthPx] x [heightPx] px) が, 高さか幅のどちらかで 48dp 未満か. 1px の誤差は許す.
 * 実際の部品では Compose がタップできる範囲を 48dp に広げるので, 小さな範囲を画面のテストで作れない. そのため値だけを判定する関数に分け, 単体で確認する.
 */
internal fun isTouchTargetTooSmall(widthPx: Float, heightPx: Float, density: Float): Boolean {
    val minPx = MIN_TOUCH_DP * density
    return widthPx < minPx - 1f || heightPx < minPx - 1f
}

/**
 * 行 [line] の文字が, 幅 [width] px のコンテナの外 (右か左) にはみ出しているか.
 * 行末の空白は, 折り返しの位置で幅の外にはみ出してもよいので数えない (最後の空白でない文字の枠で見る).
 */
private fun TextLayoutResult.lineOverflowsSideways(line: Int, width: Int): Boolean {
    val text = layoutInput.text.text
    val start = getLineStart(line)
    var last = getLineEnd(line, visibleEnd = true) - 1
    while (last >= start && text[last].isWhitespace()) last--
    if (last < start) return false
    val box = getBoundingBox(last)
    return box.right > width + 1f || box.left < -1f || getLineLeft(line) < -1f
}

/** 重なりとみなす縦の重なりの割合 (短い方の 1 行の高さに対する). */
private const val OVERLAP_RATIO = 0.1f

/**
 * この文を切っている直近の祖先 (文の範囲を覆えていない最初の祖先) が, スクロールする部品か.
 * 離れた所にスクロールする祖先があっても, 間にある別の部品が文を切っているときは許さない.
 */
private fun SemanticsNode.isClippedByScrollable(): Boolean {
    val mine = Rect(positionInRoot.x, positionInRoot.y, positionInRoot.x + size.width, positionInRoot.y + size.height)
    var current = parent
    while (current != null) {
        val rect = Rect(
            current.positionInRoot.x, current.positionInRoot.y,
            current.positionInRoot.x + current.size.width, current.positionInRoot.y + current.size.height,
        )
        val covers = rect.left <= mine.left + 1f && rect.top <= mine.top + 1f && rect.right >= mine.right - 1f && rect.bottom >= mine.bottom - 1f
        if (!covers) {
            return current.config.contains(SemanticsActions.ScrollBy) ||
                current.config.contains(SemanticsProperties.VerticalScrollAxisRange) ||
                current.config.contains(SemanticsProperties.HorizontalScrollAxisRange)
        }
        current = current.parent
    }
    return false
}

private fun SemanticsNode.describe(): String {
    val text = config.getOrNull(SemanticsProperties.Text)?.joinToString(" / ") { it.text }
    val description = config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" / ")
    return "「${text ?: description ?: "(名前なし)"}」"
}
