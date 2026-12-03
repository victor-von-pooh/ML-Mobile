package io.github.victor_von_pooh.mlmobile.data

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.victor_von_pooh.mlmobile.testing.FakeTokenCipher
import io.github.victor_von_pooh.mlmobile.testing.HookedDataStore
import io.github.victor_von_pooh.mlmobile.testing.MemoryDataStore
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** 複数の ML-Studio を保存する処理 (追加, 上書き, 上限, 切り替え, 削除, 前のバージョンの保存の読み込み) を確認する. */
class MultipleStudiosTest {
    private val dataStore = MemoryDataStore()
    private val cipher = FakeTokenCipher()
    private var forgot = 0
    private val store = ConnectionStore(dataStore, cipher, onForget = { forgot++ })

    private val home = Connection("http://home.example.ts.net:8000", "home-token")
    private val lab = Connection("http://lab.example.ts.net:8000", "lab-token")

    private fun urls(list: List<SavedStudio>) = list.map { it.url }

    @Test
    fun readsThePreviousSingleConnectionAsTheFirstStudio() = runTest {
        // 前のバージョンの保存の形 (url と暗号にしたトークンだけ) をそのまま置く
        val sealed = cipher.encrypt("home-token").encode()
        dataStore.edit {
            it[stringPreferencesKey("url")] = home.url
            it[stringPreferencesKey("token_encrypted")] = sealed
        }

        assertEquals(home, store.connection.first())
        assertEquals(listOf(SavedStudio(home.url, null, active = true)), store.studios.first())
    }

    @Test
    fun addingAnotherKeepsThePreviousOneAndMakesTheNewOneActive() = runTest {
        store.save(home, "家の Mac")
        store.save(lab, "研究室の Mac")

        assertEquals(lab, store.connection.first())
        assertEquals(
            listOf(SavedStudio(lab.url, "研究室の Mac", true), SavedStudio(home.url, "家の Mac", false)),
            store.studios.first(),
        )
        // 宛先が替わったので写真の履歴を消す
        assertEquals(1, forgot)
    }

    @Test
    fun firstSaveDoesNotForget() = runTest {
        store.save(home, "家の Mac")
        assertEquals(0, forgot)
    }

    @Test
    fun savingTheSameUrlOverwritesWithoutAddingAndKeepsSince() = runTest {
        store.save(home, "家の Mac")
        store.saveEventsSince(home, "2026-01-01T00:00:00Z")

        store.save(Connection(home.url, "new-token"), "家の Mac 2")

        assertEquals(Connection(home.url, "new-token"), store.connection.first())
        assertEquals(listOf(SavedStudio(home.url, "家の Mac 2", true)), store.studios.first())
        assertEquals("2026-01-01T00:00:00Z", store.eventsSince())
        assertEquals(0, forgot)
    }

    @Test
    fun savingAnOtherUrlThatIsKnownReusesItsEntry() = runTest {
        store.save(home, "家の Mac")
        store.save(lab, "研究室の Mac")

        store.save(Connection(home.url, "fresh"), null)

        assertEquals(Connection(home.url, "fresh"), store.connection.first())
        // 重ならず, 名前は引き継ぐ
        assertEquals(
            listOf(SavedStudio(home.url, "家の Mac", true), SavedStudio(lab.url, "研究室の Mac", false)),
            store.studios.first(),
        )
    }

    @Test
    fun refusesNewStudioOverTheLimitAndWritesNothing() = runTest {
        repeat(ConnectionStore.MAX_STUDIOS) { store.save(Connection("http://s$it.example.ts.net:8000", "t$it")) }
        val before = store.studios.first()
        val forgotBefore = forgot

        assertFalse(store.canSave("http://extra.example.ts.net:8000"))
        assertTrue(store.canSave("http://s0.example.ts.net:8000"))
        assertThrows(TooManyStudiosException::class.java) {
            kotlinx.coroutines.runBlocking { store.save(Connection("http://extra.example.ts.net:8000", "x")) }
        }

        assertEquals(before, store.studios.first())
        assertEquals(ConnectionStore.MAX_STUDIOS, before.size)
        assertEquals(forgotBefore, forgot)
        assertEquals("t${ConnectionStore.MAX_STUDIOS - 1}", store.connection.first()?.token)
    }

    @Test
    fun overwritingWorksEvenWhenFull() = runTest {
        repeat(ConnectionStore.MAX_STUDIOS) { store.save(Connection("http://s$it.example.ts.net:8000", "t$it")) }

        store.save(Connection("http://s0.example.ts.net:8000", "again"))

        assertEquals(ConnectionStore.MAX_STUDIOS, store.studios.first().size)
        assertEquals("again", store.connection.first()?.token)
    }

    @Test
    fun switchingSwapsTokensWithoutMixingAndForgets() = runTest {
        store.save(home, "家の Mac")
        store.save(lab, "研究室の Mac")
        forgot = 0

        assertEquals(SwitchResult.Switched, store.switchTo(home.url))

        assertEquals(home, store.connection.first())
        assertEquals(listOf(home.url, lab.url), urls(store.studios.first()))
        assertEquals(1, forgot)
        // 戻すと元のトークンに戻る (取り違えない)
        assertEquals(SwitchResult.Switched, store.switchTo(lab.url))
        assertEquals(lab, store.connection.first())
    }

    @Test
    fun switchingResetsSinceSoOldFinishesAreNotAnnounced() = runTest {
        store.save(home)
        store.save(lab)
        store.saveEventsSince(lab, "t1")

        store.switchTo(home.url)

        assertNull(store.eventsSince())
    }

    @Test
    fun switchingToActiveOrUnknownDoesNothing() = runTest {
        store.save(home)
        store.save(lab)
        forgot = 0

        assertEquals(SwitchResult.Switched, store.switchTo(lab.url))
        assertEquals(SwitchResult.NotFound, store.switchTo("http://none.example.ts.net:8000"))
        assertEquals(0, forgot)
        assertEquals(lab, store.connection.first())
    }

    @Test
    fun unreadableTargetIsDroppedOnPermanentFailureAndKeptOnTemporary() = runTest {
        store.save(home)
        store.save(lab)

        cipher.decryptFailsTemporarily = true
        assertEquals(SwitchResult.TemporarilyUnreadable, store.switchTo(home.url))
        cipher.decryptFailsTemporarily = false
        assertEquals(listOf(lab.url, home.url), urls(store.studios.first()))

        cipher.keyLost = true
        assertEquals(SwitchResult.Unreadable, store.switchTo(home.url))
        assertEquals(listOf(lab.url), urls(store.studios.first()))
    }

    @Test
    fun removingAnOtherStudioKeepsActiveAndDeletesItsToken() = runTest {
        store.save(home)
        store.save(lab)
        forgot = 0

        assertEquals(RemoveResult.Removed, store.remove(home.url))

        assertEquals(lab, store.connection.first())
        assertEquals(listOf(lab.url), urls(store.studios.first()))
        assertEquals(0, forgot)
        // トークンは平文でも暗号でもどこにも残らない
        val dump = dataStore.data.first().asMap().values.joinToString { it.toString() }
        assertFalse(dump.contains("home-token"))
        assertFalse(dump.contains("home.example"))
    }

    @Test
    fun removingActivePromotesTheNextOrEmpties() = runTest {
        store.save(home)
        store.save(lab)
        forgot = 0

        assertEquals(RemoveResult.SwitchedToOther(SavedStudio(lab.url, null, true), SavedStudio(home.url, null, true)), store.remove(lab.url))
        assertEquals(home, store.connection.first())
        assertEquals(1, forgot)

        assertEquals(RemoveResult.NoneLeft(SavedStudio(home.url, null, true)), store.remove(home.url))
        assertNull(store.connection.first())
        assertTrue(store.studios.first().isEmpty())
        assertEquals(2, forgot)
    }

    @Test
    fun removingActiveSkipsUnreadableOthersAndDropsThem() = runTest {
        store.save(home)
        store.save(lab)
        store.save(Connection("http://third.example.ts.net:8000", "third-token"))
        // 鍵が無くなると, 順に読める件が無い. 全て捨てて今使う件は無くなる
        cipher.keyLost = true

        val result = store.remove("http://third.example.ts.net:8000")

        assertTrue(result is RemoveResult.NoneLeft)
        assertTrue(store.studios.first().isEmpty())
    }

    @Test
    fun removingActiveKeepsTemporarilyUnreadableOthers() = runTest {
        store.save(home)
        store.save(lab)
        cipher.decryptFailsTemporarily = true

        val result = store.remove(lab.url)

        // 一時の失敗は捨てずに今使う件にする (後で読めるかもしれない)
        assertTrue(result is RemoveResult.SwitchedToOther)
        assertEquals(listOf(home.url), urls(store.studios.first()))
    }

    @Test
    fun clearRemovesOnlyTheActiveOne() = runTest {
        store.save(home)
        store.save(lab)

        store.clear()

        assertNull(store.connection.first())
        assertEquals(listOf(SavedStudio(home.url, null, false)), store.studios.first())
    }

    @Test
    fun othersAreStoredOnlyAsCipherText() = runTest {
        store.save(home)
        store.save(lab)

        val others = dataStore.data.first()[stringPreferencesKey("other_studios")]!!
        assertFalse(others.contains("home-token"))
        assertTrue(others.contains(home.url))
    }

    @Test
    fun brokenOthersFieldReadsAsEmptyWithoutBreakingActive() = runTest {
        store.save(home)
        dataStore.edit { it[stringPreferencesKey("other_studios")] = "{broken" }

        assertEquals(home, store.connection.first())
        assertEquals(listOf(home.url), urls(store.studios.first()))
    }

    @Test
    fun shortcutDoesNotRestoreAProblemOfThePreviousStudioAfterSwitching() = runTest {
        store.save(home)
        store.save(lab)
        val saved = io.github.victor_von_pooh.mlmobile.widget.WidgetProblem(
            "p1", "問題", io.github.victor_von_pooh.mlmobile.widget.connectionKeyOf(home.url),
        )
        // lab が今使う件なので, home で保存した問題は戻さない
        assertNull(io.github.victor_von_pooh.mlmobile.shortcut.restorableProblem(saved, store.connection.first()?.url))
        store.switchTo(home.url)
        assertEquals("p1", io.github.victor_von_pooh.mlmobile.shortcut.restorableProblem(saved, store.connection.first()?.url)?.id)
    }

    /**
     * 書き込みが済んだ直後に呼び元を取り消しても, [onForget] が最後まで呼ばれることを確認する.
     * [onForget] は取り消されると投げる作りにし, 守りが無いと最後まで呼ばれないことを確認できるようにした.
     */
    private fun runCancelledAfterEdit(prepare: suspend (ConnectionStore) -> Unit, action: suspend (ConnectionStore) -> Unit) =
        kotlinx.coroutines.test.runTest {
            val hooked = HookedDataStore()
            var forgotten = 0
            val target = ConnectionStore(hooked, cipher, onForget = {
                currentCoroutineContext().ensureActive()
                forgotten++
            })
            prepare(target)
            forgotten = 0
            lateinit var job: Job
            hooked.afterUpdate = { job.cancel() }
            // 代入の前に動き出さないよう, 遅らせて始める
            job = launch(start = CoroutineStart.LAZY) { action(target) }
            job.start()
            job.join()
            advanceUntilIdle()
            assertEquals(1, forgotten)
        }

    @Test
    fun saveForgetsEvenIfCancelledAfterEdit() = runCancelledAfterEdit(
        prepare = { it.save(home) },
        action = { it.save(lab) },
    )

    @Test
    fun switchToForgetsEvenIfCancelledAfterEdit() = runCancelledAfterEdit(
        prepare = { it.save(home); it.save(lab) },
        action = { it.switchTo(home.url) },
    )

    @Test
    fun removeForgetsEvenIfCancelledAfterEdit() = runCancelledAfterEdit(
        prepare = { it.save(home); it.save(lab) },
        action = { it.remove(lab.url) },
    )

    @Test
    fun clearForgetsEvenIfCancelledAfterEdit() = runCancelledAfterEdit(
        prepare = { it.save(home) },
        action = { it.clear() },
    )

    @Test
    fun identityChangesWithTheActiveStudioAndNeverForgets() = runTest {
        assertNull(store.identity())
        store.save(home, "家")
        val homeId = store.identity()
        store.save(lab, "研究室")
        val labId = store.identity()
        // タグは宛先と暗号文で決まり, トークンの平文は含まない. 読むだけでは履歴を消さない
        assertTrue(homeId != null && labId != null && homeId != labId)
        assertFalse(homeId!!.contains("home-token"))
        val forgotBefore = forgot
        store.identity()
        assertEquals(forgotBefore, forgot)
        store.switchTo(home.url)
        assertEquals(homeId.length, store.identity()!!.length)
    }
}
