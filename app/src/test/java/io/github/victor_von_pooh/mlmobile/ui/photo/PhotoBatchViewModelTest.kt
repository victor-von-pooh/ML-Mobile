package io.github.victor_von_pooh.mlmobile.ui.photo

import io.github.victor_von_pooh.mlmobile.data.ApiProblem
import io.github.victor_von_pooh.mlmobile.data.ApiResult
import io.github.victor_von_pooh.mlmobile.data.PhotoBundle
import io.github.victor_von_pooh.mlmobile.data.PhotoClass
import io.github.victor_von_pooh.mlmobile.data.PhotoPrediction
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
import org.junit.Test

/** 複数枚を 1 枚ずつ順に送る流れの確かめ. */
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

    /** 写真 [n] 枚分の縮める処理. 中身の 1 バイト目が写真の番号 (1 から). */
    private fun photos(n: Int): List<suspend () -> PrepareResult> =
        (1..n).map { i -> suspend { PrepareResult.Ready(byteArrayOf(i.toByte())) } }

    private fun create(upload: suspend (String, ByteArray) -> ApiResult<PhotoPrediction>): PhotoViewModel {
        val viewModel = PhotoViewModel(
            loadBundles = { ApiResult.Ok(bundles) },
            upload = upload,
            makeThumbnail = { it },
            workDispatcher = Dispatchers.Unconfined,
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

        // 1 枚目の結果が出るまで 2 枚目は送らず, 進みは「1 / 2」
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

        // 429 の写真で止め, 続きは送らない
        assertEquals(listOf(1, 2), order)
        val batch = viewModel.batch()
        assertEquals(ApiProblem.TooManyFailures, batch.stoppedBy)
        assertFalse(batch.running)
        assertEquals(listOf(1), batch.items.map { it.number })
        assertEquals(4, batch.remaining)
    }

    @Test
    fun stopsWhenStudioTroubleRepeats() = runTest {
        val order = mutableListOf<Int>()
        val viewModel = create { _, jpeg ->
            order += jpeg[0].toInt()
            ApiResult.Failed(ApiProblem.ServerError(502))
        }

        viewModel.submitBatch(photos(5))

        // 1 回目の不調は一覧に残して続け, 2 回続いたら止める
        assertEquals(listOf(1, 2), order)
        val batch = viewModel.batch()
        assertEquals(ApiProblem.ServerError(502), batch.stoppedBy)
        assertEquals(listOf(1), batch.items.map { it.number })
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
        val noBundle = PhotoViewModel(loadBundles = { ApiResult.Ok(emptyList()) }, upload = { _, _ -> error("送らない") })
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
