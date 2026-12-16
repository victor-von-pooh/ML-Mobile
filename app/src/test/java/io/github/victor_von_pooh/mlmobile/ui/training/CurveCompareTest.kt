package io.github.victor_von_pooh.mlmobile.ui.training

import io.github.victor_von_pooh.mlmobile.data.Curve
import io.github.victor_von_pooh.mlmobile.data.CurveSeries
import io.github.victor_von_pooh.mlmobile.data.TrainingJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 2 つのジョブの曲線を重ねる計算の単体テスト. */
class CurveCompareTest {
    private fun series(name: String, vararg values: Double) =
        CurveSeries(name, values.mapIndexed { i, v -> listOf(i + 1.0, v) })

    private val mine = Curve(series = listOf(series("train/loss", 0.9, 0.5), series("valid/loss", 0.8, 0.6)))
    private val theirs = Curve(series = listOf(series("valid/loss", 0.7, 0.4), series("train/loss", 0.95, 0.45)))
    private val named = { job: String, name: String -> "$job の $name" }

    @Test
    fun withoutCompareKeepsSeriesAsIs() {
        val lines = overlayLines(mine, null, named)
        assertEquals(listOf("train/loss", "valid/loss"), lines.map { it.series.name })
        assertEquals(listOf(0, 1), lines.map { it.color })
        assertEquals(listOf(0, 1), lines.map { it.dash })
    }

    @Test
    fun compareSharesColorBySeriesAndSplitsDashByJob() {
        val lines = overlayLines(mine, CurveCompare("A", "B", theirs), named)
        assertEquals(
            listOf("A の train/loss", "A の valid/loss", "B の valid/loss", "B の train/loss"),
            lines.map { it.series.name },
        )
        // 同じ名前の系列は同じ色. 線の形はジョブごと (自分は実線, 相手は破線)
        assertEquals(listOf(0, 1, 1, 0), lines.map { it.color })
        assertEquals(listOf(0, 0, 1, 1), lines.map { it.dash })
        assertEquals(listOf(false, false, true, true), lines.map { it.other })
    }

    @Test
    fun seriesOnlyInPartnerGetNewColorAndEmptySeriesAreSkipped() {
        val partner = Curve(series = listOf(series("test/loss", 0.3), CurveSeries("train/loss")))
        val lines = overlayLines(mine, CurveCompare("A", "B", partner), named)
        assertEquals(listOf("A の train/loss", "A の valid/loss", "B の test/loss"), lines.map { it.series.name })
        assertEquals(2, lines.last().color)
    }

    @Test
    fun readoutListsBothJobsValuesTogether() {
        val lines = overlayLines(mine, CurveCompare("A", "B", theirs), named).map { it.series }
        val values = valuesAt(lines, 2.0)
        assertEquals("A の train/loss" to 0.5, values[0])
        assertEquals("B の train/loss" to 0.45, values[3])
        // 相手に点が無いエポックは「点なし」になる値 (null)
        val longer = Curve(series = listOf(series("train/loss", 0.9, 0.5, 0.3)))
        val partial = overlayLines(longer, CurveCompare("A", "B", theirs), named).map { it.series }
        assertNull(valuesAt(partial, 3.0).first { it.first == "B の train/loss" }.second)
    }

    @Test
    fun unreadablePartnerLeavesNoCompare() {
        assertNull(compareOf("A", "B", null))
        assertEquals(CurveCompare("A", "B", theirs), compareOf("A", "B", theirs))
    }

    @Test
    fun jobLabelsUseStartTimeAndFallBackToIdWhenMissingOrSame() {
        val jobs = listOf(
            TrainingJob(job = "j1", startedAt = "2026-11-30T21:05:00"),
            TrainingJob(job = "j2", startedAt = "2026-11-30T21:05:00"),
            TrainingJob(job = "j3", startedAt = "2026-11-30T22:00:00"),
            TrainingJob(job = "j4"),
        )
        assertEquals(mapOf("j1" to "j1", "j2" to "j2", "j3" to "11/30 22:00", "j4" to "j4"), jobLabels(jobs))
    }

    @Test
    fun labelsChangeButSeriesNamesStayRaw() {
        val label = { name: String -> if (name == "train/loss") "学習用の loss" else name }
        val alone = overlayLines(mine, null, named, label)
        assertEquals(listOf("train/loss", "valid/loss"), alone.map { it.series.name })
        assertEquals(listOf("学習用の loss", "valid/loss"), alone.map { it.label })
        val both = overlayLines(mine, CurveCompare("A", "B", theirs), named, label)
        assertEquals("A の train/loss", both[0].series.name)
        assertEquals("A の 学習用の loss", both[0].label)
        assertEquals("B の 学習用の loss", both[3].label)
        assertEquals("A の 学習用の loss" to 0.5, valuesAt(both.map { it.series }, 2.0, both.associate { it.series.name to it.label })[0])
    }
}
