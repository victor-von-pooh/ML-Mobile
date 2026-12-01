package io.github.victor_von_pooh.mlmobile.ui.share

import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.data.PhotoClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 共有の文を作る関数の確認. 文の部品は strings.xml と同じ形の決めた文で引く. */
class ShareTextTest {
    private val templates = mapOf(
        R.string.share_result_title to "推論の結果: %s",
        R.string.share_kind to "種類: %s",
        R.string.share_created to "作った時刻: %s",
        R.string.share_experiment to "元の実験の判定: %s",
        R.string.share_decided to "決めたこと: %s",
        R.string.share_verdict to "確かさ: %s",
        R.string.share_next to "次の手: %s",
        R.string.share_brief_none to "要約: -",
        R.string.share_held to "結論は判定が赤のため省いています",
        R.string.share_photo_title to "写真の推論の結果: %s",
        R.string.share_photo_time to "推論した時刻: %s",
        R.string.share_photo_classes to "確からしさの高い種類",
        R.string.share_photo_class to "%s %s",
        R.string.share_photo_conclusion to "結論: %s",
    )
    private val words: Words = { id, args -> String.format(templates.getValue(id), *args.toTypedArray()) }

    private fun result(hasBrief: Boolean = true, hold: Boolean = false, headline: String? = "比べる相手を上回りました") =
        resultShareText(
            words = words,
            bundleName = "解約の予測",
            kind = "画像",
            time = "2026/12/1 09:30",
            experimentHeadline = headline,
            hasBrief = hasBrief,
            decided = "解約しそうな顧客を見分けます",
            verdictText = "当てになります. 正解率は 91% です",
            next = "新しい顧客で試してください",
            holdBrief = hold,
        )

    @Test
    fun resultTextListsNameKindTimeVerdictAndBrief() {
        assertEquals(
            listOf(
                "推論の結果: 解約の予測",
                "種類: 画像",
                "作った時刻: 2026/12/1 09:30",
                "元の実験の判定: 比べる相手を上回りました",
                "決めたこと: 解約しそうな顧客を見分けます",
                "確かさ: 当てになります. 正解率は 91% です",
                "次の手: 新しい顧客で試してください",
            ).joinToString("\n"),
            result(),
        )
    }

    @Test
    fun hidesBriefAndNotesItWhileRedVerdictHoldsIt() {
        val text = result(hold = true, headline = "比べる相手を明らかに下回りました")
        assertTrue(text.contains("元の実験の判定: 比べる相手を明らかに下回りました"))
        assertTrue(text.endsWith("結論は判定が赤のため省いています"))
        assertFalse(text.contains("解約しそうな顧客"))
        assertFalse(text.contains("当てになります"))
        assertFalse(text.contains("新しい顧客"))
    }

    @Test
    fun includesBriefAfterAcknowledgement() {
        // 承知の上で結論を見た後は holdBrief が偽になり, 結論を入れて注記は付けない
        val text = result(hold = false, headline = "比べる相手を明らかに下回りました")
        assertTrue(text.contains("決めたこと: 解約しそうな顧客を見分けます"))
        assertFalse(text.contains("省いています"))
    }

    @Test
    fun showsDashForMissingValues() {
        val text = resultShareText(
            words = words, bundleName = null, kind = "不明", time = null, experimentHeadline = null,
            hasBrief = false, decided = null, verdictText = null, next = null, holdBrief = false,
        )
        assertEquals("推論の結果: -\n種類: 不明\n作った時刻: -\n要約: -", text)
    }

    @Test
    fun dashesBlankBriefParts() {
        val text = resultShareText(
            words = words, bundleName = "  ", kind = "画像", time = null, experimentHeadline = null,
            hasBrief = true, decided = null, verdictText = "", next = null, holdBrief = false,
        )
        assertEquals("推論の結果: -\n種類: 画像\n作った時刻: -\n決めたこと: -\n確かさ: -\n次の手: -", text)
    }

    @Test
    fun photoTextKeepsTopThreeClassesAndConclusion() {
        val classes = listOf(
            PhotoClass("丸", 0.873), PhotoClass("四角", 0.1), PhotoClass("三角", 0.02), PhotoClass("星", 0.007),
        )
        val text = photoShareText(words, "既製の分類", "2026/12/1 09:30", classes, "これは丸です")
        assertEquals(
            "写真の推論の結果: 既製の分類\n推論した時刻: 2026/12/1 09:30\n確からしさの高い種類\n丸 87.3%\n四角 10.0%\n三角 2.0%\n結論: これは丸です",
            text,
        )
    }

    @Test
    fun photoTextHandlesMissingValues() {
        assertEquals(
            "写真の推論の結果: -\n推論した時刻: -",
            photoShareText(words, null, null, emptyList(), "  "),
        )
        assertFalse(photoShareText(words, "x", null, emptyList(), null).contains("結論"))
    }
}
