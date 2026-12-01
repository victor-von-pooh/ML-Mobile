package io.github.victor_von_pooh.mlmobile.ui.largefont

import android.accessibilityservice.AccessibilityServiceInfo
import android.graphics.Rect
import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onRoot
import androidx.test.platform.app.InstrumentationRegistry

private const val EXTRA_TRAVERSAL_BEFORE = "android.view.accessibility.extra.EXTRA_DATA_TEST_TRAVERSALBEFORE_VAL"
private const val EXTRA_TRAVERSAL_AFTER = "android.view.accessibility.extra.EXTRA_DATA_TEST_TRAVERSALAFTER_VAL"

/**
 * TalkBack が巡る順を, Android の AccessibilityNodeInfo から読んで返す.
 * TalkBack は, 各部品の「次に読む部品」(`traversalBefore`) と「前に読む部品」(`traversalAfter`) をたどって巡る.
 * Compose はこの値を, traversalIndex と isTraversalGroup から決めて AccessibilityNodeInfo に設定する.
 * UiAutomation で実際の画面の部品を取り, Compose がテスト用に出す追加の値 ([EXTRA_TRAVERSAL_BEFORE] と [EXTRA_TRAVERSAL_AFTER]) から次の部品を読む.
 * Compose の内部の値ではなく, TalkBack が見る値を確かめられる.
 *
 * [names] は読む順を調べたい部品の名前 (文か contentDescription). 返す値は, 先に読む部品から順に並べた名前.
 * Compose は, 画面の位置の順 (上から下, 同じ行では左から右) と違う所にだけ前後の関係を設定する.
 * そのため, 位置の順に並べてから, 前後の関係がある部品を直後へ移して, TalkBack が巡る順を作る.
 */
fun ComposeContentTestRule.talkBackOrder(names: List<String>): List<String> {
    waitForIdle()
    // Compose は, 読み上げの機能 (TalkBack など) が有効なときだけ前後の関係を作る.
    // エミュレータには TalkBack が無いので, Compose のテスト用の入り口で有効にする
    val viewRoot = onRoot().fetchSemanticsNode().root as ViewRootForTest
    val view = viewRoot.view
    runOnUiThread {
        view.javaClass.getMethod("forceAccessibilityForTesting", Boolean::class.javaPrimitiveType).invoke(view, true)
        // 有効にする前に作った部品の情報を捨てさせ, 前後の関係を作り直させる
        viewRoot.invalidateDescendants()
    }
    waitForIdle()

    // 部品の名前から, 画面の部品の番号 (Compose の semantics の id と, AccessibilityNodeInfo の仮想の番号は同じ) を引く
    val ids = names.associateWith { name ->
        onAllNodes(hasText(name) or hasContentDescription(name)).fetchSemanticsNodes().first().id
    }
    val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
    // 全ての窓を取れるようにする. 動いている窓が自分の画面とは限らない (CI のエミュレータで起きる)
    automation.serviceInfo = automation.serviceInfo.apply { flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS }
    val appPackage = InstrumentationRegistry.getInstrumentation().targetContext.packageName
    val bounds = mutableMapOf<String, Rect>()
    val next = mutableMapOf<String, String>()
    val nameById = ids.entries.associate { it.value to it.key }
    for (attempt in 0 until 40) {
        val roots = (automation.windows.mapNotNull { it.root } + listOfNotNull(automation.rootInActiveWindow))
            .filter { it.packageName?.toString() == appPackage }
        if (roots.isNotEmpty()) {
            for (name in names) {
                val info = roots.firstNotNullOfOrNull { findByName(it, name) } ?: continue
                bounds[name] = Rect().also { info.getBoundsInScreen(it) }
                info.refreshWithExtraData(EXTRA_TRAVERSAL_BEFORE, Bundle())
                nameById[info.extras.getInt(EXTRA_TRAVERSAL_BEFORE, -1)]?.let { next[name] = it }
                info.refreshWithExtraData(EXTRA_TRAVERSAL_AFTER, Bundle())
                nameById[info.extras.getInt(EXTRA_TRAVERSAL_AFTER, -1)]?.let { next[it] = name }
            }
        }
        if (bounds.size == names.size) break
        Thread.sleep(250)
    }
    check(bounds.size == names.size) {
        val seen = automation.windows.joinToString { "${it.type}:${it.root?.packageName}" }
        "画面に出ていない部品がある: ${names - bounds.keys} (窓: $seen, 自分の窓の数: ${automation.windows.count { it.root?.packageName?.toString() == appPackage }})"
    }

    // 前後の関係が無い部品は, 画面の上から下, 同じ行では左から右 (横書き) に読まれる. 先にこの順に並べる
    val ordered = names.sortedWith { a, b ->
        val ra = bounds.getValue(a)
        val rb = bounds.getValue(b)
        val sameRow = minOf(ra.bottom, rb.bottom) > maxOf(ra.top, rb.top)
        if (sameRow) ra.left.compareTo(rb.left) else ra.top.compareTo(rb.top)
    }.toMutableList()
    // 前後の関係 (A の次は B) がある部品は, B を A の直後へ移す
    for ((first, second) in next) {
        ordered.remove(second)
        ordered.add(ordered.indexOf(first) + 1, second)
    }
    return ordered
}

private fun findByName(node: AccessibilityNodeInfo, name: String): AccessibilityNodeInfo? {
    if (node.text?.toString() == name || node.contentDescription?.toString() == name) return node
    for (i in 0 until node.childCount) {
        val child = node.getChild(i) ?: continue
        findByName(child, name)?.let { return it }
    }
    return null
}
