package io.github.victor_von_pooh.mlmobile.ui.largefont

import android.graphics.RectF
import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeProvider
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onRoot
import org.junit.Assert.fail

/** Compose の内部の定数を, 文字列で写したもの. 「次に読む部品」と「前に読む部品」の仮想 ID を取る extra のキー. */
private const val EXTRA_TRAVERSAL_BEFORE = "android.view.accessibility.extra.EXTRA_DATA_TEST_TRAVERSALBEFORE_VAL"
private const val EXTRA_TRAVERSAL_AFTER = "android.view.accessibility.extra.EXTRA_DATA_TEST_TRAVERSALAFTER_VAL"

/**
 * TalkBack が読み上げる順番を返す. [names] は調べたい部品の名前 (文か contentDescription) で, 返す値は先に読む順に並べた名前.
 *
 * TalkBack は, AccessibilityNodeInfo にある「次に読む部品」と「前に読む部品」(順番の指定) をたどって読み上げる.
 * Compose はこの指定を, traversalIndex と isTraversalGroup から決めて設定する.
 * このテストは, Compose の View が持つ accessibilityNodeProvider から AccessibilityNodeInfo を直接作って読む.
 * 別のプロセスのウィンドウを探さないので, 端末のウィンドウやフォーカスの状態に左右されない.
 *
 * Compose は, 画面上の並び (上から下, 同じ行では左から右) と違う所にだけ順番の指定を設定する.
 * そのため, 画面上の並びに並べてから, 順番の指定がある部品を直後に移して, 読み上げの順番を作る.
 * 順番の指定が 1 つも取れなかったときは, 画面上の並びだけで期待どおりになってしまうので, 失敗にする.
 *
 * Compose は, アクセシビリティ機能 (TalkBack など) が有効なときだけ順番の指定を作る.
 * エミュレータには TalkBack が無いので, `AndroidComposeView.forceAccessibilityForTesting` をリフレクションで呼んで有効にする.
 * このため, 次の 2 つを前提にしている.
 * - Compose の View が `AndroidComposeView` であること.
 * - extra のキー 2 つが Compose 内部の定数と同じであること (上の 2 つの定数).
 * テストごとに View を作り直すので, 有効にした状態の後片付けは要らない.
 */
fun ComposeContentTestRule.talkBackOrder(names: List<String>): List<String> {
    waitForIdle()
    enableAccessibilityForTesting()
    // Compose の semantics の ID は, AccessibilityNodeProvider の仮想 ID と同じ
    val semanticsNodes = names.map { name ->
        name to onAllNodes(hasText(name) or hasContentDescription(name)).fetchSemanticsNodes().first()
    }
    return talkBackOrderOf(semanticsNodes)
}

/**
 * 画面にある, 文か contentDescription を持つ部品を全て集め, TalkBack が読み上げる順に並べた名前を返す.
 * 名前は, 部品の contentDescription (無ければ文) を " | " でつないだもの. 部品が複数の文を 1 つにまとめているときも 1 つの名前になる.
 * 状態の説明 (stateDescription) があれば, 名前の最後に足す. スイッチなどの役割と, 状態の説明の無い状態 (オン, オフ) は含めない.
 * 同じ名前の部品があれば, 名前も同じ回数だけ返す. 名前の付いた子の部品を持つ部品 (グループの見出しなど) は, 最初の子の部品の直前に置く.
 * 画面の外にあっても, セマンティクスの木にある部品は含める. LazyColumn のように, 画面の外の部品がセマンティクスの木に出ない場合は含まれない.
 */
fun ComposeContentTestRule.talkBackOrderOfAll(): List<String> {
    waitForIdle()
    enableAccessibilityForTesting()
    val labelled = onAllNodes(
        SemanticsMatcher.keyIsDefined(SemanticsProperties.Text) or SemanticsMatcher.keyIsDefined(SemanticsProperties.ContentDescription),
    ).fetchSemanticsNodes()
    val named = labelled.mapNotNull { node ->
        val description = node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
        val texts = node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
        // TalkBack は contentDescription があれば文より先にそれを読む. 状態の説明は, その後に読む
        val state = node.config.getOrNull(SemanticsProperties.StateDescription)
        val name = (description.ifEmpty { texts } + listOfNotNull(state)).joinToString(" | ")
        if (name.isEmpty()) null else name to node
    }
    return talkBackOrderOf(named, requireTraversalExtras = false)
}

/** Compose に, TalkBack が有効なときと同じ順番の指定を作らせる. */
private fun ComposeContentTestRule.enableAccessibilityForTesting() {
    val viewRoot = onRoot().fetchSemanticsNode().root as ViewRootForTest
    val view = viewRoot.view
    runOnUiThread {
        runCatching {
            view.javaClass.getMethod("forceAccessibilityForTesting", Boolean::class.javaPrimitiveType).invoke(view, true)
        }.onFailure {
            fail("アクセシビリティ機能を有効にできなかった. Compose を更新して名前が変わった可能性がある: $it")
        }
        // 有効にする前に作った情報を捨てさせ, 順番の指定を作り直させる
        viewRoot.invalidateDescendants()
    }
    waitForIdle()
}

private fun ComposeContentTestRule.talkBackOrderOf(
    named: List<Pair<String, SemanticsNode>>,
    requireTraversalExtras: Boolean = true,
): List<String> {
    // 同じ名前の部品があるので, 以降は並びの番号で部品を区別する
    val view = (onRoot().fetchSemanticsNode().root as ViewRootForTest).view
    val indexById = named.withIndex().associate { (index, pair) -> pair.second.id to index }
    val bounds = mutableMapOf<Int, RectF>()
    val next = mutableMapOf<Int, Int>()
    runOnUiThread {
        val provider = checkNotNull(view.accessibilityNodeProvider) { "accessibilityNodeProvider が無い" }
        for ((index, pair) in named.withIndex()) {
            val (name, node) = pair
            val id = node.id
            // 画面の外にある部品は, Compose が AccessibilityNodeInfo を作らないことがある (画面の大きさで変わる).
            // 名前を指定する場合は失敗にする.
            // 全部を対象にする場合は, 順番の指定を無視して位置だけで並べる
            val info = provider.createAccessibilityNodeInfo(id)
            if (info == null) check(!requireTraversalExtras) { "「$name」の AccessibilityNodeInfo を作れなかった" }
            // 画面の外に出た部品は, 画面の範囲に切られる. そのため切られない位置 (positionInRoot) で確認する
            val left = node.positionInRoot.x
            val top = node.positionInRoot.y
            bounds[index] = RectF(left, top, left + node.size.width, top + node.size.height)
            if (info == null) continue
            indexById[extra(provider, id, info, EXTRA_TRAVERSAL_BEFORE)]?.let { next[index] = it }
            indexById[extra(provider, id, info, EXTRA_TRAVERSAL_AFTER)]?.let { next[it] = index }
        }
    }
    check(!requireTraversalExtras || next.isNotEmpty()) {
        "順番の指定が 1 つも取れなかった. Compose の extra のキー名が変わった可能性がある"
    }

    // 順番の指定が無い部品は, 上から下, 同じ行では左から右に読み上げられる. 先にこの順に並べる.
    // 名前の付いた子の部品を持つ部品は, 範囲が子の部品と重なって位置では並べられない. 先に外し, 後で最初の子の部品の前に置く
    fun descendantIndexes(node: SemanticsNode): List<Int> =
        node.children.flatMap { child -> listOfNotNull(indexById[child.id]) + descendantIndexes(child) }
    val containers = named.indices.filter { descendantIndexes(named[it].second).isNotEmpty() }
    // 上から順に確認し, 先頭の部品と縦に重なる部品を同じ行にまとめる
    val ordered = mutableListOf<Int>()
    val remaining = (named.indices - containers.toSet()).sortedBy { bounds.getValue(it).top }.toMutableList()
    while (remaining.isNotEmpty()) {
        val head = bounds.getValue(remaining.first())
        val row = remaining.filter { bounds.getValue(it).top < head.bottom }
        remaining.removeAll(row)
        ordered += row.sortedBy { bounds.getValue(it).left }
    }
    // 順番の指定 (A の次は B) がある部品は, B を A の直後に移す.
    // グループの部品は, 順番の指定があっても最初の子の部品の直前に置くので, 指定は無視する.
    // (グループが自分の位置の指定を持つのは, 設定の「確認の間隔」や問題の一覧のカードなど, 子の部品と一緒に読み上げられる場合)
    for ((first, second) in next) {
        if (first in containers || second in containers) continue
        val position = ordered.indexOf(first)
        check(position >= 0 && ordered.indexOf(second) >= 0) { "順番の指定の相手が並びに無い: ${named[first].first} と ${named[second].first}" }
        ordered.remove(second)
        ordered.add(ordered.indexOf(first) + 1, second)
    }
    // 外側のグループから順に, 最初の子の部品の前に置く
    for (container in containers.sortedByDescending { descendantIndexes(named[it].second).size }) {
        val positions = descendantIndexes(named[container].second).map { ordered.indexOf(it) }.filter { it >= 0 }
        check(positions.isNotEmpty()) { "グループの子の部品が並びに無い: ${named[container].first}" }
        ordered.add(positions.min(), container)
    }
    return ordered.map { named[it].first }
}

/** [key] の extra の値 (隣の部品の仮想 ID) を返す. 無ければ -1. */
private fun extra(provider: AccessibilityNodeProvider, id: Int, info: AccessibilityNodeInfo, key: String): Int {
    provider.addExtraDataToAccessibilityNodeInfo(id, info, key, Bundle())
    return info.extras.getInt(key, -1)
}
