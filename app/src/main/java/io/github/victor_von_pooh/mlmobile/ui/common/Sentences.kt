package io.github.victor_von_pooh.mlmobile.ui.common

/** 文の終わりを表す字. これで終わる文には「。」を足さない. */
private val SENTENCE_ENDS = setOf('。', '？', '！', '?', '!')

/**
 * 文を「。」でつなぐ. 空白だけの要素は除く.
 * 途中の文が「。」「？」「！」で終わっていれば「。」を重ねず, それ以外で終わっていれば「。」を足す.
 * 最後の文はそのまま残す. 画面の文は「。」で閉じるため, 読み上げなどで文を続けるときに「。。」にしない.
 */
fun joinSentences(parts: List<String>): String {
    val sentences = parts.filter { it.isNotBlank() }
    return sentences.mapIndexed { index, part ->
        if (index < sentences.lastIndex && part.last() !in SENTENCE_ENDS) "$part。" else part
    }.joinToString("")
}
