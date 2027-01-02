package io.github.victor_von_pooh.mlmobile.data

import io.github.victor_von_pooh.mlmobile.testing.FakeTokenCipher
import io.github.victor_von_pooh.mlmobile.testing.MemoryDataStore
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** 全ての問題の実行中の学習を集める関数を確認する. */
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

        // 上限ちょうどまで同時に動き (直列でも, 上限を超えても成功しない), 全ての問題を呼ぶ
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

    // ここから下は, 新しい経路と古い読み方の切り替え ([fetchRunningJobs]) のテスト.
    // 本物に近い MockEngine を使う.

    private val runningJson = """
        {"items": [
          {"problem": "p1", "problem_name": "解約", "job": "job-new", "state": "finishing",
           "started_at": "2026-12-01T10:00:00+09:00", "epoch": {"current": 3, "total": 10}},
          {"problem": "p2", "problem_name": "", "job": "job-old", "state": "running", "started_at": null, "epoch": null}
        ], "truncated": false}
    """.trimIndent()

    private val problemsJson = """{"items": [{"id": "p1", "name": "解約", "progress": {}}, {"id": "p2", "name": "図形", "progress": {}}]}"""

    private val trainingJson1 = """{"items": [{"job": "old-a", "state": "running", "started_at": "2026-12-01T09:00:00+09:00"}, {"job": "old-b", "state": "completed"}]}"""

    private val trainingJson2 = """{"items": [{"job": "old-c", "state": "finishing", "started_at": "2026-12-01T10:00:00+09:00"}]}"""

    /** 経路の末尾ごとに決めた応答を返す MockEngine で, 接続した StudioClient と呼ばれた経路の記録を作る. */
    private suspend fun clientFor(answers: Map<String, Pair<HttpStatusCode, String>>): Pair<StudioClient, MockEngine> {
        val engine = MockEngine { request ->
            val path = request.url.encodedPath.removePrefix("/api/mobile/v1")
            val (status, body) = answers.entries.firstOrNull { path == it.key }?.value
                ?: (HttpStatusCode.NotFound to """{"detail": "見つかりません"}""")
            respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))
        }
        val store = ConnectionStore(MemoryDataStore(), FakeTokenCipher())
        store.save(Connection("http://mac.example.ts.net:8000", "abcdefghijklmnopqrstuvwxyz012345"))
        return StudioClient(store, StudioApi(engine)) to engine
    }

    private fun paths(engine: MockEngine) = engine.requestHistory.map { it.url.encodedPath.removePrefix("/api/mobile/v1") }

    @Test
    fun readsRunningJobsWithOneCallOnNewRoute() = runTest {
        val (client, engine) = clientFor(mapOf("/training/running" to (HttpStatusCode.OK to runningJson)))

        val result = client.fetchRunningJobs()

        val ok = result as ApiResult.Ok
        assertEquals(listOf("/training/running"), paths(engine))
        assertEquals(listOf("job-new", "job-old"), ok.value.items.map { it.job.job })
        assertEquals(listOf("解約", "p2"), ok.value.items.map { it.problemName })
        assertEquals(EpochProgress(3.0, 10.0), ok.value.items[0].job.epoch)
        assertEquals(JobState.Finishing, ok.value.items[0].job.jobState)
        assertEquals(0, ok.value.failed)
        assertFalse(ok.value.truncated)
    }

    @Test
    fun keepsItemCountOnNewRoute() = runTest {
        val body = """
            {"items": [{"problem": "p1", "job": "job-items", "state": "running", "epoch": {"current": 1, "total": 1},
              "progress_unit": "items", "item_count": {"current": 300, "total": 1200}}]}
        """.trimIndent()
        val (client, _) = clientFor(mapOf("/training/running" to (HttpStatusCode.OK to body)))

        val job = (client.fetchRunningJobs() as ApiResult.Ok).value.items.single().job

        assertTrue(job.countsItems)
        assertEquals(ItemCount(300.0, 1200.0), job.itemCount)
    }

    @Test
    fun countsElapsedFromStartTimeOnNewRoute() = runTest {
        val (client, _) = clientFor(mapOf("/training/running" to (HttpStatusCode.OK to runningJson)))

        val result = client.fetchRunningList(now = { Instant.parse("2026-12-01T01:02:00Z") })

        val items = (result as ApiResult.Ok).value.items
        // 10:00 (+09:00) は 01:00 (UTC) なので 120 秒. 開始時刻が無いものは null (画面は「-」)
        assertEquals(120.0, items[0].job.elapsedSec!!, 0.0)
        assertEquals(null, items[1].job.elapsedSec)
    }

    @Test
    fun readsTruncatedFlag() = runTest {
        val body = """{"items": [], "truncated": true}"""
        val (client, _) = clientFor(mapOf("/training/running" to (HttpStatusCode.OK to body)))

        val result = client.fetchRunningJobs()

        assertEquals(ApiResult.Ok(RunningJobs(emptyList(), 0, truncated = true)), result)
    }

    @Test
    fun fallsBackToPerProblemReadingOn404() = runTest {
        val (client, engine) = clientFor(
            mapOf(
                "/problems" to (HttpStatusCode.OK to problemsJson),
                "/problems/p1/training" to (HttpStatusCode.OK to trainingJson1),
                "/problems/p2/training" to (HttpStatusCode.OK to trainingJson2),
            ),
        )

        val result = client.fetchRunningJobs()

        val ok = result as ApiResult.Ok
        assertEquals("/training/running", paths(engine).first())
        assertEquals(setOf("/training/running", "/problems", "/problems/p1/training", "/problems/p2/training"), paths(engine).toSet())
        // 問題ごとに別の応答. 新しい順に並び, 問題の名前は問題の一覧から付く
        assertEquals(listOf("old-c", "old-a"), ok.value.items.map { it.job.job })
        assertEquals(listOf("図形", "解約"), ok.value.items.map { it.problemName })
        assertEquals(0, ok.value.failed)
        assertFalse(ok.value.truncated)
    }

    @Test
    fun doesNotFallBackOn502() = runTest {
        val (client, engine) = clientFor(
            mapOf(
                "/training/running" to (HttpStatusCode.BadGateway to """{"detail": "答えられません"}"""),
                "/problems" to (HttpStatusCode.OK to problemsJson),
            ),
        )

        val result = client.fetchRunningJobs()

        assertEquals(ApiResult.Failed(ApiProblem.ServerError(502)), result)
        assertEquals(listOf("/training/running"), paths(engine))
    }

    @Test
    fun doesNotFallBackOn401() = runTest {
        val (client, engine) = clientFor(
            mapOf("/training/running" to (HttpStatusCode.Unauthorized to """{"detail": "トークンが合いません"}""")),
        )

        val result = client.fetchRunningJobs()

        assertEquals(ApiResult.Failed(ApiProblem.Unauthorized), result)
        assertEquals(listOf("/training/running"), paths(engine))
    }

    @Test
    fun failsWhenOldStudioCannotReadProblems() = runTest {
        val (client, _) = clientFor(emptyMap())

        val result = client.fetchRunningJobs()

        // 新しい経路も問題の一覧の経路も 404 なので, 古い読み方の失敗をそのまま返す
        assertEquals(ApiResult.Failed(ApiProblem.NotFound), result)
    }

    @Test
    fun doesNotFallBackOn429() = runTest {
        val (client, engine) = clientFor(
            mapOf("/training/running" to (HttpStatusCode.TooManyRequests to """{"detail": "しばらく待ってください"}""")),
        )

        val result = client.fetchRunningJobs()

        assertEquals(ApiResult.Failed(ApiProblem.TooManyFailures), result)
        assertEquals(listOf("/training/running"), paths(engine))
    }

    @Test
    fun showsNoElapsedForBrokenOrFutureStartTime() = runTest {
        val body = """
            {"items": [
              {"problem": "p1", "problem_name": "解約", "job": "broken", "state": "running", "started_at": "いつか"},
              {"problem": "p1", "problem_name": "解約", "job": "future", "state": "running", "started_at": "2026-12-01T12:00:00+09:00"}
            ], "truncated": false}
        """.trimIndent()
        val (client, _) = clientFor(mapOf("/training/running" to (HttpStatusCode.OK to body)))

        val result = client.fetchRunningList(now = { Instant.parse("2026-12-01T01:00:00Z") })

        val items = (result as ApiResult.Ok).value.items
        // 書式が壊れていれば null (画面は「-」). 未来の時刻は 0 に丸める
        assertNull(items[0].job.elapsedSec)
        assertEquals(0.0, items[1].job.elapsedSec!!, 0.0)
    }

    @Test
    fun dropsUnknownAndUnrecognizedStatesOnNewRoute() = runTest {
        val body = """
            {"items": [
              {"problem": "p1", "job": "a", "state": "running"},
              {"problem": "p1", "job": "b", "state": "unknown"},
              {"problem": "p1", "job": "c", "state": "weird"},
              {"problem": "p1", "job": "d", "state": null},
              {"problem": "p1", "job": "e", "state": "completed"}
            ], "truncated": false}
        """.trimIndent()
        val (client, _) = clientFor(mapOf("/training/running" to (HttpStatusCode.OK to body)))

        val result = client.fetchRunningJobs()

        assertEquals(listOf("a"), (result as ApiResult.Ok).value.items.map { it.job.job })
    }

    @Test
    fun recordsRunningStateWhenReading() = runTest {
        val (client, _) = clientFor(mapOf("/training/running" to (HttpStatusCode.OK to runningJson)))
        assertEquals(RunningState.Unknown, client.status.running.value)

        client.fetchRunningJobs()

        assertEquals(RunningState.Running, client.status.running.value)
    }

    @Test
    fun recordsIdleWhenNothingIsRunningAndUnknownWhenReadingFails() = runTest {
        val (idle, _) = clientFor(mapOf("/training/running" to (HttpStatusCode.OK to """{"items": [], "truncated": false}""")))
        idle.fetchRunningJobs()
        assertEquals(RunningState.Idle, idle.status.running.value)

        val (failing, _) = clientFor(mapOf("/training/running" to (HttpStatusCode.BadGateway to """{"detail": "x"}""")))
        failing.fetchRunningJobs()
        assertEquals(RunningState.Unknown, failing.status.running.value)
    }
}
