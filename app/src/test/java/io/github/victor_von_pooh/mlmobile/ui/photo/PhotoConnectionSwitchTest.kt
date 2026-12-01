package io.github.victor_von_pooh.mlmobile.ui.photo

import io.github.victor_von_pooh.mlmobile.data.ApiProblem
import io.github.victor_von_pooh.mlmobile.data.ApiResult
import io.github.victor_von_pooh.mlmobile.data.Connection
import io.github.victor_von_pooh.mlmobile.data.ConnectionStore
import io.github.victor_von_pooh.mlmobile.data.PhotoBundle
import io.github.victor_von_pooh.mlmobile.data.PhotoClass
import io.github.victor_von_pooh.mlmobile.data.PhotoHistoryStore
import io.github.victor_von_pooh.mlmobile.data.PhotoPrediction
import io.github.victor_von_pooh.mlmobile.testing.FakeTokenCipher
import io.github.victor_von_pooh.mlmobile.testing.MemoryDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * 本物の [ConnectionStore] で `switchTo` と `remove` によりつなぐ先が替わったとき, 送り始めた接続のまま送り,
 * 前の ML-Studio の結果を出さず履歴にも書かないことを確かめる (替えると [ConnectionStore] が履歴を全て消す).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PhotoConnectionSwitchTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private val home = Connection("http://home.example.ts.net:8000", "home-token")
    private val lab = Connection("http://lab.example.ts.net:8000", "lab-token")
    private val prediction = PhotoPrediction("r1", "分類", classes = listOf(PhotoClass("丸", 0.9)))

    private val history by lazy { PhotoHistoryStore(File(folder.root, "history"), ioDispatcher = Dispatchers.Unconfined) }
    private val store by lazy {
        ConnectionStore(MemoryDataStore(), FakeTokenCipher(), onForget = { history.clearAll() })
    }
    private val uploadedWith = mutableListOf<Connection?>()

    private fun viewModel(onUpload: suspend () -> Unit): PhotoViewModel {
        val vm = PhotoViewModel(
            loadBundles = { ApiResult.Ok(listOf(PhotoBundle("b1", "分類", "image"))) },
            upload = { c, _, _ ->
                uploadedWith += c
                onUpload()
                ApiResult.Ok(prediction)
            },
            problemId = "p1",
            history = history,
            makeThumbnail = { it },
            workDispatcher = Dispatchers.Unconfined,
            currentConnection = { store.connection.first() },
            isConnectionUnreadable = { store.hasUnreadableSaved() },
        )
        vm.refresh()
        return vm
    }

    private val ready = suspend { PrepareResult.Ready(byteArrayOf(1)) }

    @Test
    fun switchToWhileSendingDropsTheResultAndHistory() = runTest {
        store.save(home, "家")
        store.save(lab, "研究室")
        store.switchTo(home.url)
        val vm = viewModel { store.switchTo(lab.url) }

        vm.submit(ready)

        // 送ったのは始めたときの接続. 替わった後の結果は出さず, 履歴も空
        assertEquals(listOf<Connection?>(home), uploadedWith)
        assertEquals(PhotoSend.Failed(ApiProblem.NoConnection), vm.send.value)
        assertTrue(history.observe("p1").first().isEmpty())
    }

    @Test
    fun removeActiveWhileBatchSendingStopsAndWritesNoHistory() = runTest {
        store.save(home, "家")
        store.save(lab, "研究室")
        val vm = viewModel { store.remove(lab.url) }

        vm.submitBatch(listOf(ready, ready, ready))

        val batch = (vm.send.value as PhotoSend.Batch).batch
        assertEquals(ApiProblem.NoConnection, batch.stoppedBy)
        assertEquals(listOf<Connection?>(lab), uploadedWith)
        assertEquals(0, batch.items.size)
        assertTrue(history.observe("p1").first().isEmpty())
    }

    @Test
    fun switchToWhilePreparingNeverSendsToTheNewStudio() = runTest {
        store.save(home, "家")
        store.save(lab, "研究室")
        val vm = viewModel { }

        vm.submit { store.switchTo(home.url); PrepareResult.Ready(byteArrayOf(1)) }

        assertTrue(uploadedWith.isEmpty())
        assertEquals(PhotoSend.Failed(ApiProblem.NoConnection), vm.send.value)
    }
}
