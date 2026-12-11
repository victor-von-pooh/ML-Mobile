package io.github.victor_von_pooh.mlmobile.ui.results

import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.data.BundleKind
import io.github.victor_von_pooh.mlmobile.data.InferenceResult
import io.github.victor_von_pooh.mlmobile.data.VerdictLevel
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 結果の一覧の絞り込みを確認する. */
class ResultsFilterTest {
    private fun result(id: String, kind: String?, level: String?, noVerdict: Boolean = false) = InferenceResult(
        id = id,
        kind = kind,
        experimentVerdictJson = if (noVerdict) null else buildJsonObject { if (level != null) put("level", level) },
    )

    private val goodImage = result("a", "image", "good")
    private val badImage = result("b", "image", "bad")
    private val unclearReady = result("c", "ready", "unclear")
    private val grayReady = result("d", "ready", null)
    private val oldReady = result("e", "ready", null, noVerdict = true)
    private val oddKind = result("f", "hologram", "good")
    private val all = listOf(goodImage, badImage, unclearReady, grayReady, oldReady, oddKind)

    private fun ids(filter: ResultsFilter) = filterResults(all, filter).map { it.id }

    @Test
    fun noSelectionKeepsEverythingInOrder() {
        assertFalse(ResultsFilter().isActive)
        assertEquals(listOf("a", "b", "c", "d", "e", "f"), ids(ResultsFilter()))
    }

    @Test
    fun filtersByLevelWithAnyOfSelected() {
        assertEquals(listOf("b"), ids(ResultsFilter(levels = setOf(VerdictLevel.Bad))))
        assertEquals(listOf("a", "c", "f"), ids(ResultsFilter(levels = setOf(VerdictLevel.Good, VerdictLevel.Unclear))))
    }

    @Test
    fun noneLevelIncludesGrayAndMissingVerdict() {
        assertEquals(listOf("d", "e"), ids(ResultsFilter(levels = setOf(VerdictLevel.None))))
    }

    @Test
    fun filtersByKindIncludingUnknown() {
        assertEquals(listOf("a", "b"), ids(ResultsFilter(kinds = setOf(BundleKind.Image))))
        assertEquals(listOf("f"), ids(ResultsFilter(kinds = setOf(BundleKind.Unrecognized))))
    }

    @Test
    fun combinesLevelAndKindWithAnd() {
        assertEquals(listOf("a"), ids(ResultsFilter(setOf(VerdictLevel.Good), setOf(BundleKind.Image))))
        assertEquals(emptyList<String>(), ids(ResultsFilter(setOf(VerdictLevel.Bad), setOf(BundleKind.Ready))))
    }

    @Test
    fun togglesAddAndRemove() {
        val on = ResultsFilter().toggleLevel(VerdictLevel.Bad).toggleKind(BundleKind.Ready)
        assertTrue(on.isActive)
        assertEquals(setOf(VerdictLevel.Bad), on.levels)
        assertEquals(ResultsFilter(), on.toggleLevel(VerdictLevel.Bad).toggleKind(BundleKind.Ready))
    }

    @Test
    fun levelChipsListOnlyPresentLevelsAndKeepSelectedOnes() {
        // 一覧にある段階だけを, 上回る, 差なし, 下回る, 判定できないの順に並べる
        assertEquals(listOf(VerdictLevel.Good, VerdictLevel.Bad), filterLevels(listOf(badImage, goodImage), ResultsFilter()))
        // 判定の無い結果と灰の結果は「判定できない」の 1 つ
        assertEquals(listOf(VerdictLevel.None), filterLevels(listOf(grayReady, oldReady), ResultsFilter()))
        // 一覧から消えた段階でも, 選んでいる間は残す
        assertEquals(
            listOf(VerdictLevel.Good, VerdictLevel.Bad),
            filterLevels(listOf(goodImage), ResultsFilter(levels = setOf(VerdictLevel.Bad))),
        )
        assertEquals(FILTER_LEVELS, filterLevels(all, ResultsFilter()))
    }

    @Test
    fun kindChipsListOnlyPresentKindsAndKeepSelectedOnes() {
        val images = listOf(goodImage, badImage)
        assertEquals(listOf(BundleKind.Image), filterKinds(images, ResultsFilter()))
        // 一覧から消えた種類でも, 選んでいる間は残す
        assertEquals(
            listOf(BundleKind.Image, BundleKind.Ready),
            filterKinds(images, ResultsFilter(kinds = setOf(BundleKind.Ready))),
        )
        assertEquals(
            listOf(BundleKind.Image, BundleKind.Ready, BundleKind.Unrecognized),
            filterKinds(all, ResultsFilter()),
        )
    }

    @Test
    fun levelChipsHaveFourShortLabels() {
        assertEquals(
            listOf(
                R.string.results_filter_level_good,
                R.string.results_filter_level_unclear,
                R.string.results_filter_level_bad,
                R.string.results_filter_level_none,
            ),
            FILTER_LEVELS.map(::filterLevelLabel),
        )
    }
}
