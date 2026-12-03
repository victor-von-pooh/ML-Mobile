package io.github.victor_von_pooh.mlmobile.data

import java.io.File
import java.time.OffsetDateTime
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.builtins.ListSerializer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** 最後に読めた一覧の保存を, 一時のフォルダのファイルで確認する. */
class SnapshotStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val url = "http://mac.example.ts.net:8000"
    private val serializer = ListSerializer(TrainingJob.serializer())
    private val savedTime = OffsetDateTime.parse("2026-12-01T10:30:00+09:00")
    private val job = TrainingJob(job = "j1", state = "running", epoch = EpochProgress(3.0, 10.0))

    private fun newStore(root: File = File(folder.root, "snapshots")) = SnapshotStore(root) { savedTime }

    @Test
    fun savesAndRestoresWithSavedTime() = runTest {
        val slot = newStore().slot(url, "training-p1", serializer)

        assertNull(slot.restore())
        slot.save(listOf(job))

        val restored = slot.restore()!!
        assertEquals(listOf(job), restored.value)
        assertEquals(savedTime, OffsetDateTime.parse(restored.savedAt))
    }

    @Test
    fun separatesByConnectionAndName() = runTest {
        val store = newStore()
        store.slot(url, "training-p1", serializer).save(listOf(job))

        // 別の宛先, 別の名前では見えない (別の ML-Studio の中身を表示しない)
        assertNull(store.slot("http://other.example.ts.net:8000", "training-p1", serializer).restore())
        assertNull(store.slot(url, "training-p2", serializer).restore())
    }

    @Test
    fun clearAllRemovesEverySnapshot() = runTest {
        val store = newStore()
        store.slot(url, "training-p1", serializer).save(listOf(job))
        store.slot("http://other.example.ts.net:8000", "training-p1", serializer).save(listOf(job))

        store.clearAll()

        assertNull(store.slot(url, "training-p1", serializer).restore())
        assertNull(store.slot("http://other.example.ts.net:8000", "training-p1", serializer).restore())
        // 消した後でも新しく保存できる
        store.slot(url, "training-p1", serializer).save(listOf(job))
        assertEquals(listOf(job), store.slot(url, "training-p1", serializer).restore()!!.value)
    }

    @Test
    fun doesNotWriteUrlOrTokenIntoFiles() = runTest {
        val root = File(folder.root, "snapshots")
        newStore(root).slot(url, "training-p1", serializer).save(listOf(job))

        val files = root.walkTopDown().filter { it.isFile }.toList()
        // 一覧のキャッシュ 1 つと塩の 2 つ. ファイルの名前にも中身にも, 宛先は残らない. トークンはそもそも渡さない
        assertEquals(2, files.size)
        files.forEach {
            assertFalse(it.path.contains("mac.example"))
            assertFalse(it.readText().contains("mac.example"))
        }
        // 塩を混ぜるので, 宛先だけの SHA-256 とは別の名前になる
        assertFalse(files.any { it.parentFile.name == SnapshotStore.keyOf(url) })
    }

    @Test
    fun tooLargeListIsNotSavedAndDropsOldSnapshot() = runTest {
        val slot = newStore().slot(url, "training-p1", serializer)
        slot.save(listOf(job))

        // 64 KiB を超える一覧は保存せず, 前に保存したキャッシュも消す (今の一覧と食い違うものを残さない)
        val big = List(2000) { job.copy(job = "job-$it-" + "x".repeat(40)) }
        slot.save(big)

        assertNull(slot.restore())
    }

    @Test
    fun brokenOrUnreadableFileIsNull() = runTest {
        val root = File(folder.root, "snapshots")
        val slot = newStore(root).slot(url, "training-p1", serializer)
        slot.save(listOf(job))
        val file = root.walkTopDown().first { it.isFile && it.name.endsWith(".json") }

        file.writeText("{ 壊れた")
        assertNull(slot.restore())

        // 時刻が読めない一覧のキャッシュは, いつのものか示せないので表示しない
        file.writeText("""{"savedAt":"昨日","value":[]}""")
        assertNull(slot.restore())

        // 形が合わない一覧
        file.writeText("""{"savedAt":"2026-12-01T10:30:00+09:00","value":{"a":1}}""")
        assertNull(slot.restore())
        assertTrue(file.exists())
    }

    @Test
    fun namesRejectBadIdentifiers() {
        assertEquals("training-abc_1-2", SnapshotStore.training("abc_1-2"))
        assertNull(SnapshotStore.training("../x"))
        assertNull(SnapshotStore.results("a/b"))
        assertNull(SnapshotStore.results(""))
    }

    @Test
    fun slotMadeBeforeClearAllNoLongerWritesOrReads() = runTest {
        val store = newStore()
        // 読み込みの前にスロットを作り, その間に別の接続先へ替わって全て消された, という流れ
        val old = store.slot(url, "training-p1", serializer)
        old.save(listOf(job))
        store.clearAll()

        old.save(listOf(job))

        assertNull(old.restore())
        assertNull(store.slot(url, "training-p1", serializer).restore())
        // 消した後に作ったスロットは使える
        val fresh = store.slot(url, "training-p1", serializer)
        fresh.save(listOf(job))
        assertEquals(listOf(job), fresh.restore()!!.value)
    }

    @Test
    fun concurrentSavesLeaveOneReadableFile() = runTest {
        val store = newStore()
        val slot = store.slot(url, "training-p1", serializer)

        kotlinx.coroutines.coroutineScope {
            repeat(20) { n -> launch(kotlinx.coroutines.Dispatchers.IO) { slot.save(listOf(job.copy(job = "j$n"))) } }
        }

        assertEquals(1, slot.restore()!!.value.size)
        val leftovers = File(folder.root, "snapshots").walkTopDown().filter { it.name.endsWith(".tmp") }.toList()
        assertTrue(leftovers.isEmpty())
    }

    @Test
    fun keepsSaltAcrossInstancesAndClearAll() = runTest {
        val root = File(folder.root, "snapshots")
        newStore(root).slot(url, "problems", serializer).save(listOf(job))
        val salt = File(root, "salt").readText()

        newStore(root).clearAll()

        assertEquals(salt, File(root, "salt").readText())
    }

    @Test
    fun switchingConnectionWhileLoadingWritesNothingToOldOrNewPlace() = runTest {
        val store = newStore()
        var current = url
        val other = "http://other.example.ts.net:8000"
        // 古い接続先 (url) で読み込みを始め, その間に接続先を替える
        val slot = store.slot(url, "training-p1", serializer).onlyWhile { current == url }
        current = other

        slot.save(listOf(job))

        assertNull(slot.restore())
        assertNull(store.slot(url, "training-p1", serializer).restore())
        assertNull(store.slot(other, "training-p1", serializer).restore())
    }
}
