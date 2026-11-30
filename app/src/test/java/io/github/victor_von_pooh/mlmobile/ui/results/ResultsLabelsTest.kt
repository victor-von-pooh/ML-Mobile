package io.github.victor_von_pooh.mlmobile.ui.results

import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.data.BundleKind
import io.github.victor_von_pooh.mlmobile.data.Verdict
import io.github.victor_von_pooh.mlmobile.ui.common.Message
import org.junit.Assert.assertEquals
import org.junit.Test

/** 結果の値から画面の文への振り分けを確かめる. */
class ResultsLabelsTest {
    @Test
    fun namesBundleKinds() {
        assertEquals(Message(R.string.kind_image), bundleKindMessage(BundleKind.Image))
        assertEquals(Message(R.string.kind_ready), bundleKindMessage(BundleKind.Ready))
        // 種類が無いか知らない値は「不明」
        assertEquals(Message(R.string.kind_unknown), bundleKindMessage(BundleKind.Unrecognized))
    }

    @Test
    fun namesVerdicts() {
        assertEquals(R.string.verdict_reliable, verdictName(Verdict.Reliable))
        assertEquals(R.string.verdict_unreliable, verdictName(Verdict.Unreliable))
        assertEquals(R.string.verdict_unknown, verdictName(Verdict.Unknown))
        // 知らない値も「確認できません」と出す
        assertEquals(R.string.verdict_unknown, verdictName(Verdict.Unrecognized))
    }

    @Test
    fun formatsTimeOrNone() {
        // 時差の無い時刻は書かれたまま出す
        assertEquals(Message(R.string.training_time, listOf("11/30 21:05")), timeMessage("2026-11-30T21:05:00"))
        assertEquals(Message(R.string.value_none), timeMessage(null))
        assertEquals(Message(R.string.value_none), timeMessage("昨日"))
    }

    @Test
    fun cutsHeadOfReason() {
        assertEquals(". 正解率は 91% です", reasonRest("当てになります", "当てになります. 正解率は 91% です"))
        // 頭が違えば, 言葉の後ろに理由をそのまま続ける
        assertEquals(" 理由です", reasonRest("確認できません", "理由です"))
        assertEquals("", reasonRest("確認できません", null))
        assertEquals("", reasonRest("確認できません", " "))
    }
}
