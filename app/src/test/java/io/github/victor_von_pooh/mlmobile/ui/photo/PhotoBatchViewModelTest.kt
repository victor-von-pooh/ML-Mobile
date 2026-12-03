package io.github.victor_von_pooh.mlmobile.ui.photo

import io.github.victor_von_pooh.mlmobile.data.ApiProblem
import io.github.victor_von_pooh.mlmobile.data.ApiResult
import io.github.victor_von_pooh.mlmobile.data.Connection
import io.github.victor_von_pooh.mlmobile.data.PhotoBundle
import io.github.victor_von_pooh.mlmobile.data.PhotoClass
import io.github.victor_von_pooh.mlmobile.data.PhotoHistoryStore
import io.github.victor_von_pooh.mlmobile.data.PhotoHistoryEntry
import io.github.victor_von_pooh.mlmobile.data.PhotoPrediction
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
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
import java.io.IOException

/** 複数枚を 1 枚ずつ順に送る流れの確認. */
@OptIn(ExperimentalCoroutinesApi::class)
class PhotoBatchViewModelTest {
    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private val bundles = listOf(PhotoBundle("b1", "図形の分類", "image"))
    private fun prediction(label: String) = PhotoPrediction(id = label, bundle = "図形の分類", classes = listOf(PhotoClass(label, 0.9)))

    /** 写真 [n] 枚分の縮小する処理. 中身の 1 バイト目が写真の番号 (1 から). */
    private fun photos(n: Int): List<suspend () -> PrepareResult> =
        (1..n).map { i -> suspend { PrepareResult.Ready(byteArrayOf(i.toByte())) } }

    /** 送るときに渡された接続の記録. */
    private val uploadedWith = mutableListOf<Connection?>()

    private fun create(
        connection: () -> Connection? = { null },
        identity: suspend () -> String? = { connection()?.let { "${it.url}|${it.token}" } },
        history: PhotoHistoryStore? = null,
        makeThumbnail: (ByteArray) -> ByteArray? = { it },
        upload: suspend (String, ByteArray) -> ApiResult<PhotoPrediction>,
    ): PhotoViewModel {
        val viewModel = PhotoViewModel(
            loadBundles = { ApiResult.Ok(bundles) },
            upload = { c, b, j ->
                uploadedWith += c
                upload(b, j)
            },
            problemId = "p1",
            history = history,
            makeThumbnail = makeThumbnail,
            workDispatcher = Dispatchers.Unconfined,
            currentConnection = { connection() },
            currentIdentity = { identity() },
            busyRetryMillis = 0,
        )
        viewModel.refresh()
        return viewModel
    }

    private fun PhotoViewModel.batch(): PhotoBatch = (send.value as PhotoSend.Batch).batch

    @Test
    fun sendsPhotosOneByOneInOrder() = runTest {
        var active = 0
        var maxActive = 0
        val order = mutableListOf<Int>()
        val viewModel = create { _, jpeg ->
            active++
            maxActive = maxOf(maxActive, active)
            order += jpeg[0].toInt()
            active--
            ApiResult.Ok(prediction("丸${jpeg[0]}"))
        }

        assertTrue(viewModel.submitBatch(photos(3)))

        assertEquals(listOf(1, 2, 3), order)
        assertEquals(1, maxActive)
        val batch = viewModel.batch()
        assertFalse(batch.running)
        assertEquals(3, batch.doneCount)
        assertEquals(listOf(1, 2, 3), batch.items.map { it.number })
        assertNull(batch.stoppedBy)
        assertFalse(viewModel.send.value.busy)
    }

    @Test
    fun waitsForEachResultBeforeSendingNext() = runTest {
        val gates = List(2) { CompletableDeferred<Unit>() }
        val order = mutableListOf<Int>()
        val viewModel = create { _, jpeg ->
            val n = jpeg[0].toInt()
            order += n
            gates[n - 1].await()
            ApiResult.Ok(prediction("丸"))
        }

        viewModel.submitBatch(photos(2))

        // 1 枚目の結果が届くまで 2 枚目は送らず, 進捗は「1 / 2」
        assertEquals(listOf(1), order)
        assertEquals(1, viewModel.batch().currentNumber)
        assertTrue(viewModel.send.value.busy)
        // 送っている間は別の写真を受け付けない
        assertFalse(viewModel.submitBatch(photos(2)))

        gates[0].complete(Unit)
        assertEquals(listOf(1, 2), order)
        assertEquals(2, viewModel.batch().currentNumber)
        gates[1].complete(Unit)
        assertFalse(viewModel.batch().running)
    }

    @Test
    fun cancelKeepsFinishedResultsAndSendsNoMore() = runTest {
        val gate = CompletableDeferred<Unit>()
        val order = mutableListOf<Int>()
        val viewModel = create { _, jpeg ->
            order += jpeg[0].toInt()
            if (jpeg[0].toInt() == 2) gate.await()
            ApiResult.Ok(prediction("丸"))
        }

        viewModel.submitBatch(photos(4))
        viewModel.cancelBatch()
        gate.complete(Unit)

        assertEquals(listOf(1, 2), order)
        val batch = viewModel.batch()
        assertTrue(batch.cancelled)
        assertFalse(batch.running)
        assertEquals(listOf(1), batch.items.map { it.number })
        assertEquals(3, batch.remaining)
        // やめた後は次の写真を選べる
        assertFalse(viewModel.send.value.busy)
        assertTrue(viewModel.submitBatch(photos(2)))
    }

    @Test
    fun continuesAfterPerPhotoFailure() = runTest {
        val viewModel = create { _, jpeg ->
            when (jpeg[0].toInt()) {
                2 -> ApiResult.Failed(ApiProblem.UnexpectedStatus(413))
                else -> ApiResult.Ok(prediction("丸"))
            }
        }

        viewModel.submitBatch(
            listOf(
                suspend { PrepareResult.Ready(byteArrayOf(1)) },
                suspend { PrepareResult.Ready(byteArrayOf(2)) },
                suspend { PrepareResult.Failed(PrepareFailure.Unreadable) },
                suspend { PrepareResult.Ready(byteArrayOf(4)) },
            ),
        )

        val batch = viewModel.batch()
        assertFalse(batch.running)
        assertNull(batch.stoppedBy)
        assertEquals(listOf(1, 2, 3, 4), batch.items.map { it.number })
        assertTrue(batch.items[0].outcome is BatchOutcome.Done)
        assertEquals(BatchOutcome.Failed(ApiProblem.UnexpectedStatus(413)), batch.items[1].outcome)
        assertEquals(BatchOutcome.Rejected(PrepareFailure.Unreadable), batch.items[2].outcome)
        assertTrue(batch.items[3].outcome is BatchOutcome.Done)
        assertEquals(2, batch.doneCount)
    }

    @Test
    fun stopsAtTooManyRequests() = runTest {
        val order = mutableListOf<Int>()
        val viewModel = create { _, jpeg ->
            order += jpeg[0].toInt()
            if (jpeg[0].toInt() == 2) ApiResult.Failed(ApiProblem.TooManyFailures) else ApiResult.Ok(prediction("丸"))
        }

        viewModel.submitBatch(photos(5))

        // 429 の写真は 1 回だけ送り直し (2 が 2 回), それでも 429 なら止めて続きは送らない
        assertEquals(listOf(1, 2, 2), order)
        val batch = viewModel.batch()
        assertEquals(ApiProblem.TooManyFailures, batch.stoppedBy)
        assertFalse(batch.running)
        // 止めた写真は理由つきで一覧に残り, 送っていないのは残りの 3 枚
        assertEquals(listOf(1, 2), batch.items.map { it.number })
        assertEquals(BatchOutcome.Failed(ApiProblem.TooManyFailures), batch.items[1].outcome)
        assertEquals(3, batch.remaining)
    }

    @Test
    fun retriesOnceWhenBusyThenContinues() = runTest {
        var tries = 0
        val viewModel = create { _, _ ->
            tries++
            if (tries == 1) ApiResult.Failed(ApiProblem.TooManyFailures) else ApiResult.Ok(prediction("丸"))
        }

        viewModel.submitBatch(photos(2))

        assertEquals(3, tries)
        assertEquals(2, viewModel.batch().doneCount)
        assertNull(viewModel.batch().stoppedBy)
    }

    @Test
    fun stopsAndRecordsNothingWhenConnectionChanges() = runTest {
        var connection: Connection? = Connection("https://a.ts.net", "t1")
        val order = mutableListOf<Int>()
        val viewModel = create(connection = { connection }) { _, jpeg ->
            order += jpeg[0].toInt()
            // 1 枚目を送っている間に, 接続先が替わる
            connection = Connection("https://b.ts.net", "t2")
            ApiResult.Ok(prediction("丸"))
        }

        viewModel.submitBatch(photos(3))

        // 替わった後の結果は表示せず, 続きも送らない
        assertEquals(listOf(1), order)
        val batch = viewModel.batch()
        assertEquals(ApiProblem.NoConnection, batch.stoppedBy)
        assertEquals(0, batch.items.size)
        assertEquals(3, batch.remaining)
    }

    @Test
    fun singlePhotoDropsResultWhenConnectionChanges() = runTest {
        var connection: Connection? = Connection("https://a.ts.net", "t1")
        val viewModel = create(connection = { connection }) { _, _ ->
            connection = null
            ApiResult.Ok(prediction("丸"))
        }

        viewModel.submit { PrepareResult.Ready(byteArrayOf(1)) }

        assertEquals(PhotoSend.Failed(ApiProblem.NoConnection), viewModel.send.value)
    }

    private val a = Connection("https://a.ts.net", "t1")
    private val b = Connection("https://b.ts.net", "t2")

    @get:Rule
    val folder = TemporaryFolder()

    private fun store() = PhotoHistoryStore(File(folder.root, "history"), ioDispatcher = Dispatchers.Unconfined)

    @Test
    fun sendsWithConnectionTakenAtStartEvenIfChangedWhilePreparing() = runTest {
        var connection: Connection? = a
        val viewModel = create(connection = { connection }) { _, _ -> ApiResult.Ok(prediction("丸")) }

        // 1 枚目を縮小している間に, 接続先が替わる. 新しい ML-Studio へは何も届かない
        viewModel.submitBatch(listOf(suspend { connection = b; PrepareResult.Ready(byteArrayOf(1)) }, suspend { PrepareResult.Ready(byteArrayOf(2)) }))

        assertTrue(uploadedWith.none { it == b })
        assertEquals(ApiProblem.NoConnection, viewModel.batch().stoppedBy)
    }

    @Test
    fun singlePhotoChangedWhilePreparingIsNotSent() = runTest {
        var connection: Connection? = a
        val viewModel = create(connection = { connection }) { _, _ -> ApiResult.Ok(prediction("丸")) }

        viewModel.submit { connection = b; PrepareResult.Ready(byteArrayOf(1)) }

        assertTrue(uploadedWith.isEmpty())
        assertEquals(PhotoSend.Failed(ApiProblem.NoConnection), viewModel.send.value)
    }

    @Test
    fun doesNotRetryBusyWhenConnectionChangesWhileWaiting() = runTest {
        var connection: Connection? = a
        var tries = 0
        val viewModel = create(connection = { connection }) { _, _ ->
            tries++
            // 429 を受けた後, 待っている間に接続先が替わる
            connection = b
            ApiResult.Failed(ApiProblem.TooManyFailures)
        }

        viewModel.submitBatch(photos(2))

        assertEquals(1, tries)
        assertEquals(listOf<Connection?>(a), uploadedWith)
        assertEquals(ApiProblem.NoConnection, viewModel.batch().stoppedBy)
    }

    @Test
    fun resendKeepsOriginalConnection() = runTest {
        var tries = 0
        val viewModel = create(connection = { a }) { _, _ ->
            tries++
            if (tries == 1) ApiResult.Failed(ApiProblem.Unreachable) else ApiResult.Ok(prediction("丸"))
        }

        viewModel.submit { PrepareResult.Ready(byteArrayOf(1)) }
        viewModel.resend()

        assertEquals(listOf<Connection?>(a, a), uploadedWith)
        assertTrue(viewModel.send.value is PhotoSend.Done)
    }

    @Test
    fun doesNotWriteHistoryOfOldConnectionAfterItChanged() = runTest {
        var connection: Connection? = a
        val history = store()
        // 結果を受けた後, 履歴に書く直前 (縮小画像を作る間) に接続先が替わる
        val viewModel = create(connection = { connection }, history = history, makeThumbnail = { connection = b; it }) { _, _ ->
            ApiResult.Ok(prediction("丸"))
        }

        viewModel.submit { PrepareResult.Ready(byteArrayOf(1)) }

        assertTrue(history.observe("p1").first().isEmpty())
    }

    @Test
    fun writesHistoryWhenConnectionIsSame() = runTest {
        val history = store()
        val viewModel = create(connection = { a }, history = history) { _, _ -> ApiResult.Ok(prediction("丸")) }

        viewModel.submitBatch(photos(2))

        assertEquals(2, history.observe("p1").first().size)
    }

    @Test
    fun storeAddIfSkipsWhenNotAllowedAndClearAllDropsOlder() = runTest {
        val history = store()
        val entry = PhotoHistoryEntry(id = "", problemId = "p1", problemName = "n", bundleId = "b1", savedAtMillis = 1)

        assertNull(history.addIf(entry, null) { false })
        assertTrue(history.observe("p1").first().isEmpty())
        history.addIf(entry, null) { true }
        history.clearAll()
        // 接続先を替えた後の「全て消す」の後に, 前の結果を追加できない (追加する側が先に比べるため)
        assertNull(history.addIf(entry, null) { false })
        assertTrue(history.observe("p1").first().isEmpty())
    }

    @Test
    fun failingIdentityReadDoesNotStopSending() = runTest {
        // タグの読み込みが入出力の失敗でも, 落ちず, 替わったとは見なさない
        var n = 0
        val viewModel = create(connection = { a }, identity = { if (n++ == 0) "a" else throw IOException("読めない") }) { _, _ ->
            ApiResult.Ok(prediction("丸"))
        }
        viewModel.submitBatch(photos(2))
        assertNull(viewModel.batch().stoppedBy)
        assertEquals(2, viewModel.batch().doneCount)
    }

    @Test
    fun clearAllRunsAfterHistoryWriteThatWasInsideTheLock() = runTest(UnconfinedTestDispatcher()) {
        val history = store()
        val entry = PhotoHistoryEntry(id = "", problemId = "p1", problemName = "n", bundleId = "b1", savedAtMillis = 1)
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        // 書き込みの順番待ちの中で止まっている間に「全て消す」が来ても, 順番を待って, 書いた後に消す (替えた後に古い結果が残らない)
        val writer = launch { history.addIf(entry, null) { gate.await(); true } }
        val clearer = launch { history.clearAll() }
        assertTrue(history.observe("p1").first().isEmpty())
        gate.complete(Unit)
        writer.join()
        clearer.join()
        assertTrue(history.observe("p1").first().isEmpty())
    }

    @Test
    fun rejectedPhotoResetsTroubleCount() = runTest {
        val viewModel = create { _, jpeg ->
            if (jpeg[0].toInt() == 1 || jpeg[0].toInt() == 3) ApiResult.Failed(ApiProblem.Unreachable) else ApiResult.Ok(prediction("丸"))
        }

        viewModel.submitBatch(
            listOf(
                suspend { PrepareResult.Ready(byteArrayOf(1)) },
                suspend { PrepareResult.Failed(PrepareFailure.Unreadable) },
                suspend { PrepareResult.Ready(byteArrayOf(3)) },
            ),
        )

        // 不調の間に端末で弾いた写真があれば, 続いたとは数えない
        assertNull(viewModel.batch().stoppedBy)
        assertEquals(3, viewModel.batch().items.size)
    }

    @Test
    fun stopsWhenStudioTroubleRepeats() = runTest {
        val order = mutableListOf<Int>()
        val viewModel = create { _, jpeg ->
            order += jpeg[0].toInt()
            ApiResult.Failed(ApiProblem.ServerError(502))
        }

        viewModel.submitBatch(photos(5))

        // 1 回目の不調は一覧に残して続け, 2 回続いたら止める (止めた写真も理由つきで一覧に残る)
        assertEquals(listOf(1, 2), order)
        val batch = viewModel.batch()
        assertEquals(ApiProblem.ServerError(502), batch.stoppedBy)
        assertEquals(listOf(1, 2), batch.items.map { it.number })
        assertEquals(3, batch.remaining)
    }

    @Test
    fun troubleCountResetsAfterSuccess() = runTest {
        val viewModel = create { _, jpeg ->
            if (jpeg[0].toInt() % 2 == 1) ApiResult.Failed(ApiProblem.Unreachable) else ApiResult.Ok(prediction("丸"))
        }

        viewModel.submitBatch(photos(4))

        val batch = viewModel.batch()
        assertNull(batch.stoppedBy)
        assertEquals(4, batch.items.size)
    }

    @Test
    fun stopsAtOnceWhenConnectionNeedsReview() = runTest {
        val order = mutableListOf<Int>()
        val viewModel = create { _, jpeg ->
            order += jpeg[0].toInt()
            ApiResult.Failed(ApiProblem.Unauthorized)
        }

        viewModel.submitBatch(photos(3))

        assertEquals(listOf(1), order)
        assertEquals(ApiProblem.Unauthorized, viewModel.batch().stoppedBy)
    }

    @Test
    fun capsAtMaxPhotosAndNeedsBundle() = runTest {
        val order = mutableListOf<Int>()
        val viewModel = create { _, jpeg ->
            order += jpeg[0].toInt()
            ApiResult.Ok(prediction("丸"))
        }

        viewModel.submitBatch(photos(PhotoViewModel.MAX_PHOTOS + 3))
        assertEquals(PhotoViewModel.MAX_PHOTOS, viewModel.batch().total)
        assertEquals(PhotoViewModel.MAX_PHOTOS, order.size)

        var prepared = false
        val noBundle = PhotoViewModel(loadBundles = { ApiResult.Ok(emptyList()) }, upload = { _, _, _ -> error("送らない") })
        noBundle.refresh()
        assertFalse(noBundle.submitBatch(listOf(suspend { prepared = true; PrepareResult.Ready(byteArrayOf(1)) })))
        assertFalse(prepared)
    }

    @Test
    fun failureKindsFollowStudioAnswers() {
        assertEquals(BatchFailureKind.Stop, batchFailureKind(ApiProblem.TooManyFailures))
        assertEquals(BatchFailureKind.Stop, batchFailureKind(ApiProblem.NotFound))
        assertEquals(BatchFailureKind.PerPhoto, batchFailureKind(ApiProblem.UnexpectedStatus(400)))
        assertEquals(BatchFailureKind.PerPhoto, batchFailureKind(ApiProblem.UnexpectedStatus(413)))
        assertEquals(BatchFailureKind.Trouble, batchFailureKind(ApiProblem.TimedOut))
        assertEquals(BatchFailureKind.Trouble, batchFailureKind(ApiProblem.ServerError(500)))
    }
}
