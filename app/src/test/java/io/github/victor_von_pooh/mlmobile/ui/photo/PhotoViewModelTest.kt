package io.github.victor_von_pooh.mlmobile.ui.photo

import io.github.victor_von_pooh.mlmobile.data.ApiProblem
import io.github.victor_von_pooh.mlmobile.data.ApiResult
import io.github.victor_von_pooh.mlmobile.data.PhotoBundle
import io.github.victor_von_pooh.mlmobile.data.PhotoClass
import io.github.victor_von_pooh.mlmobile.data.PhotoHeldVerdict
import io.github.victor_von_pooh.mlmobile.data.PhotoHistoryStore
import io.github.victor_von_pooh.mlmobile.data.PhotoPrediction
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** 写真で推論の ViewModel を確認する. viewModelScope はテストのスレッドに差し替える. */
@OptIn(ExperimentalCoroutinesApi::class)
class PhotoViewModelTest {
    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private val bundles = listOf(PhotoBundle("b1", "図形の分類", "image"), PhotoBundle("b2", "学習済みの分類", "ready"))
    private val prediction = PhotoPrediction(
        id = "r1", bundle = "図形の分類", classes = listOf(PhotoClass("丸", 0.9), PhotoClass("四角", 0.1)),
        conclusion = "丸です",
    )
    private val photo = byteArrayOf(1, 2, 3)

    /** 送った (パッケージ, 中身) を記録して決めた応答を返す ViewModel を作る. 一覧は読み済みにする. */
    private fun create(
        sent: MutableList<Pair<String, ByteArray>> = mutableListOf(),
        upload: suspend (String, ByteArray) -> ApiResult<PhotoPrediction> = { _, _ -> ApiResult.Ok(prediction) },
    ): PhotoViewModel {
        val viewModel = PhotoViewModel(
            loadBundles = { ApiResult.Ok(bundles) },
            upload = { _, bundle, jpeg ->
                sent += bundle to jpeg
                upload(bundle, jpeg)
            },
        )
        viewModel.refresh()
        return viewModel
    }

    private val ready = PrepareResult.Ready(byteArrayOf(1, 2, 3))

    @Test
    fun startsIdleAndLoadsBundles() = runTest {
        val viewModel = create()

        assertEquals(PhotoSend.Idle, viewModel.send.value)
        assertEquals(bundles, viewModel.bundles.value.value)
        assertNull(viewModel.selectedBundle.value)
    }

    @Test
    fun sendsPreparedPhotoToFirstBundleByDefault() = runTest {
        val sent = mutableListOf<Pair<String, ByteArray>>()
        val viewModel = create(sent)

        viewModel.submit { ready }

        assertEquals(prediction, (viewModel.send.value as PhotoSend.Done).prediction)
        assertEquals(listOf("b1"), sent.map { it.first })
        assertTrue(photo.contentEquals(sent.single().second))
    }

    @Test
    fun sendsToSelectedBundle() = runTest {
        val sent = mutableListOf<Pair<String, ByteArray>>()
        val viewModel = create(sent)

        viewModel.selectBundle("b2")
        viewModel.submit { ready }

        assertEquals("b2", sent.single().first)
        assertEquals("b2", viewModel.selectedBundle.value)
    }

    @Test
    fun doesNothingWithoutBundles() = runTest {
        var prepared = false
        val viewModel = PhotoViewModel(loadBundles = { ApiResult.Ok(emptyList()) }, upload = { _, _, _ -> error("送らない") })
        viewModel.refresh()

        assertFalse(viewModel.submit { prepared = true; ready })

        assertFalse(prepared)
        assertEquals(PhotoSend.Idle, viewModel.send.value)
    }

    @Test
    fun rejectsPhotoThatCannotBePrepared() = runTest {
        val sent = mutableListOf<Pair<String, ByteArray>>()
        val viewModel = create(sent)

        viewModel.submit { PrepareResult.Failed(PrepareFailure.TooLarge) }

        assertEquals(PhotoSend.Rejected(PrepareFailure.TooLarge), viewModel.send.value)
        assertTrue(sent.isEmpty())
        // 別の写真を選べば進める
        viewModel.submit { ready }
        assertEquals(prediction, (viewModel.send.value as PhotoSend.Done).prediction)
    }

    @Test
    fun treatsUnexpectedPrepareExceptionAsUnreadable() = runTest {
        val viewModel = create()

        viewModel.submit { error("想定外") }

        assertEquals(PhotoSend.Rejected(PrepareFailure.Unreadable), viewModel.send.value)
    }

    @Test
    fun ignoresSecondPhotoWhileSending() = runTest {
        val gate = CompletableDeferred<Unit>()
        val sent = mutableListOf<Pair<String, ByteArray>>()
        val viewModel = create(sent) { _, _ -> gate.await(); ApiResult.Ok(prediction) }

        assertTrue(viewModel.submit { ready })
        assertEquals(PhotoSend.Sending, viewModel.send.value)
        assertTrue(viewModel.send.value.busy)

        // 送っている間は, 2 枚目もパッケージの選び直しも送り直しも受け付けない
        var secondPrepared = false
        // 受け付けなかったときは偽が返る (呼んだ側が一時の写真を消す)
        assertFalse(viewModel.submit { secondPrepared = true; ready })
        viewModel.selectBundle("b2")
        viewModel.resend()
        assertFalse(secondPrepared)
        assertNull(viewModel.selectedBundle.value)
        assertEquals(1, sent.size)

        gate.complete(Unit)
        assertEquals(prediction, (viewModel.send.value as PhotoSend.Done).prediction)
        assertEquals(1, sent.size)
    }

    @Test
    fun ignoresSecondPhotoWhilePreparing() = runTest {
        val gate = CompletableDeferred<Unit>()
        val sent = mutableListOf<Pair<String, ByteArray>>()
        val viewModel = create(sent)

        viewModel.submit { gate.await(); ready }
        assertEquals(PhotoSend.Preparing, viewModel.send.value)
        var secondPrepared = false
        viewModel.submit { secondPrepared = true; ready }
        assertFalse(secondPrepared)

        gate.complete(Unit)
        assertEquals(prediction, (viewModel.send.value as PhotoSend.Done).prediction)
        assertEquals(1, sent.size)
    }

    @Test
    fun resendsSamePhotoAfterRetryableFailure() = runTest {
        val answers = ArrayDeque(
            listOf<ApiResult<PhotoPrediction>>(ApiResult.Failed(ApiProblem.Unreachable), ApiResult.Ok(prediction)),
        )
        val sent = mutableListOf<Pair<String, ByteArray>>()
        val viewModel = create(sent) { _, _ -> answers.removeFirst() }

        viewModel.submit { ready }
        assertEquals(PhotoSend.Failed(ApiProblem.Unreachable), viewModel.send.value)

        // 同じ写真を同じパッケージに送り直す (写真を選び直さない)
        viewModel.resend()

        assertEquals(prediction, (viewModel.send.value as PhotoSend.Done).prediction)
        assertEquals(listOf("b1", "b1"), sent.map { it.first })
        assertTrue(sent[0].second.contentEquals(sent[1].second))
        // 送り終えたら, 送り直す写真は捨てる
        viewModel.resend()
        assertEquals(2, sent.size)
    }

    @Test
    fun dropsPhotoWhenResendCannotHelp() = runTest {
        val sent = mutableListOf<Pair<String, ByteArray>>()
        val viewModel = create(sent) { _, _ -> ApiResult.Failed(ApiProblem.UnexpectedStatus(413)) }

        viewModel.submit { ready }
        assertEquals(PhotoSend.Failed(ApiProblem.UnexpectedStatus(413)), viewModel.send.value)

        // 大きすぎるなどは送り直しても同じなので, 送り直しは何もしない
        viewModel.resend()
        assertEquals(1, sent.size)
        assertEquals(PhotoSend.Failed(ApiProblem.UnexpectedStatus(413)), viewModel.send.value)
    }

    @Test
    fun turnsUnexpectedUploadExceptionIntoUnreachable() = runTest {
        val viewModel = create { _, _ -> error("想定外") }

        viewModel.submit { ready }

        assertEquals(PhotoSend.Failed(ApiProblem.Unreachable), viewModel.send.value)
    }

    @Test
    fun reportsRejectionFromScreen() = runTest {
        val viewModel = create()

        viewModel.reject(PrepareFailure.NoCamera)

        assertEquals(PhotoSend.Rejected(PrepareFailure.NoCamera), viewModel.send.value)
    }

    @Test
    fun clearsPreviousResultWhenNextPhotoStarts() = runTest {
        val gate = CompletableDeferred<Unit>()
        var calls = 0
        val viewModel = create { _, _ -> if (++calls == 2) gate.await(); ApiResult.Ok(prediction) }
        viewModel.submit { ready }
        assertEquals(prediction, (viewModel.send.value as PhotoSend.Done).prediction)

        viewModel.submit { ready }

        // 2 枚目の間は, 前の結果でなく「送っている」を表示する
        assertEquals(PhotoSend.Sending, viewModel.send.value)
        gate.complete(Unit)
    }

    // 履歴

    @get:Rule
    val folder = TemporaryFolder()

    private fun historyStore() = PhotoHistoryStore(File(folder.root, "history"), limitPerProblem = 2, ioDispatcher = Dispatchers.Unconfined)

    private fun withHistory(store: PhotoHistoryStore, upload: suspend (String, ByteArray) -> ApiResult<PhotoPrediction> = { _, _ -> ApiResult.Ok(prediction) }): PhotoViewModel {
        val viewModel = PhotoViewModel(
            loadBundles = { ApiResult.Ok(bundles) },
            upload = { _, bundle, jpeg -> upload(bundle, jpeg) },
            problemId = "p1",
            history = store,
            makeThumbnail = { byteArrayOf(7, 7) },
            now = { 1_000L },
            workDispatcher = Dispatchers.Unconfined,
        )
        viewModel.updateProblemName("図形の仕分け")
        viewModel.refresh()
        return viewModel
    }

    /** 今の履歴. 保存は呼んだスレッドのまま動くので, 待たずに読める. */
    private suspend fun awaitHistory(store: PhotoHistoryStore, count: Int) =
        store.observe("p1").first().also { assertEquals(count, it.size) }

    @Test
    fun recordsHistoryAfterSuccessfulInference() = runTest {
        val store = historyStore()
        val viewModel = withHistory(store)

        viewModel.submit { ready }

        val entry = awaitHistory(store, 1).single()
        assertEquals("p1", entry.problemId)
        assertEquals("図形の仕分け", entry.problemName)
        assertEquals("b1", entry.bundleId)
        assertEquals("図形の分類", entry.bundleName)
        assertEquals(1_000L, entry.savedAtMillis)
        // 共有の文に使う時刻は履歴に残す時刻と同じ値
        assertEquals(1_000L, (viewModel.send.value as PhotoSend.Done).finishedAtMillis)
        assertEquals(prediction.classes, entry.classes)
        assertEquals("丸です", entry.conclusion)
        assertNull(entry.heldVerdict)
        assertTrue(byteArrayOf(7, 7).contentEquals(store.thumbnail(entry.id)))
    }

    @Test
    fun recordsRedVerdictInHistory() = runTest {
        val store = historyStore()
        val red = PhotoPrediction(
            id = "r2", bundle = "図形の分類",
            experimentVerdictJson = Json.parseToJsonElement("""{"level": "bad", "reason": "見出し", "text": "1 文"}"""),
        )
        val viewModel = withHistory(store) { _, _ -> ApiResult.Ok(red) }

        viewModel.submit { ready }

        val entry = awaitHistory(store, 1).single()
        assertEquals(PhotoHeldVerdict("見出し", "1 文"), entry.heldVerdict)
        assertEquals(emptyList<PhotoClass>(), entry.classes)
        assertNull(entry.conclusion)
    }

    @Test
    fun doesNotRecordClassesAndConclusionForRedResultEvenIfGiven() = runTest {
        val store = historyStore()
        val red = prediction.copy(experimentVerdictJson = Json.parseToJsonElement("""{"level": "bad", "reason": "見出し"}"""))
        val viewModel = withHistory(store) { _, _ -> ApiResult.Ok(red) }

        viewModel.submit { ready }

        val entry = awaitHistory(store, 1).single()
        assertEquals(PhotoHeldVerdict("見出し", null), entry.heldVerdict)
        assertEquals(emptyList<PhotoClass>(), entry.classes)
        assertNull(entry.conclusion)
    }

    @Test
    fun keepsOnlyNewestWithinLimit() = runTest {
        val store = historyStore()
        val viewModel = withHistory(store)

        repeat(3) {
            viewModel.submit { ready }
            awaitHistory(store, minOf(it + 1, 2))
        }

        assertEquals(2, store.observe("p1").first().size)
    }

    @Test
    fun doesNotRecordFailures() = runTest {
        val store = historyStore()
        val viewModel = withHistory(store) { _, _ -> ApiResult.Failed(ApiProblem.Unreachable) }

        viewModel.submit { ready }

        assertTrue(viewModel.send.value is PhotoSend.Failed)
        assertTrue(store.observe("p1").first().isEmpty())
    }

    @Test
    fun deletesAndClearsHistory() = runTest {
        val store = historyStore()
        val viewModel = withHistory(store)
        viewModel.submit { ready }
        val saved = awaitHistory(store, 1).single()

        viewModel.deleteHistory(saved.id)
        awaitHistory(store, 0)

        viewModel.submit { ready }
        awaitHistory(store, 1)
        viewModel.clearHistory()
        awaitHistory(store, 0)
    }

    @Test
    fun showsResultEvenWhenHistoryCannotBeWritten() = runTest {
        // 履歴の置き場所をファイルにして, 書けないようにする
        val blocked = folder.newFile("blocked")
        val viewModel = withHistory(PhotoHistoryStore(File(blocked, "history"), ioDispatcher = Dispatchers.Unconfined))

        viewModel.submit { ready }

        assertEquals(prediction, (viewModel.send.value as PhotoSend.Done).prediction)
    }
}
