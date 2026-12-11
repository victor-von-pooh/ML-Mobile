package io.github.victor_von_pooh.mlmobile.ui.results

import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.data.Brief
import io.github.victor_von_pooh.mlmobile.data.BundleKind
import io.github.victor_von_pooh.mlmobile.data.ExperimentVerdict
import io.github.victor_von_pooh.mlmobile.data.InferenceResult
import io.github.victor_von_pooh.mlmobile.data.Verdict
import io.github.victor_von_pooh.mlmobile.data.VerdictLevel
import io.github.victor_von_pooh.mlmobile.ui.common.Message
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 結果の値から画面の文への振り分けを確認する. */
class ResultsLabelsTest {
    @Test
    fun namesBundleKinds() {
        assertEquals(Message(R.string.kind_image), bundleKindMessage(BundleKind.Image))
        assertEquals(Message(R.string.kind_ready), bundleKindMessage(BundleKind.Ready))
        // 表の分類 (見本「解約の引き止め」など) は「表」
        assertEquals(Message(R.string.kind_table), bundleKindMessage(BundleKind.Table))
        // 知っている種類は全て, 「不明」でない名前になる
        BundleKind.entries.filter { it != BundleKind.Unrecognized }.forEach {
            assertNotEquals(Message(R.string.kind_unknown), bundleKindMessage(it))
        }
        // 種類が無いか未知の値は「不明」
        assertEquals(Message(R.string.kind_unknown), bundleKindMessage(BundleKind.Unrecognized))
    }

    @Test
    fun namesVerdicts() {
        assertEquals(R.string.verdict_reliable, verdictName(Verdict.Reliable))
        assertEquals(R.string.verdict_unreliable, verdictName(Verdict.Unreliable))
        assertEquals(R.string.verdict_unknown, verdictName(Verdict.Unknown))
        // 未知の値も「確認できません」と表示する
        assertEquals(R.string.verdict_unknown, verdictName(Verdict.Unrecognized))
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
            Message(R.string.results_title_with_clue, listOf("11/30 21:05", Message(R.string.kind_image))),
            resultTitleMessage(image, listOf(image, ready, later)),
        )
        // 段のある結果は, 同じ分の結果が無くても段の名前を添える. つないだ最終の答えはその旨を添える
        val part = image.copy(partJson = JsonPrimitive("天気"))
        assertEquals(
            Message(R.string.results_title_with_clue, listOf("11/30 21:05", Message(R.string.results_title_part, listOf("天気")))),
            resultTitleMessage(part, listOf(part)),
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
            Message(R.string.results_title_no_time, listOf(Message(R.string.kind_image))),
            resultTitleMessage(noTime, listOf(noTime)),
        )
        val noTimePart = noTime.copy(createdAt = null, partJson = JsonPrimitive("天気"))
        assertEquals(
            Message(R.string.results_title_no_time, listOf(Message(R.string.results_title_part, listOf("天気")))),
            resultTitleMessage(noTimePart, listOf(noTimePart)),
        )
    }

    @Test
    fun cutsHeadOfReason() {
        assertEquals("。正解率は 91% です", reasonRest("当てになります", "当てになります。正解率は 91% です"))
        // ML-Studio の理由はまだ「. 」区切りで届く
        assertEquals(". 正解率は 91% です", reasonRest("当てになります", "当てになります. 正解率は 91% です"))
        // ML-Provide が常体で返す頭も除く (言葉が二重にならない)
        assertEquals("。正解率は 91%。", reasonRest("当てになります", "当てになる。正解率は 91%。"))
        assertEquals("。出力が列でない。", reasonRest("確認できません", "確認できない。出力が列でない。"))
        assertEquals("。外れが多い。", reasonRest("当てになりません", "当てにならない。外れが多い。"))
        // 頭が違えば, 言葉の後ろに理由をそのまま続ける
        assertEquals(" 理由です", reasonRest("確認できません", "理由です"))
        assertEquals("", reasonRest("確認できません", null))
        assertEquals("", reasonRest("確認できません", " "))
    }

    @Test
    fun picksExperimentHeadlines() {
        assertEquals(R.string.experiment_headline_good, experimentHeadlineId(VerdictLevel.Good))
        assertEquals(R.string.experiment_headline_unclear, experimentHeadlineId(VerdictLevel.Unclear))
        assertEquals(R.string.experiment_headline_bad, experimentHeadlineId(VerdictLevel.Bad))
        assertEquals(R.string.experiment_headline_none, experimentHeadlineId(VerdictLevel.None))
    }

    @Test
    fun usesStageHeadlineOnlyForColoredLevels() {
        assertEquals(true, usesReasonAsHeadline(ExperimentVerdict("bad", "見出し")))
        assertEquals(false, usesReasonAsHeadline(ExperimentVerdict("bad", null)))
        // 灰は段階の文があっても見出しにしない (理由として次の行に表示する)
        assertEquals(false, usesReasonAsHeadline(ExperimentVerdict(null, "この実験は判定に使う数を記録していません")))
        assertEquals(false, usesReasonAsHeadline(ExperimentVerdict("excellent", "新しい段階")))
    }

    @Test
    fun showsGrayReasonOnlyForGray() {
        assertEquals("理由", experimentGrayReason(ExperimentVerdict(null, "理由")))
        assertEquals("理由", experimentGrayReason(ExperimentVerdict("excellent", "理由")))
        assertNull(experimentGrayReason(ExperimentVerdict(null, null)))
        assertNull(experimentGrayReason(ExperimentVerdict("bad", "見出し")))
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
