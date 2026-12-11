package io.github.victor_von_pooh.mlmobile.ui.share

import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.data.PhotoClass
import io.github.victor_von_pooh.mlmobile.data.PhotoHeldVerdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 共有の文を作る関数の確認. 文の部品は strings.xml と同じ形の決めた文で取得する. */
class ShareTextTest {
    private val templates = mapOf(
        R.string.share_result_title to "%s",
        R.string.share_kind to "種類: %s",
        R.string.share_created to "推論した時刻: %s",
        R.string.share_problem to "問題: %s",
        R.string.share_experiment to "学習の評価: %s",
        R.string.share_decided to "決めたこと: %s",
        R.string.share_verdict to "この結果: %s",
        R.string.share_next to "次にすること: %s",
        R.string.share_brief_none to "要約: -",
        R.string.share_held to "要約 (決めたこと、この結果、次にすること) は、学習の評価が比べる相手を明らかに下回ったため省いています。",
        R.string.share_photo_title to "写真の推論の結果: %s",
        R.string.share_photo_time to "推論した時刻: %s",
        R.string.share_photo_classes to "確からしさの高い種類:",
        R.string.share_photo_class to "%s %s",
        R.string.share_photo_conclusion to "結論: %s",
        R.string.results_held_title to "結論はまだ出していません。",
    )
    private val words: Words = { id, args -> String.format(templates.getValue(id), *args.toTypedArray()) }

    private fun result(hasBrief: Boolean = true, hold: Boolean = false, headline: String? = "比べる相手を上回りました") =
        resultShareText(
            words = words,
            title = "12/1 09:30 の結果",
            problemName = "解約の引き止め",
            kind = "画像",
            time = "2026/12/1 09:30",
            experimentHeadline = headline,
            hasBrief = hasBrief,
            decided = "解約しそうな顧客を見分けます",
            verdictText = "当てになります. accuracy は 91% です",
            next = "新しい顧客で試してください",
            holdBrief = hold,
        )

    @Test
    fun resultTextListsTitleKindTimeVerdictAndBrief() {
        assertEquals(
            listOf(
                "12/1 09:30 の結果",
                "問題: 解約の引き止め",
                "種類: 画像",
                "推論した時刻: 2026/12/1 09:30",
                "決めたこと: 解約しそうな顧客を見分けます",
                "この結果: 当てになります. accuracy は 91% です",
                "学習の評価: 比べる相手を上回りました",
                "次にすること: 新しい顧客で試してください",
            ).joinToString("\n"),
            result(),
        )
    }

    @Test
    fun hidesBriefAndNotesItWhileRedVerdictHoldsIt() {
        val text = result(hold = true, headline = "比べる相手を明らかに下回りました")
        assertTrue(text.contains("学習の評価: 比べる相手を明らかに下回りました"))
        assertTrue(text.endsWith("要約 (決めたこと、この結果、次にすること) は、学習の評価が比べる相手を明らかに下回ったため省いています。"))
        assertFalse(text.contains("赤"))
        assertFalse(text.contains("解約しそうな顧客"))
        assertFalse(text.contains("当てになります"))
        assertFalse(text.contains("新しい顧客"))
    }

    @Test
    fun includesBriefAfterAcknowledgement() {
        // 承知の上で結論を見た後は holdBrief が偽になり, 結論を含めて注記は付けない
        val text = result(hold = false, headline = "比べる相手を明らかに下回りました")
        assertTrue(text.contains("決めたこと: 解約しそうな顧客を見分けます"))
        assertFalse(text.contains("省いています"))
    }

    @Test
    fun showsDashForMissingValues() {
        val text = resultShareText(
            words = words, title = "作成日時の分からない結果 (不明)", problemName = null, kind = "不明", time = null, experimentHeadline = null,
            hasBrief = false, decided = null, verdictText = null, next = null, holdBrief = false,
        )
        assertEquals("作成日時の分からない結果 (不明)\n問題: -\n種類: 不明\n推論した時刻: -\n要約: -", text)
    }

    @Test
    fun dashesBlankBriefParts() {
        val text = resultShareText(
            words = words, title = "作成日時の分からない結果 (画像)", problemName = null, kind = "画像", time = null, experimentHeadline = null,
            hasBrief = true, decided = "決めた", verdictText = "", next = null, holdBrief = false,
        )
        assertEquals("作成日時の分からない結果 (画像)\n問題: -\n種類: 画像\n推論した時刻: -\n決めたこと: 決めた\nこの結果: -\n次にすること: -", text)
    }

    @Test
    fun collapsesEmptyBriefAndBlankHeadline() {
        val text = resultShareText(
            words = words, title = "x", problemName = "p", kind = "画像", time = "t", experimentHeadline = " ",
            hasBrief = true, decided = null, verdictText = "", next = " ", holdBrief = true,
        )
        // 要約の 3 項目が全て無ければ, 隠すものも無いので注記なしで「要約: -」の 1 行
        assertEquals("x\n問題: p\n種類: 画像\n推論した時刻: t\n学習の評価: -\n要約: -", text)
    }

    @Test
    fun limitsLongText() {
        val long = "あ".repeat(SHARE_MAX_CHARS + 10)
        assertEquals(SHARE_MAX_CHARS, limitShareText(long).length)
        assertTrue(limitShareText(long).endsWith("…"))
        assertEquals("短い", limitShareText("短い"))
    }

    @Test
    fun photoTextKeepsTopThreeClassesAndConclusion() {
        val classes = listOf(
            PhotoClass("丸", 0.873), PhotoClass("四角", 0.1), PhotoClass("三角", 0.02), PhotoClass("星", 0.007),
        )
        val text = photoShareText(words, "既製の分類", "図形の仕分け", "12/1 09:30", classes, "これは丸です")
        assertEquals(
            "写真の推論の結果: 既製の分類\n問題: 図形の仕分け\n推論した時刻: 12/1 09:30\n確からしさの高い種類:\n丸 87.3%\n四角 10.0%\n三角 2.0%\n結論: これは丸です",
            text,
        )
    }

    @Test
    fun photoTextShowsHeldVerdictInsteadOfClassesAndConclusion() {
        val held = PhotoHeldVerdict(reason = "比べる相手を明らかに下回りました", text = "20 枚中 3 枚だけ当たりました")
        assertEquals(
            "写真の推論の結果: 図形の分類\n問題: 図形の仕分け\n推論した時刻: 12/1 09:30\n結論はまだ出していません。\n比べる相手を明らかに下回りました\n20 枚中 3 枚だけ当たりました",
            photoShareText(words, "図形の分類", "図形の仕分け", "12/1 09:30", emptyList(), null, held),
        )
        // 1 文が無ければ見出しまで
        assertFalse(photoShareText(words, "x", "y", null, emptyList(), null, PhotoHeldVerdict(reason = "見出し")).contains("20 枚"))
    }

    @Test
    fun photoTextOmitsClassesAndConclusionForHeldVerdictEvenIfGiven() {
        val classes = listOf(PhotoClass("丸", 0.9))
        val text = photoShareText(words, "図形の分類", null, null, classes, "丸です", PhotoHeldVerdict(reason = "見出し"))
        assertEquals("写真の推論の結果: 図形の分類\n問題: -\n推論した時刻: -\n結論はまだ出していません。\n見出し", text)
    }

    @Test
    fun photoTextHandlesMissingValues() {
        assertEquals(
            "写真の推論の結果: -\n問題: -\n推論した時刻: -",
            photoShareText(words, null, null, null, emptyList(), "  "),
        )
        assertFalse(photoShareText(words, "x", "y", null, emptyList(), null).contains("結論"))
    }

    @Test
    fun problemNameIsNullWhenMissingOrSameAsId() {
        assertEquals("解約の引き止め", shareProblemName("解約の引き止め", "p-123"))
        // 名前が無い問題は画面が識別子を名前の代わりに使うので, 共有の文には含めない
        assertEquals(null, shareProblemName("p-123", "p-123"))
        assertEquals(null, shareProblemName(" ", "p-123"))
        assertEquals(null, shareProblemName(null, "p-123"))
        assertEquals("名前", shareProblemName("名前", null))
    }

    @Test
    fun limitDoesNotSplitSurrogatePair() {
        // 切り詰める位置 (SHARE_MAX_CHARS - 1) の直前が 2 文字の組の前半になる並べ方
        val text = "a".repeat(SHARE_MAX_CHARS - 2) + "\uD83D\uDE00" + "b".repeat(10)
        val cut = limitShareText(text)
        assertTrue(cut.endsWith("…"))
        assertFalse(Character.isHighSurrogate(cut[cut.length - 2]))
        assertTrue(cut.length <= SHARE_MAX_CHARS)
    }
}
