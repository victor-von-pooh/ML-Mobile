package io.github.victor_von_pooh.mlmobile.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** 写真の履歴の保存を, 一時のフォルダのファイルで調べる (端末なしで動く). */
class PhotoHistoryStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val dir: File get() = File(folder.root, "photo-history")

    private fun store(limit: Int = 3) = PhotoHistoryStore(dir, limit, ioDispatcher = Dispatchers.Unconfined)

    private fun entry(problem: String = "p1", at: Long, top: String = "丸") = PhotoHistoryEntry(
        id = "",
        problemId = problem,
        problemName = "図形の仕分け",
        bundleId = "b1",
        bundleName = "図形の分類",
        savedAtMillis = at,
        classes = listOf(PhotoClass(top, 0.9), PhotoClass("四角", 0.1)),
        conclusion = "${top}です",
    )

    private val jpeg = byteArrayOf(1, 2, 3)

    private fun thumbnailFiles() = dir.listFiles()!!.filter { it.name.endsWith(".jpg") }

    @Test
    fun addsEntriesNewestFirstAndKeepsThumbnails() = runTest {
        val store = store()
        val first = store.add(entry(at = 100, top = "丸"), jpeg)
        val second = store.add(entry(at = 200, top = "四角"), byteArrayOf(9))

        val list = store.observe("p1").first()

        assertEquals(listOf(second.id, first.id), list.map { it.id })
        assertEquals("四角", list.first().classes.first().name)
        assertArrayEquals(jpeg, store.thumbnail(first.id))
        assertArrayEquals(byteArrayOf(9), store.thumbnail(second.id))
        assertEquals(2, thumbnailFiles().size)
    }

    @Test
    fun separatesProblems() = runTest {
        val store = store()
        store.add(entry("p1", at = 1), jpeg)
        store.add(entry("p2", at = 2), jpeg)

        assertEquals(1, store.observe("p1").first().size)
        assertEquals(1, store.observe("p2").first().size)
        assertTrue(store.observe("p3").first().isEmpty())
    }

    @Test
    fun dropsOldestBeyondLimitPerProblemWithItsThumbnail() = runTest {
        val store = store(limit = 3)
        val saved = (1..5).map { store.add(entry(at = it * 100L), jpeg) }
        val other = store.add(entry("p2", at = 1), jpeg)

        val list = store.observe("p1").first()

        // 新しい 3 件だけが残る. 他の問題の履歴は数に入れない
        assertEquals(saved.takeLast(3).reversed().map { it.id }, list.map { it.id })
        assertNull(store.thumbnail(saved[0].id))
        assertNull(store.thumbnail(saved[1].id))
        assertEquals(1, store.observe("p2").first().size)
        assertEquals(4, thumbnailFiles().size)
        assertTrue(File(dir, "${other.id}.jpg").isFile)
    }

    @Test
    fun removesOneEntryWithThumbnail() = runTest {
        val store = store()
        val a = store.add(entry(at = 1), jpeg)
        val b = store.add(entry(at = 2), jpeg)

        store.remove(a.id)

        assertEquals(listOf(b.id), store.observe("p1").first().map { it.id })
        assertNull(store.thumbnail(a.id))
        assertEquals(1, thumbnailFiles().size)
        // 無い識別子を消しても何も起きない
        store.remove("nothing")
        assertEquals(1, store.observe("p1").first().size)
    }

    @Test
    fun clearsOneProblemOrEverything() = runTest {
        val store = store()
        store.add(entry("p1", at = 1), jpeg)
        store.add(entry("p1", at = 2), jpeg)
        store.add(entry("p2", at = 3), jpeg)

        store.clearProblem("p1")
        assertTrue(store.observe("p1").first().isEmpty())
        assertEquals(1, store.observe("p2").first().size)
        assertEquals(1, thumbnailFiles().size)

        store.clearAll()
        assertTrue(store.observe("p2").first().isEmpty())
        assertEquals(0, thumbnailFiles().size)
    }

    @Test
    fun survivesRestart() = runTest {
        val saved = store().add(entry(at = 1), jpeg)

        // 新しく作った物 (アプリの作り直し) が同じ履歴を読む
        val reopened = store()

        assertEquals(listOf(saved), reopened.observe("p1").first())
        assertArrayEquals(jpeg, reopened.thumbnail(saved.id))
    }

    @Test
    fun cleansOrphansAndStartsEmptyWhenIndexIsBroken() = runTest {
        dir.mkdirs()
        File(dir, "orphan.jpg").writeBytes(jpeg)
        File(dir, "index.json.tmp").writeText("{")
        File(dir, "index.json").writeText("これは JSON ではない")

        val store = store()

        assertTrue(store.observe("p1").first().isEmpty())
        assertEquals(listOf("index.json").sorted(), dir.listFiles()!!.map { it.name })
        // 壊れた後でも足せる
        store.add(entry(at = 1), jpeg)
        assertEquals(1, store().observe("p1").first().size)
    }

    @Test
    fun refusesThumbnailForIdsOutsideTheFolder() = runTest {
        File(folder.root, "secret.jpg").writeBytes(jpeg)
        val store = store()
        store.observe("p1").first()

        assertNull(store.thumbnail("../secret"))
        assertNull(store.thumbnail(""))
        assertFalse(store.thumbnail("no-such-id") != null)
    }
}
