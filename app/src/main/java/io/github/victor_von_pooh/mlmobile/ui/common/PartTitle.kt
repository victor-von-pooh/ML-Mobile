package io.github.victor_von_pooh.mlmobile.ui.common

import androidx.compose.runtime.staticCompositionLocalOf
import io.github.victor_von_pooh.mlmobile.R

/**
 * 段の呼び名. ML-Studio の段のカードの題と同じ「<段の順> 段目「<段の名前>」」(例「2 段目「傘」」) にする.
 *
 * 名前が既定の名前 (ML-Quest の「<段の順> 段目」) と同じなら「1 段目」のように名前を付けない.
 * 段の並び [parts] に無い段 (古い値, 段の並びを読めていないときなど) は順が分からないので「「<段の名前>」の段」にする.
 * ML-Studio の画面とスマホで, 同じ段が別の名前に見えないようにするため.
 *
 * @param parts 問題の段の並び ([io.github.victor_von_pooh.mlmobile.data.Problem.parts])
 * @param part 段の名前
 */
fun partTitleMessage(parts: List<String>, part: String): Message {
    val index = parts.indexOf(part)
    if (index < 0) return Message(R.string.part_title_unlisted, listOf(part))
    val order = index + 1
    return if (part == "$order 段目") {
        Message(R.string.part_title_order, listOf(order))
    } else {
        Message(R.string.part_title_named, listOf(order, part))
    }
}

/**
 * 選んだ問題の段の並び. 段の呼び名 ([partTitleMessage]) の順に使う. 接続した後の画面 (MainScreen) が選んだ問題の値を渡す.
 * 渡されていないとき (画面のプレビューとテスト) は空で, 段は「「<段の名前>」の段」と呼ぶ.
 */
val LocalProblemParts = staticCompositionLocalOf { emptyList<String>() }
