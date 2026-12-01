package io.github.victor_von_pooh.mlmobile.ui.photo

import io.github.victor_von_pooh.mlmobile.data.PhotoClass
import io.github.victor_von_pooh.mlmobile.data.PhotoHistoryEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** 写真の履歴の絞り込みを確かめる. */
class PhotoHistoryFilterTest {
    private fun entry(id: String, bundleId: String, bundleName: String?, top: String?) = PhotoHistoryEntry(
        id = id, problemId = "p", problemName = "問題", bundleId = bundleId, bundleName = bundleName,
        savedAtMillis = 0L, classes = listOfNotNull(top?.let { PhotoClass(it, 0.9) }, PhotoClass("その他", 0.1)),
    )

    // 新しい順
    private val a = entry("a", "b1", "図形", "丸")
    private val b = entry("b", "b2", "文字", "四角")
    private val c = entry("c", "b1", "図形", "四角")
    private val d = entry("d", "b2", null, null).copy(classes = emptyList())
    private val all = listOf(a, b, c, d)

    private fun ids(filter: PhotoHistoryFilter) = filterHistory(all, filter).map { it.id }

    @Test
    fun noSelectionKeepsEverythingInOrder() {
        assertFalse(PhotoHistoryFilter().isActive)
        assertEquals(listOf("a", "b", "c", "d"), ids(PhotoHistoryFilter()))
    }

    @Test
    fun filtersByBundleWithAnyOfSelected() {
        assertEquals(listOf("a", "c"), ids(PhotoHistoryFilter(bundleIds = setOf("b1"))))
        assertEquals(listOf("a", "b", "c", "d"), ids(PhotoHistoryFilter(bundleIds = setOf("b1", "b2"))))
    }

    @Test
    fun filtersByTopClassAndExcludesEntriesWithoutClasses() {
        assertEquals(listOf("b", "c"), ids(PhotoHistoryFilter(classNames = setOf("四角"))))
        // 2 番目の種類は比べない
        assertEquals(emptyList<String>(), ids(PhotoHistoryFilter(classNames = setOf("その他"))))
    }

    @Test
    fun combinesBundleAndClassWithAnd() {
        assertEquals(listOf("c"), ids(PhotoHistoryFilter(setOf("b1"), setOf("四角"))))
        assertEquals(emptyList<String>(), ids(PhotoHistoryFilter(setOf("b2"), setOf("丸"))))
    }

    @Test
    fun toggleAddsAndRemoves() {
        val on = PhotoHistoryFilter().toggleBundle("b1").toggleClass("丸")
        assertTrue(on.isActive)
        assertEquals(PhotoHistoryFilter(setOf("b1"), setOf("丸")), on)
        assertEquals(PhotoHistoryFilter(), on.toggleBundle("b1").toggleClass("丸"))
    }

    @Test
    fun bundleOptionsListOnlyBundlesInHistoryNewestFirstWithoutDuplicates() {
        assertEquals(
            listOf(HistoryBundleOption("b1", "図形"), HistoryBundleOption("b2", "文字")),
            historyBundleOptions(all),
        )
        assertEquals(emptyList<HistoryBundleOption>(), historyBundleOptions(emptyList()))
    }

    @Test
    fun bundleOptionUsesNameFromAnyEntryWhenNewestHasNone() {
        val unnamed = entry("x", "b3", " ", "丸")
        val named = entry("y", "b3", "後の名前", "丸")
        assertEquals(listOf(HistoryBundleOption("b3", "後の名前")), historyBundleOptions(listOf(unnamed, named)))
        assertEquals(listOf(HistoryBundleOption("b3", null)), historyBundleOptions(listOf(unnamed)))
    }

    @Test
    fun classOptionsListTopClassesOnlyOnceInOrderOfAppearance() {
        assertEquals(listOf("丸", "四角"), historyClassOptions(all))
        assertEquals(emptyList<String>(), historyClassOptions(listOf(d)))
    }

    @Test
    fun prunedDropsSelectionsNotInHistory() {
        val filter = PhotoHistoryFilter(setOf("b1", "gone"), setOf("四角", "三角"))
        assertEquals(PhotoHistoryFilter(setOf("b1"), setOf("四角")), filter.pruned(all))
        val fine = PhotoHistoryFilter(setOf("b1"))
        assertSame(fine, fine.pruned(all))
    }

    @Test
    fun zeroMatchesWhenSelectionAbsentFromList() {
        assertEquals(emptyList<String>(), filterHistory(emptyList(), PhotoHistoryFilter(setOf("b1"))).map { it.id })
    }
}
