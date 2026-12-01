package io.github.victor_von_pooh.mlmobile.data

import java.io.File
import java.time.OffsetDateTime
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.builtins.ListSerializer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** 最後に読めた一覧の控えの保存を, 一時のフォルダのファイルで確かめる. */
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

        // 別の宛先, 別の名前では見えない (別の ML-Studio の中身を出さない)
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
        // 消した後でも新しく控えられる
        store.slot(url, "training-p1", serializer).save(listOf(job))
        assertEquals(listOf(job), store.slot(url, "training-p1", serializer).restore()!!.value)
    }

    @Test
    fun doesNotWriteUrlOrTokenIntoFiles() = runTest {
        val root = File(folder.root, "snapshots")
        newStore(root).slot(url, "training-p1", serializer).save(listOf(job))

        val files = root.walkTopDown().filter { it.isFile }.toList()
        assertEquals(1, files.size)
        // ファイルの名前にも中身にも, 宛先は残らない. トークンはそもそも渡さない
        assertFalse(files.single().path.contains("mac.example"))
        assertFalse(files.single().readText().contains("mac.example"))
        assertEquals(SnapshotStore.keyOf(url), files.single().parentFile.name)
    }

    @Test
    fun tooLargeListIsNotSavedAndDropsOldSnapshot() = runTest {
        val slot = newStore().slot(url, "training-p1", serializer)
        slot.save(listOf(job))

        // 64 KiB を超える一覧は控えず, 前の控えも消す (今の一覧と食い違う物を残さない)
        val big = List(2000) { job.copy(job = "job-$it-" + "x".repeat(40)) }
        slot.save(big)

        assertNull(slot.restore())
    }

    @Test
    fun brokenOrUnreadableFileIsNull() = runTest {
        val root = File(folder.root, "snapshots")
        val slot = newStore(root).slot(url, "training-p1", serializer)
        slot.save(listOf(job))
        val file = root.walkTopDown().first { it.isFile }

        file.writeText("{ 壊れた")
        assertNull(slot.restore())

        // 時刻が読めない控えは, いつの物か示せないので出さない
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
}
