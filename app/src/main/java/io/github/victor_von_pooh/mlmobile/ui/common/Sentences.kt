package io.github.victor_von_pooh.mlmobile.ui.common

/**
 * 文を「。」でつなぐ. 途中の文が「。」で終わっていても重ねず, 最後の文はそのまま残す.
 * 画面の文は「。」で閉じるため, 読み上げなどで文を続けるときに「。。」にしない.
 */
fun joinSentences(parts: List<String>): String =
    parts.mapIndexed { index, part -> if (index < parts.lastIndex) part.removeSuffix("。") else part }.joinToString("。")
