package io.github.victor_von_pooh.mlmobile.ui.largefont

import android.graphics.Rect
import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onRoot

private const val EXTRA_TRAVERSAL_BEFORE = "android.view.accessibility.extra.EXTRA_DATA_TEST_TRAVERSALBEFORE_VAL"
private const val EXTRA_TRAVERSAL_AFTER = "android.view.accessibility.extra.EXTRA_DATA_TEST_TRAVERSALAFTER_VAL"

/**
 * TalkBack が読み上げる順番を返す. [names] は調べたい部品の名前 (文か contentDescription) で, 返す値は先に読む順に並べた名前.
 *
 * TalkBack は, Android の AccessibilityNodeInfo にある「次に読む部品」と「前に読む部品」をたどって読み上げる.
 * Compose はこの 2 つを, traversalIndex と isTraversalGroup から決めて設定する.
 * このテストは, Compose の View が持つ accessibilityNodeProvider から AccessibilityNodeInfo を直接作って読む.
 * 別のプロセスの窓を探さないので, 端末の窓やフォーカスの状態に左右されない.
 *
 * Compose は, 画面の位置の順 (上から下, 同じ行では左から右) と違う所にだけ前後の関係を設定する.
 * そのため, 位置の順に並べてから, 前後の関係がある部品を直後に移して, 読み上げの順番を作る.
 *
 * Compose は, 読み上げの機能 (TalkBack など) が有効なときだけ前後の関係を作る.
 * エミュレータには TalkBack が無いので, Compose のテスト用の入り口 `forceAccessibilityForTesting` を反射で呼んで有効にする.
 */
fun ComposeContentTestRule.talkBackOrder(names: List<String>): List<String> {
    waitForIdle()
    val viewRoot = onRoot().fetchSemanticsNode().root as ViewRootForTest
    val view = viewRoot.view
    runOnUiThread {
        view.javaClass.getMethod("forceAccessibilityForTesting", Boolean::class.javaPrimitiveType).invoke(view, true)
        // 有効にする前に作った情報を捨てさせ, 前後の関係を作り直させる
        viewRoot.invalidateDescendants()
    }
    waitForIdle()

    // Compose の semantics の id は, AccessibilityNodeProvider の仮想の番号と同じ
    val ids = names.associateWith { name ->
        onAllNodes(hasText(name) or hasContentDescription(name)).fetchSemanticsNodes().first().id
    }
    val nameById = ids.entries.associate { it.value to it.key }
    val bounds = mutableMapOf<String, Rect>()
    val next = mutableMapOf<String, String>()
    runOnUiThread {
        val provider = checkNotNull(view.accessibilityNodeProvider) { "accessibilityNodeProvider が無い" }
        for ((name, id) in ids) {
            val info = checkNotNull(provider.createAccessibilityNodeInfo(id)) { "「$name」の AccessibilityNodeInfo を作れなかった" }
            bounds[name] = Rect().also { info.getBoundsInScreen(it) }
            nameById[extra(provider, id, info, EXTRA_TRAVERSAL_BEFORE)]?.let { next[name] = it }
            nameById[extra(provider, id, info, EXTRA_TRAVERSAL_AFTER)]?.let { next[it] = name }
        }
    }

    // 前後の関係が無い部品は, 上から下, 同じ行では左から右に読まれる. 先にこの順に並べる
    val ordered = names.sortedWith { a, b ->
        val ra = bounds.getValue(a)
        val rb = bounds.getValue(b)
        val sameRow = minOf(ra.bottom, rb.bottom) > maxOf(ra.top, rb.top)
        if (sameRow) ra.left.compareTo(rb.left) else ra.top.compareTo(rb.top)
    }.toMutableList()
    // 前後の関係 (A の次は B) がある部品は, B を A の直後に移す
    for ((first, second) in next) {
        ordered.remove(second)
        ordered.add(ordered.indexOf(first) + 1, second)
    }
    return ordered
}

/** [key] の追加の値 (読み上げの順番で隣の部品の番号) を返す. 無ければ -1. */
private fun extra(provider: android.view.accessibility.AccessibilityNodeProvider, id: Int, info: AccessibilityNodeInfo, key: String): Int {
    provider.addExtraDataToAccessibilityNodeInfo(id, info, key, Bundle())
    return info.extras.getInt(key, -1)
}
