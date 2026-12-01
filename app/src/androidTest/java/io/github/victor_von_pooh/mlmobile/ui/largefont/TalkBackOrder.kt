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
    // Compose の semantics の id は, AccessibilityNodeProvider の仮想 ID と同じ
    val semanticsNodes = names.associateWith { name ->
        onAllNodes(hasText(name) or hasContentDescription(name)).fetchSemanticsNodes().first()
    }
    return talkBackOrderOf(semanticsNodes)
}

/**
 * 画面にある, 文か contentDescription を持つ部品を全て集め, TalkBack が読み上げる順に並べた名前を返す.
 * 名前は, 部品の文と contentDescription を ", " でつないだもの. 部品が複数の文を 1 つにまとめているときも 1 つの名前になる.
 * 画面の外にあっても, 木に出ている部品は含める. LazyColumn のように, 画面の外の部品が木に出ない場合は含まれない.
 */
fun ComposeContentTestRule.talkBackOrderOfAll(): List<String> {
    waitForIdle()
    enableAccessibilityForTesting()
    val labelled = onAllNodes(
        SemanticsMatcher.keyIsDefined(SemanticsProperties.Text) or SemanticsMatcher.keyIsDefined(SemanticsProperties.ContentDescription),
    ).fetchSemanticsNodes()
    val byName = linkedMapOf<String, SemanticsNode>()
    for (node in labelled) {
        val texts = node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
        val descriptions = node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
        val name = (texts + descriptions).joinToString(", ")
        check(byName.put(name, node) == null) { "同じ名前の部品が 2 つある: $name" }
    }
    return talkBackOrderOf(byName, requireTraversalExtras = false)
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
    semanticsNodes: Map<String, SemanticsNode>,
    requireTraversalExtras: Boolean = true,
): List<String> {
    val names = semanticsNodes.keys.toList()
    val view = (onRoot().fetchSemanticsNode().root as ViewRootForTest).view
    val ids = semanticsNodes.mapValues { it.value.id }
    val nameById = ids.entries.associate { it.value to it.key }
    val bounds = mutableMapOf<String, RectF>()
    val next = mutableMapOf<String, String>()
    runOnUiThread {
        val provider = checkNotNull(view.accessibilityNodeProvider) { "accessibilityNodeProvider が無い" }
        for ((name, id) in ids) {
            val info = checkNotNull(provider.createAccessibilityNodeInfo(id)) { "「$name」の AccessibilityNodeInfo を作れなかった" }
            // 画面の外に出た部品は, 画面の範囲に切られる. そのため切られない位置 (positionInRoot) で見る
            val node = semanticsNodes.getValue(name)
            val left = node.positionInRoot.x
            val top = node.positionInRoot.y
            bounds[name] = RectF(left, top, left + node.size.width, top + node.size.height)
            nameById[extra(provider, id, info, EXTRA_TRAVERSAL_BEFORE)]?.let { next[name] = it }
            nameById[extra(provider, id, info, EXTRA_TRAVERSAL_AFTER)]?.let { next[it] = name }
        }
    }
    check(!requireTraversalExtras || next.isNotEmpty()) {
        "順番の指定が 1 つも取れなかった. Compose の extra のキー名が変わった可能性がある"
    }

    // 順番の指定が無い部品は, 上から下, 同じ行では左から右に読まれる. 先にこの順に並べる
    // 上から順に見て, 先頭の部品と縦に重なる部品を同じ行にまとめる
    val ordered = mutableListOf<String>()
    val remaining = names.sortedBy { bounds.getValue(it).top }.toMutableList()
    while (remaining.isNotEmpty()) {
        val head = bounds.getValue(remaining.first())
        val row = remaining.filter { bounds.getValue(it).top < head.bottom }
        remaining.removeAll(row)
        ordered += row.sortedBy { bounds.getValue(it).left }
    }
    // 順番の指定 (A の次は B) がある部品は, B を A の直後に移す
    for ((first, second) in next) {
        ordered.remove(second)
        ordered.add(ordered.indexOf(first) + 1, second)
    }
    return ordered
}

/** [key] の extra の値 (隣の部品の仮想 ID) を返す. 無ければ -1. */
private fun extra(provider: AccessibilityNodeProvider, id: Int, info: AccessibilityNodeInfo, key: String): Int {
    provider.addExtraDataToAccessibilityNodeInfo(id, info, key, Bundle())
    return info.extras.getInt(key, -1)
}
