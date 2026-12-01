package io.github.victor_von_pooh.mlmobile.data

import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** 全ての問題の実行中の学習を集める関数を確かめる. */
class RunningJobsTest {
    private val p1 = Problem(id = "p1", name = "解約の引き止め")
    private val p2 = Problem(id = "p2", name = "図形の仕分け")
    private val p3 = Problem(id = "p3", name = null)

    private fun job(id: String, state: String, startedAt: String? = null) =
        TrainingJob(job = id, state = state, startedAt = startedAt)

    @Test
    fun keepsOnlyRunningAndFinishingJobs() = runTest {
        val jobs = mapOf(
            "p1" to listOf(job("a", "running"), job("b", "completed"), job("c", "stopped"), job("d", "failed")),
            "p2" to listOf(job("e", "finishing"), job("f", "weird")),
        )

        val result = collectRunningJobs(listOf(p1, p2)) { ApiResult.Ok(jobs.getValue(it)) }

        val ok = result as ApiResult.Ok
        // 開始時刻が無いので, 問題の名前の順 (図形の仕分けが先)
        assertEquals(listOf("e", "a"), ok.value.items.map { it.job.job })
        assertEquals(0, ok.value.failed)
        assertEquals(listOf("図形の仕分け", "解約の引き止め"), ok.value.items.map { it.problemName })
    }

    @Test
    fun returnsEmptyWhenNothingIsRunning() = runTest {
        val result = collectRunningJobs(listOf(p1, p2)) { ApiResult.Ok(listOf(job("a", "completed"))) }

        assertEquals(ApiResult.Ok(RunningJobs(emptyList(), 0)), result)
    }

    @Test
    fun returnsEmptyWithoutProblems() = runTest {
        val result = collectRunningJobs(emptyList()) { error("呼ばない") }

        assertEquals(ApiResult.Ok(RunningJobs(emptyList(), 0)), result)
    }

    @Test
    fun keepsOtherProblemsWhenOneFails() = runTest {
        val result = collectRunningJobs(listOf(p1, p2, p3)) {
            when (it) {
                "p2" -> ApiResult.Failed(ApiProblem.Unreachable)
                "p3" -> throw IllegalStateException("思わない例外")
                else -> ApiResult.Ok(listOf(job("a", "running")))
            }
        }

        val ok = result as ApiResult.Ok
        assertEquals(listOf("a"), ok.value.items.map { it.job.job })
        assertEquals(2, ok.value.failed)
    }

    @Test
    fun failsWhenEveryProblemFails() = runTest {
        val result = collectRunningJobs(listOf(p1, p2)) {
            if (it == "p1") ApiResult.Failed(ApiProblem.Unauthorized) else ApiResult.Failed(ApiProblem.Unreachable)
        }

        assertEquals(ApiResult.Failed(ApiProblem.Unauthorized), result)
    }

    @Test
    fun usesIdWhenProblemHasNoName() = runTest {
        val result = collectRunningJobs(listOf(p3)) { ApiResult.Ok(listOf(job("a", "running"))) }

        assertEquals("p3", (result as ApiResult.Ok).value.items.single().problemName)
    }

    @Test
    fun sortsNewestStartFirstAndUnknownLast() = runTest {
        val jobs = mapOf(
            "p1" to listOf(
                job("old", "running", "2026-12-01T09:00:00+09:00"),
                job("none", "running", null),
            ),
            "p2" to listOf(
                job("new", "running", "2026-12-01T10:00:00+09:00"),
                job("same-b", "running", "2026-12-01T09:00:00+09:00"),
                job("broken", "running", "いつか"),
            ),
        )

        val result = collectRunningJobs(listOf(p1, p2)) { ApiResult.Ok(jobs.getValue(it)) }

        // 同じ時刻は問題の名前の順 (文字コードの順なので, 図形の仕分けが先). 読めない時刻は最後に置く
        assertEquals(
            listOf("new", "same-b", "old", "broken", "none"),
            (result as ApiResult.Ok).value.items.map { it.job.job },
        )
    }

    @Test
    fun comparesStartTimeAcrossOffsets() = runTest {
        val jobs = mapOf(
            "p1" to listOf(job("jst", "running", "2026-12-01T10:00:00+09:00")),
            "p2" to listOf(job("utc", "running", "2026-12-01T02:00:00+00:00")),
        )

        val result = collectRunningJobs(listOf(p1, p2)) { ApiResult.Ok(jobs.getValue(it)) }

        // utc の 02:00 は日本の 11:00 なので, jst より新しい
        assertEquals(listOf("utc", "jst"), (result as ApiResult.Ok).value.items.map { it.job.job })
    }

    @Test
    fun limitsConcurrentFetchesToExactlyTheLimitAndCallsEveryProblem() = runTest {
        val problems = (1..10).map { Problem(id = "p$it") }
        val active = AtomicInteger(0)
        val peak = AtomicInteger(0)
        val called = CopyOnWriteArrayList<String>()

        collectRunningJobs(problems, concurrency = 3) {
            called += it
            peak.accumulateAndGet(active.incrementAndGet()) { a, b -> maxOf(a, b) }
            delay(10)
            active.decrementAndGet()
            ApiResult.Ok(emptyList())
        }

        // 上限ちょうどまで同時に動き (直列でも, 上限を超えても通らない), 全ての問題を呼ぶ
        assertEquals(3, peak.get())
        assertEquals(problems.map { it.id }.toSet(), called.toSet())
        assertEquals(10, called.size)
    }

    @Test
    fun propagatesCancellationInsteadOfCountingItAsFailure() = runTest {
        val started = CompletableDeferred<Unit>()
        val job = async {
            collectRunningJobs(listOf(p1, p2)) {
                started.complete(Unit)
                awaitCancellation()
            }
        }
        started.await()

        job.cancel()

        try {
            job.await()
            fail("取り消しが投げ直されていない")
        } catch (_: CancellationException) {
            // 取り消しのまま止まる (失敗の件数にして結果を返さない)
        }
        assertTrue(job.isCancelled)
    }
}
