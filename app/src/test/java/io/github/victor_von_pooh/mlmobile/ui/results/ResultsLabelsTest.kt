package io.github.victor_von_pooh.mlmobile.ui.results

import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.data.Brief
import io.github.victor_von_pooh.mlmobile.data.ExperimentVerdict
import io.github.victor_von_pooh.mlmobile.data.InferenceResult
import io.github.victor_von_pooh.mlmobile.data.PhotoBundle
import io.github.victor_von_pooh.mlmobile.data.ScreenNames
import io.github.victor_von_pooh.mlmobile.data.Verdict
import io.github.victor_von_pooh.mlmobile.data.BriefLevel
import io.github.victor_von_pooh.mlmobile.data.VerdictLevel
import io.github.victor_von_pooh.mlmobile.testing.SAMPLE_SCREEN_NAMES
import io.github.victor_von_pooh.mlmobile.ui.common.Message
import io.github.victor_von_pooh.mlmobile.ui.common.nameMessage
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 結果の値から画面の文への振り分けを確認する. */
class ResultsLabelsTest {
    @Test
    fun namesBundleKinds() {
        // 名前は ML-Studio が返すものをそのまま出す
        assertEquals(
            Message(R.string.value_text, listOf("効果を見積もる (uplift)")),
            bundleKindMessage(InferenceResult(id = "a", kind = "uplift", kindName = "効果を見積もる (uplift)")),
        )
        assertEquals(
            Message(R.string.value_text, listOf("画像")),
            bundleKindMessage(PhotoBundle(id = "b", kind = "image", kindName = "画像")),
        )
        // 名前を返さない古い ML-Studio には種類の符号をそのまま出す. 空の名前も無いのと同じ
        assertEquals(Message(R.string.value_text, listOf("ready")), bundleKindMessage(InferenceResult(id = "c", kind = "ready")))
        assertEquals(Message(R.string.value_text, listOf("ready")), bundleKindMessage(" ", "ready"))
        // 種類も無ければ「不明」
        assertEquals(Message(R.string.kind_unknown), bundleKindMessage(InferenceResult(id = "d")))
    }

    /** 色で引く表を返さない古い ML-Studio の名前の表 (判定のキーで引く前の表とバッジの語だけ). */
    private val oldStudioNames = ScreenNames(
        tables = SAMPLE_SCREEN_NAMES.tables.filterKeys {
            it in setOf(ScreenNames.LEVEL_BADGES, ScreenNames.VERDICTS, ScreenNames.VERDICT_HEADS, ScreenNames.REASON_HEADINGS)
        },
    )

    @Test
    fun namesVerdicts() {
        fun head(level: BriefLevel) = verdictHead(level, SAMPLE_SCREEN_NAMES)
        assertEquals(nameMessage("当てになる"), head(BriefLevel.Good))
        assertEquals(nameMessage("差がはっきりしない"), head(BriefLevel.Unclear))
        assertEquals(nameMessage("当てにならない"), head(BriefLevel.Bad))
        // 灰の理由は頭の言葉を持たないので, バッジの語「判定できない」にする
        assertEquals(nameMessage("判定できない"), head(BriefLevel.Unknown))
        // 名前の表を返さない古い ML-Studio では, 緑は判定のキーのまま, 灰は「判定できない」
        assertEquals(nameMessage("reliable"), verdictHead(BriefLevel.Good, ScreenNames.EMPTY))
        assertEquals(Message(R.string.verdict_unrecognized), verdictHead(BriefLevel.Unknown, ScreenNames.EMPTY))
    }

    @Test
    fun cautionHeadOnlyForUnclear() {
        // 黄だけ, バッジのすぐ後に「差がはっきりしない」を出す
        assertEquals("差がはっきりしない", cautionHead(BriefLevel.Unclear, SAMPLE_SCREEN_NAMES))
        assertNull(cautionHead(BriefLevel.Good, SAMPLE_SCREEN_NAMES))
        assertNull(cautionHead(BriefLevel.Bad, SAMPLE_SCREEN_NAMES))
        assertNull(cautionHead(BriefLevel.Unknown, SAMPLE_SCREEN_NAMES))
        // 色で引く表を返さない古い ML-Studio では出さない (前の表の言葉は黄と灰を分けないため)
        assertNull(cautionHead(BriefLevel.Unclear, oldStudioNames))
    }

    @Test
    fun labelsVerdictBadges() {
        fun label(level: BriefLevel) = verdictLabel(level, SAMPLE_SCREEN_NAMES)
        assertEquals(nameMessage("この結果: 良い"), label(BriefLevel.Good))
        assertEquals(nameMessage("この結果: 注意"), label(BriefLevel.Unclear))
        assertEquals(nameMessage("この結果: 失敗"), label(BriefLevel.Bad))
        // 灰は「この結果: 判定できない」(黄の「注意」とは分ける)
        assertEquals(nameMessage("この結果: 判定できない"), label(BriefLevel.Unknown))
        // どの表も無ければ, 灰は「この結果: 判定できない」, 他は値のまま
        assertEquals(Message(R.string.results_label_unrecognized), verdictLabel(BriefLevel.Unknown, ScreenNames.EMPTY))
        assertEquals(nameMessage("good"), verdictLabel(BriefLevel.Good, ScreenNames.EMPTY))
    }

    @Test
    fun namesReasonHeadings() {
        fun heading(level: BriefLevel) = reasonsHeading(level, SAMPLE_SCREEN_NAMES)
        assertEquals("当てにできる理由", heading(BriefLevel.Good))
        assertEquals("差がはっきりしない理由", heading(BriefLevel.Unclear))
        assertEquals("なぜ当てにできないか", heading(BriefLevel.Bad))
        assertEquals("なぜ判定できないか", heading(BriefLevel.Unknown))
    }

    @Test
    fun oldStudioUsesVerdictKeyTables() {
        // 新しいアプリを, 色 (level) も色で引く表も返さない古い ML-Studio につないだとき.
        // 色は判定のキーから決め (unknown は黄), 前の表を判定のキーで引く. キーの値 (good など) を画面に出さない
        fun levelOf(verdict: String) = BriefLevel.of(null, Verdict.of(verdict))
        val good = levelOf("reliable")
        val bad = levelOf("unreliable")
        val unknown = levelOf("unknown")
        assertEquals(nameMessage("この結果: 良い"), verdictLabel(good, oldStudioNames))
        assertEquals(nameMessage("この結果: 失敗"), verdictLabel(bad, oldStudioNames))
        // 前の表の「注意」は黄なので, 語と色が合う
        assertEquals(BriefLevel.Unclear, unknown)
        assertEquals(nameMessage("この結果: 注意"), verdictLabel(unknown, oldStudioNames))
        assertEquals(nameMessage("当てになる"), verdictHead(good, oldStudioNames))
        assertEquals(nameMessage("当てにならない"), verdictHead(bad, oldStudioNames))
        assertEquals(nameMessage("確認できない"), verdictHead(unknown, oldStudioNames))
        assertEquals("当てにできる理由", reasonsHeading(good, oldStudioNames))
        assertEquals("なぜ当てにできないか", reasonsHeading(bad, oldStudioNames))
        assertEquals("なぜ確認できないか", reasonsHeading(unknown, oldStudioNames))
        // 古い ML-Studio の理由の文は前の頭の言葉から始まるので, 言葉を重ねない
        assertEquals("。出力が列でない。", reasonRest("確認できない", "確認できない。出力が列でない。", unknown))
        // 判定の値が無いときと未知の値は灰で, 前の表に無いので「この結果: 判定できない」
        val unrecognized = levelOf("maybe")
        assertEquals(BriefLevel.Unknown, unrecognized)
        assertEquals(Message(R.string.results_label, listOf("判定できない")), verdictLabel(unrecognized, oldStudioNames))
        assertEquals(Message(R.string.verdict_unrecognized), verdictHead(unrecognized, oldStudioNames))
    }

    @Test
    fun newStudioKeepsVerdictKeyTables() {
        // 新しい ML-Studio は前の表を前のキーのまま返し, 色で引く表を別の名前で足す (v1 の中でキーの意味を変えない).
        // 前のアプリは前の表を判定のキーで引くので, 新しい ML-Studio につないでも語が崩れない
        val verdicts = SAMPLE_SCREEN_NAMES.tables.getValue(ScreenNames.VERDICTS)
        assertEquals(setOf("reliable", "unreliable", "unknown"), verdicts.keys)
        assertEquals("この結果: 注意", verdicts["unknown"])
        assertEquals("当てになる", SAMPLE_SCREEN_NAMES.tables.getValue(ScreenNames.VERDICT_HEADS)["reliable"])
        // 新しいアプリは色で引く表を使い, 前の表の unknown (「注意」) を灰に出さない
        assertEquals(nameMessage("この結果: 判定できない"), verdictLabel(BriefLevel.Unknown, SAMPLE_SCREEN_NAMES))
    }

    @Test
    fun namesLevels() {
        fun name(level: VerdictLevel) = levelName(level, SAMPLE_SCREEN_NAMES)
        assertEquals("上回る", name(VerdictLevel.Good))
        assertEquals("差がはっきりしない", name(VerdictLevel.Unclear))
        assertEquals("下回る", name(VerdictLevel.Bad))
        // 判定が無い灰は unknown の名前
        assertEquals("判定できない", name(VerdictLevel.None))
        assertEquals("unknown", levelName(VerdictLevel.None, ScreenNames.EMPTY))
    }

    @Test
    fun titlesResultWithTimeAndCluesForSameMinute() {
        val time = "2026-11-30T21:05:00"
        val image = InferenceResult(id = "a", kind = "image", createdAt = time)
        val ready = InferenceResult(id = "b", kind = "ready", createdAt = time)
        val later = InferenceResult(id = "c", kind = "image", createdAt = "2026-11-30T22:00:00")
        // 題は作成日時の「11/30 21:05 の結果」. 時差の無い時刻は書かれたまま表示する
        assertEquals(Message(R.string.results_card_title, listOf("11/30 21:05")), resultTitleMessage(image, listOf(image, later)))
        // 同じ分の結果が他にあれば, 種類を添える
        assertEquals(
            Message(R.string.results_title_with_clue, listOf("11/30 21:05", Message(R.string.value_text, listOf("image")))),
            resultTitleMessage(image, listOf(image, ready, later)),
        )
        // 段のある結果は, 同じ分の結果が無くても段の名前を添える. つないだ最終の答えはその旨を添える
        val part = image.copy(partJson = JsonPrimitive("天気"))
        assertEquals(
            Message(R.string.results_title_with_clue, listOf("11/30 21:05", Message(R.string.part_title_unlisted, listOf("天気")))),
            resultTitleMessage(part, listOf(part)),
        )
        // 問題の段の並びがあれば, ML-Studio と同じ段の呼び名「1 段目「天気」」を添える
        assertEquals(
            Message(R.string.results_title_with_clue, listOf("11/30 21:05", Message(R.string.part_title_named, listOf(1, "天気")))),
            resultTitleMessage(part, listOf(part), listOf("天気", "傘")),
        )
        val chain = image.copy(
            chainJson = buildJsonObject {
                put("final", "判定")
                put("parts", buildJsonArray { add("天気"); add("判定") })
            },
        )
        assertEquals(
            Message(R.string.results_title_with_clue, listOf("11/30 21:05", Message(R.string.results_chain_value))),
            resultTitleMessage(chain, listOf(chain)),
        )
        // 時刻が無いか読めなければ, 段か種類を題にする (パッケージの名前は使わない)
        val noTime = InferenceResult(id = "d", bundle = "内部の名前 (x/2026-12-10/22-51-29)", kind = "image", createdAt = "昨日")
        assertEquals(
            Message(R.string.results_title_no_time, listOf(Message(R.string.value_text, listOf("image")))),
            resultTitleMessage(noTime, listOf(noTime)),
        )
        val noTimePart = noTime.copy(createdAt = null, partJson = JsonPrimitive("天気"))
        assertEquals(
            Message(R.string.results_title_no_time, listOf(Message(R.string.part_title_unlisted, listOf("天気")))),
            resultTitleMessage(noTimePart, listOf(noTimePart)),
        )
    }

    @Test
    fun numbersSameTitlesAndCountsResultNotInList() {
        val time = "2026-11-30T21:05:00"
        // 一覧は新しい順. 同じ分の画像が 2 つと, 同じ分の学習済みのモデルが 1 つ
        val newer = InferenceResult(id = "a", kind = "image", createdAt = "2026-11-30T21:05:40")
        val older = InferenceResult(id = "b", kind = "image", createdAt = time)
        val ready = InferenceResult(id = "c", kind = "ready", createdAt = time)
        val list = listOf(newer, older, ready)
        val image = Message(R.string.value_text, listOf("image"))
        fun numbered(n: Int) = Message(R.string.results_title_with_clue, listOf("11/30 21:05", Message(R.string.results_title_clue_number, listOf(image, n))))
        // 種類を添えても同じ題になる 2 つは, 古い方から 1, 2 と番号を添える. 題が 1 つしか無い結果には番号を付けない
        val titles = resultTitles(list)
        assertEquals(numbered(1), titles["b"])
        assertEquals(numbered(2), titles["a"])
        assertEquals(Message(R.string.results_title_with_clue, listOf("11/30 21:05", Message(R.string.value_text, listOf("ready")))), titles["c"])
        // 1 件ずつ決めても, 一覧でまとめて決めたのと同じ題になる
        list.forEach { assertEquals(titles[it.id], resultTitleMessage(it, list)) }

        // 一覧に無い結果を詳細で開いたとき (通知から開くなど) も, その結果を足して数える
        assertEquals(numbered(2), resultTitleMessage(newer, listOf(older, ready)))
        // 一覧が読めていなければ, その結果だけで決める
        assertEquals(Message(R.string.results_card_title, listOf("11/30 21:05")), resultTitleMessage(newer, emptyList()))

        // 作成日時の無い同じ種類の結果も, 番号で見分ける
        val noTime = listOf(newer.copy(createdAt = null), older.copy(createdAt = null))
        assertEquals(
            Message(R.string.results_title_no_time, listOf(Message(R.string.results_title_clue_number, listOf(image, 1)))),
            resultTitles(noTime)["b"],
        )
    }

    @Test
    fun numbersResultsOfSameSecondFromBackOfList() {
        // 作成日時が秒まで同じ 2 件は, 一覧 (新しい順) の後ろの方が 1 番
        val first = InferenceResult(id = "a", kind = "image", createdAt = "2026-11-30T21:05:10")
        val second = InferenceResult(id = "b", kind = "image", createdAt = "2026-11-30T21:05:10")
        val titles = resultTitles(listOf(first, second))
        assertEquals(imageNumbered(1), titles["b"])
        assertEquals(imageNumbered(2), titles["a"])
    }

    @Test
    fun keepsNumbersWhenNewResultIsAddedToTop() {
        val a = InferenceResult(id = "a", kind = "image", createdAt = "2026-11-30T21:05:20")
        val b = InferenceResult(id = "b", kind = "image", createdAt = "2026-11-30T21:05:10")
        val before = resultTitles(listOf(a, b))
        // 読める日時の新しい結果を先頭に足しても, 前の番号は変わらない
        val newer = InferenceResult(id = "n", kind = "image", createdAt = "2026-11-30T21:05:50")
        val afterReadable = resultTitles(listOf(newer, a, b))
        assertEquals(before["a"], afterReadable["a"])
        assertEquals(before["b"], afterReadable["b"])
        assertEquals(imageNumbered(3), afterReadable["n"])
        // 作成日時の無い新しい結果を先頭に足しても, 前の番号を押し出さない (題が違うので番号の組にも入らない)
        val noTime = InferenceResult(id = "z", kind = "image", createdAt = null)
        val afterNull = resultTitles(listOf(noTime, a, b))
        assertEquals(before["a"], afterNull["a"])
        assertEquals(before["b"], afterNull["b"])
        // 日時の読めない結果同士は, 一覧の後ろが 1 番. 読める日時の結果の番号には影響しない
        val noTime2 = noTime.copy(id = "y")
        val noTimes = resultTitles(listOf(noTime, noTime2, a, b))
        assertEquals(Message(R.string.results_title_no_time, listOf(Message(R.string.results_title_clue_number, listOf(Message(R.string.value_text, listOf("image")), 1)))), noTimes["y"])
        assertEquals(before["a"], noTimes["a"])
    }

    @Test
    fun numbersPartResults() {
        val a = InferenceResult(id = "a", createdAt = "2026-11-30T21:05:20", partJson = JsonPrimitive("天気"))
        val b = InferenceResult(id = "b", createdAt = "2026-11-30T21:05:10", partJson = JsonPrimitive("天気"))
        val titles = resultTitles(listOf(a, b))
        fun part(n: Int) = Message(
            R.string.results_title_with_clue,
            listOf("11/30 21:05", Message(R.string.results_title_clue_number, listOf(Message(R.string.part_title_unlisted, listOf("天気")), n))),
        )
        assertEquals(part(1), titles["b"])
        assertEquals(part(2), titles["a"])
    }

    @Test
    fun numbersByActualInstantWhenOffsetsDiffer() {
        // 時差の書き方だけが違う. 実際の時刻は a (+09:00 の 21:05:10 = 12:05:10Z) が b (Z の 12:05:30) より前
        // 生の文字で比べると b (「…T12」) が a (「…T21」) より前になり, 逆の順になる
        val a = InferenceResult(id = "a", kind = "image", createdAt = "2026-11-30T21:05:10+09:00")
        val b = InferenceResult(id = "b", kind = "image", createdAt = "2026-11-30T12:05:30Z")
        val titles = resultTitles(listOf(b, a))
        assertEquals(1, numberOf(titles.getValue("a")))
        assertEquals(2, numberOf(titles.getValue("b")))
    }

    private fun imageNumbered(n: Int) = Message(
        R.string.results_title_with_clue,
        listOf("11/30 21:05", Message(R.string.results_title_clue_number, listOf(Message(R.string.value_text, listOf("image")), n))),
    )

    private fun numberOf(title: Message): Int {
        val clue = title.args.last() as Message
        return clue.args.last() as Int
    }

    @Test
    fun cutsHeadOfReason() {
        assertEquals("。accuracy は 91%。", reasonRest("当てになる", "当てになる。accuracy は 91%。"))
        assertEquals(". accuracy は 91%", reasonRest("当てになる", "当てになる. accuracy は 91%"))
        assertEquals("。差が偶然の範囲。", reasonRest("差がはっきりしない", "差がはっきりしない。差が偶然の範囲。"))
        assertEquals("。外れが多い。", reasonRest("当てにならない", "当てにならない。外れが多い。"))
        // 頭が違えば, 言葉の後ろに理由をそのまま続ける
        assertEquals(" 理由です", reasonRest("当てになる", "理由です"))
        // 灰の理由は頭の言葉を持たないので, 言葉の後ろに「。」で続ける
        assertEquals("。出力が列でない。", reasonRest("判定できない", "出力が列でない。", BriefLevel.Unknown))
        assertEquals("", reasonRest("判定できない", null))
        assertEquals("", reasonRest("判定できない", " "))
    }

    @Test
    fun showsStudioHeadlineUnderBadge() {
        // ML-Studio が判定ごとに返す見出しを, 色に関わらずそのまま出す
        assertEquals("見出し", experimentReason(ExperimentVerdict("bad", "見出し")))
        assertEquals("この実験は判定に使う数を記録していません", experimentReason(ExperimentVerdict(null, "この実験は判定に使う数を記録していません")))
        assertEquals("理由", experimentReason(ExperimentVerdict("excellent", "理由")))
        // 見出しが無ければ行を出さない (段階の名前はバッジが出す)
        assertNull(experimentReason(ExperimentVerdict("good", null)))
    }

    @Test
    fun holdsBriefOnlyForRedWithBrief() {
        val brief = Brief(decided = "a")
        fun result(level: String?, brief: Brief?) = InferenceResult(
            id = "r", brief = brief,
            experimentVerdictJson = buildJsonObject { put("level", level) },
        )

        assertEquals(true, holdsBrief(result("bad", brief)))
        // 隠す要約が無ければ隠さない
        assertEquals(false, holdsBrief(result("bad", null)))
        for (level in listOf("good", "unclear", null, "unknown-level")) {
            assertEquals(false, holdsBrief(result(level, brief)))
        }
        assertEquals(false, holdsBrief(InferenceResult(id = "r", brief = brief)))
    }

    @Test
    fun findsResultById() {
        val a = InferenceResult(id = "a")
        val b = InferenceResult(id = "b")

        assertEquals(b, findResult(listOf(a, b), "b"))
        // 再読み込みで消えた結果と, まだ読めていない一覧は null
        assertNull(findResult(listOf(a), "b"))
        assertNull(findResult(null, "a"))
    }

    @Test
    fun showsFullTimeOrDash() {
        assertEquals(Message(R.string.training_time, listOf("2026/12/1 09:30")), fullTimeMessage("2026-12-01T09:30:00"))
        assertEquals(Message(R.string.value_none), fullTimeMessage(null))
    }
}
