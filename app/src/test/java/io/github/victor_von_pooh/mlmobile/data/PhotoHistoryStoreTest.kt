package io.github.victor_von_pooh.mlmobile.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import kotlinx.coroutines.runBlocking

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
    fun keepsHeldVerdictAcrossReload() = runTest {
        val held = PhotoHeldVerdict("見出し", "1 文")
        store().add(entry(at = 100).copy(classes = emptyList(), conclusion = null, heldVerdict = held), null)

        // 新しい保存先のインスタンスで再読み込みしても判定が残る. 判定の無い以前の履歴は null で読める
        val loaded = store().observe("p1").first().single()
        assertEquals(held, loaded.heldVerdict)
        store().add(entry(at = 200), null)
        assertEquals(listOf(null, held), store().observe("p1").first().map { it.heldVerdict })
    }

    @Test
    fun readsIndexWrittenBeforeHeldVerdictExisted() = runTest {
        dir.mkdirs()
        File(dir, "index.json").writeText(
            """{"version": 1, "entries": [{"id": "old-1", "problemId": "p1", "problemName": "図形の仕分け", "bundleId": "b1",
               "savedAtMillis": 100, "classes": [{"name": "丸", "probability": 0.9}], "conclusion": "丸です"}]}""",
        )

        val loaded = store().observe("p1").first().single()

        assertEquals("丸です", loaded.conclusion)
        assertNull(loaded.heldVerdict)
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

        // 新しく作ったインスタンス (アプリの作り直し) が同じ履歴を読む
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
        assertEquals(listOf("index.json.broken"), dir.listFiles()!!.map { it.name })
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

    @Test
    fun movesBrokenIndexAsideAndStartsEmpty() = runTest {
        dir.mkdirs()
        File(dir, "index.json").writeText("{\"entries\": 3}")
        File(dir, "orphan.jpg").writeBytes(jpeg)

        val store = store()

        assertTrue(store.observe("p1").first().isEmpty())
        assertTrue(File(dir, "index.json.broken").isFile)
        assertFalse(File(dir, "index.json").exists())
        assertFalse(File(dir, "orphan.jpg").exists())
    }

    @Test
    fun keepsEverythingWhenIndexCannotBeReadTemporarily() = runTest {
        val saved = store().add(entry(at = 1), jpeg)
        val index = File(dir, "index.json")
        val orphan = File(dir, "orphan.jpg").apply { writeBytes(jpeg) }
        index.setReadable(false)
        // 読む権限を外せない環境 (管理者の権限で動いているなど) では確認できない
        assumeFalse(index.canRead())
        try {
            val store = store()

            // 読めないので何も返さず, 片付けも書き込みもしない
            assertThrows(IOException::class.java) { runBlocking { store.add(entry(at = 2), jpeg) } }
            assertTrue(orphan.exists())
        } finally {
            index.setReadable(true)
        }
        // 読めるようになれば, 前の履歴がそのまま残っている
        assertEquals(listOf(saved), store().observe("p1").first())
    }

    @Test
    fun finishesClearAllOnNextStartWhenIndexWriteFailed() = runTest {
        val first = store()
        first.add(entry(at = 1), jpeg)
        first.add(entry(at = 2), jpeg)
        // 一時の索引の場所を空でないフォルダにして, 索引の書き込みを失敗させる
        val blocker = File(dir, "index.json.tmp").apply { mkdirs() }
        File(blocker, "x").writeText("x")

        assertThrows(IOException::class.java) { runBlocking { first.clearAll() } }

        // メモリの中は空で, 縮小画像は消えていて, 続きを行うフラグが残る
        assertTrue(first.observe("p1").first().isEmpty())
        assertEquals(0, thumbnailFiles().size)
        assertTrue(File(dir, "clear.pending").exists())

        blocker.deleteRecursively()
        val reopened = store()
        assertTrue(reopened.observe("p1").first().isEmpty())
        assertFalse(File(dir, "clear.pending").exists())
    }

    @Test
    fun clearAllAlsoRemovesQuarantinedIndex() = runTest {
        dir.mkdirs()
        File(dir, "index.json").writeText("壊れた")
        val store = store()
        store.observe("p1").first()
        assertTrue(File(dir, "index.json.broken").exists())

        store.clearAll()

        assertFalse(File(dir, "index.json.broken").exists())
        assertFalse(File(dir, "clear.pending").exists())
    }

    @Test
    fun observeEmitsEmptyWhenLoadFailsTemporarily() = runTest {
        store().add(entry(at = 1), jpeg)
        val index = File(dir, "index.json")
        index.setReadable(false)
        assumeFalse(index.canRead())
        try {
            // 読めなくても待ち続けず, 空の履歴を流す
            assertTrue(store().observe("p1").first().isEmpty())
        } finally {
            index.setReadable(true)
        }
    }
}
