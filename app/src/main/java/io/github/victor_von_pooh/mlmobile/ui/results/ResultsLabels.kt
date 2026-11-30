package io.github.victor_von_pooh.mlmobile.ui.results

import androidx.annotation.StringRes
import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.data.BundleKind
import io.github.victor_von_pooh.mlmobile.data.Verdict
import io.github.victor_von_pooh.mlmobile.ui.common.Message
import io.github.victor_von_pooh.mlmobile.ui.training.formatTime

// 結果の値から画面の文への振り分け. 文でなく strings.xml の番号 (Message) を返す
// (JVM の単体テストで振り分けを確かめられるようにするため. ui/training/TrainingLabels.kt と同じ考え).

/** 一式の種類の名前. ML-Provide の画面と同じ語. 種類が無いか知らない値なら「不明」. */
fun bundleKindMessage(kind: BundleKind): Message =
    when (kind) {
        BundleKind.Image -> Message(R.string.kind_image)
        BundleKind.Ready -> Message(R.string.kind_ready)
        BundleKind.Unrecognized -> Message(R.string.kind_unknown)
    }

/**
 * 確かさの言葉. ML-Provide の結果の画面と同じ語. 知らない値は [Verdict.Unknown] と同じ「確認できません」にする
 * (当てになるかを確認できない, という意味が同じため).
 */
@StringRes
fun verdictName(verdict: Verdict): Int =
    when (verdict) {
        Verdict.Reliable -> R.string.verdict_reliable
        Verdict.Unreliable -> R.string.verdict_unreliable
        Verdict.Unknown, Verdict.Unrecognized -> R.string.verdict_unknown
    }

/** 時刻の文字 [iso] を「11/30 21:05」の文にする. 無いか読めなければ「-」. */
fun timeMessage(iso: String?): Message {
    val time = formatTime(iso) ?: return Message(R.string.value_none)
    return Message(R.string.training_time, listOf(time))
}

/**
 * 確かさの理由 [reason] の, 確かさの言葉 [head] より後ろの文字を返す.
 *
 * 理由の文は確かさの言葉から始まる (「当てになります. …」). 画面は言葉だけを太字にして続きを並べるので,
 * 頭の言葉を除く. 頭が言葉と違えば, 言葉の後ろに理由をそのまま続けるため先頭に空白を足す.
 * 理由が無いか空なら空の文字 (言葉だけを出す).
 */
fun reasonRest(head: String, reason: String?): String {
    if (reason.isNullOrBlank()) return ""
    // startsWith は「その文字で始まるか」, removePrefix は始まっていればその部分を取り除く
    return if (reason.startsWith(head)) reason.removePrefix(head) else " $reason"
}
