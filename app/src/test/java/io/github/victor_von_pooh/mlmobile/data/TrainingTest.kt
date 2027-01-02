package io.github.victor_von_pooh.mlmobile.data

import io.github.victor_von_pooh.mlmobile.testing.FakeTokenCipher
import io.github.victor_von_pooh.mlmobile.testing.MemoryDataStore
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 学習の進捗の 3 つの経路 (ジョブの一覧, 曲線, 止める) の応答の読み方と送り方を確認する. */
class TrainingTest {
    private val jobsJson = """
        {"items": [
          {"job": "j2", "state": "running", "started_at": "2026-11-30T21:05:00+09:00", "finished_at": null,
           "epoch": {"current": 3, "total": 20}, "elapsed_sec": 125.5, "remaining_sec": null, "extra": 1},
          {"job": "j1", "state": "paused", "epoch": null}
        ]}
    """.trimIndent()

    private suspend fun <T> call(
        status: HttpStatusCode = HttpStatusCode.OK,
        body: String,
        action: suspend StudioClient.() -> T,
    ): Pair<T, MockEngine> {
        val engine = MockEngine { respond(body, status, headersOf(HttpHeaders.ContentType, "application/json")) }
        val store = ConnectionStore(MemoryDataStore(), FakeTokenCipher())
        store.save(Connection("http://mac.example.ts.net:8000", "abcdefghijklmnopqrstuvwxyz012345"))
        return StudioClient(store, StudioApi(engine)).action() to engine
    }

    @Test
    fun keepsRemainingFieldsThroughJson() {
        // 書いて読み直しても, 早期終了を使うかと残りがいつ出るかが残る
        val json = Json { ignoreUnknownKeys = true }
        val job = json.decodeFromString(
            TrainingJob.serializer(),
            """{"job": "j", "state": "running", "may_stop_early": true, "remaining_after": "valid"}""",
        )
        val again = json.decodeFromString(TrainingJob.serializer(), json.encodeToString(TrainingJob.serializer(), job))
        assertTrue(again.mayStopEarly)
        assertEquals("valid", again.remainingAfter)
    }

    @Test
    fun readsBrokenRemainingFieldsAsMissing() {
        // 型の崩れた値 (null, 数, 文字列の "true", 知らない値) でも一覧の全体を読み, 無いのと同じに扱う
        val json = Json { ignoreUnknownKeys = true }
        listOf(
            """{"job": "j", "may_stop_early": null, "remaining_after": null}""",
            """{"job": "j", "may_stop_early": 1, "remaining_after": 2}""",
            """{"job": "j", "may_stop_early": "true", "remaining_after": "later"}""",
            """{"job": "j", "may_stop_early": {}, "remaining_after": []}""",
        ).forEach { text ->
            val job = json.decodeFromString(TrainingJob.serializer(), text)
            assertFalse(job.mayStopEarly)
            assertNull(job.remainingAfter)
        }
    }

    @Test
    fun readsItemCountOnlyWhenTheUnitIsItems() = runTest {
        val body = """
            {"items": [
              {"job": "j4", "state": "running", "epoch": {"current": 1, "total": 1},
               "progress_unit": "items", "item_count": {"current": 300, "total": 1200}},
              {"job": "j3", "state": "completed", "epoch": {"current": 0, "total": 1}, "progress_unit": "items", "item_count": null},
              {"job": "j2", "state": "running", "epoch": {"current": 3, "total": 20}, "progress_unit": "epochs", "item_count": null},
              {"job": "j1", "state": "running", "epoch": {"current": 3, "total": 20}},
              {"job": "j0", "state": "running", "epoch": {"current": 3, "total": 20}, "progress_unit": "steps", "item_count": {"current": 5, "total": 9}}
            ]}
        """.trimIndent()
        val jobs = (call(body = body) { fetchTraining("a1b2c3d4e5f6") }.first as ApiResult.Ok).value

        // 単位を返さない古い ML-Studio (j1) と知らない単位 (j0) は, 今までどおりエポックで数える
        assertEquals(listOf(true, true, false, false, false), jobs.map { it.countsItems })
        assertEquals(ItemCount(300.0, 1200.0), jobs[0].itemCount)
        assertNull(jobs[1].itemCount)
        assertEquals(EpochProgress(3.0, 20.0), jobs[3].epoch)
    }

    @Test
    fun readsJobs() = runTest {
        val (result, engine) = call(body = jobsJson) { fetchTraining("a1b2c3d4e5f6") }

        assertEquals(
            "http://mac.example.ts.net:8000/api/mobile/v1/problems/a1b2c3d4e5f6/training",
            engine.requestHistory.single().url.toString(),
        )
        val jobs = (result as ApiResult.Ok).value
        assertEquals(listOf("j2", "j1"), jobs.map { it.job })
        val running = jobs[0]
        assertEquals(JobState.Running, running.jobState)
        assertTrue(running.canStop)
        assertEquals(EpochProgress(3.0, 20.0), running.epoch)
        assertEquals(125.5, running.elapsedSec!!, 0.0)
        // null の値は null のまま読む (画面は「-」を表示する)
        assertNull(running.remainingSec)
        assertNull(running.finishedAt)
    }

    @Test
    fun readsUnknownStateAsUnknownAndCanStopIt() = runTest {
        val jobs = (call(body = jobsJson) { fetchTraining("a1b2c3d4e5f6") }.first as ApiResult.Ok).value

        assertEquals(JobState.Unknown, jobs[1].jobState)
        // 状態が分からないジョブにも止める操作を表示する. 状態が無い (null) ジョブも同じ扱い
        assertTrue(jobs[1].canStop)
        assertTrue(TrainingJob(job = "j", state = null).canStop)
        assertEquals(JobState.Unknown, TrainingJob(job = "j").jobState)
        assertNull(jobs[1].epoch)
    }

    @Test
    fun mapsEveryStateValue() {
        val values = mapOf(
            "running" to JobState.Running,
            "finishing" to JobState.Finishing,
            "completed" to JobState.Completed,
            "stopped" to JobState.Stopped,
            "failed" to JobState.Failed,
            "unknown" to JobState.Unknown,
            "RUNNING" to JobState.Unknown,
        )
        values.forEach { (value, state) -> assertEquals(value, state, JobState.of(value)) }
        // 終了処理中は保存の途中なので止める操作を表示しない
        assertFalse(TrainingJob(job = "j", state = "finishing").canStop)
    }

    @Test
    fun readsCurveAndSkipsBrokenPoints() = runTest {
        val body = """
            {"x": "epoch", "monitor": "valid/loss", "series": [
              {"name": "train/loss", "points": [[2, 0.5], [1, 0.9], [3], [4, null]]},
              {"name": "valid/loss", "points": []}
            ]}
        """.trimIndent()

        val (result, engine) = call(body = body) { fetchCurve("j2") }

        assertEquals(
            "http://mac.example.ts.net:8000/api/mobile/v1/jobs/j2/curve",
            engine.requestHistory.single().url.toString(),
        )
        val curve = (result as ApiResult.Ok).value
        assertEquals("valid/loss", curve.monitor)
        // 長さの足りない点と値が null の点は読み飛ばし, エポックの小さい順に並べる
        assertEquals(listOf(CurvePoint(1.0, 0.9), CurvePoint(2.0, 0.5)), curve.series[0].pairs)
        assertTrue(curve.series[1].pairs.isEmpty())
    }

    @Test
    fun skipsNonFinitePointsWithoutBreakingCurve() = runTest {
        // NaN と無限大の値が来ても曲線の全体は読め, その点だけを除く
        val body = """{"series": [{"name": "train/loss", "points": [[1, 0.9], [2, NaN], [3, Infinity], [4, 0.5]]}]}"""

        val curve = (call(body = body) { fetchCurve("j2") }.first as ApiResult.Ok).value

        assertEquals(listOf(CurvePoint(1.0, 0.9), CurvePoint(4.0, 0.5)), curve.series.single().pairs)
    }

    @Test
    fun readsCurveWithoutSeries() = runTest {
        val curve = (call(body = """{"x": "epoch", "monitor": null, "series": []}""") { fetchCurve("j2") }.first as ApiResult.Ok).value

        assertNull(curve.monitor)
        assertTrue(curve.series.isEmpty())
    }

    @Test
    fun stopsJobWithPostAndToken() = runTest {
        val body = """{"job": "j2", "state": "running", "epoch": {"current": 3, "total": 20}}"""

        val (result, engine) = call(body = body) { stopJob("j2") }

        val request = engine.requestHistory.single()
        assertEquals(HttpMethod.Post, request.method)
        assertEquals("http://mac.example.ts.net:8000/api/mobile/v1/jobs/j2/stop", request.url.toString())
        assertEquals("abcdefghijklmnopqrstuvwxyz012345", request.headers[StudioApi.TOKEN_HEADER])
        assertEquals("j2", (result as ApiResult.Ok).value.job)
    }

    @Test
    fun passesStopConflictThrough() = runTest {
        val (result, _) = call(HttpStatusCode.Conflict, """{"detail": "x"}""") { stopJob("j2") }

        assertEquals(ApiResult.Failed(ApiProblem.UnexpectedStatus(409)), result)
    }

    @Test
    fun rerunsJobWithPostAndWaitsLonger() = runTest {
        val body = """{"job": "j3", "state": "running", "epoch": null, "warning": null}"""

        val (result, engine) = call(HttpStatusCode.Created, body) { rerunJob("j2") }

        val request = engine.requestHistory.single()
        assertEquals(HttpMethod.Post, request.method)
        assertEquals("http://mac.example.ts.net:8000/api/mobile/v1/jobs/j2/rerun", request.url.toString())
        assertEquals("abcdefghijklmnopqrstuvwxyz012345", request.headers[StudioApi.TOKEN_HEADER])
        assertEquals("j3", (result as ApiResult.Ok).value.job)
        // ML-Studio は段階の応答を 120 秒まで待つので, 150 秒まで待つ. 全体の時間と, 応答の途中で何も届かない時間の両方を延ばす
        val timeout = request.getCapabilityOrNull(io.ktor.client.plugins.HttpTimeoutCapability)
        assertEquals(150_000L, timeout?.requestTimeoutMillis)
        assertEquals(150_000L, timeout?.socketTimeoutMillis)
    }

    @Test
    fun stopKeepsDefaultTimeout() = runTest {
        val (_, engine) = call(body = """{"job": "j2", "state": "running"}""") { stopJob("j2") }

        // 止める経路は他の経路と同じ 10 秒のまま (要求ごとの上書きが無い)
        val timeout = engine.requestHistory.single().getCapabilityOrNull(io.ktor.client.plugins.HttpTimeoutCapability)
        assertEquals(10_000L, timeout?.requestTimeoutMillis)
    }

    @Test
    fun passesRerunConflictThroughAndRejectsBadId() = runTest {
        val (conflict, _) = call(HttpStatusCode.Conflict, """{"detail": "x"}""") { rerunJob("j2") }
        assertEquals(ApiResult.Failed(ApiProblem.UnexpectedStatus(409)), conflict)

        val (bad, engine) = call(body = "{}") { rerunJob("../x") }
        assertEquals(ApiResult.Failed(ApiProblem.NotFound), bad)
        assertTrue(engine.requestHistory.isEmpty())
    }

    @Test
    fun keepsOnlyLimitDetailOfRerunConflict() = runTest {
        val limit = "同時に動かせる学習は 2 本までです。動いている学習が終わるのを待つか、学習を止めてから始めてください。"
        val (kept, _) = call(HttpStatusCode.Conflict, """{"detail": "$limit"}""") { rerunJob("j2") }
        assertEquals(ApiResult.Failed(ApiProblem.UnexpectedStatus(409, limit)), kept)

        // 他の文, 長すぎる文, 複数行の文, 文字列でない値, JSON でない本文は持たない
        val bodies = listOf(
            """{"detail": "同時に動かせるのは 2 本です"}""",
            """{"detail": "同時に動かせる学習は ${"あ".repeat(300)}"}""",
            """{"detail": "同時に動かせる学習は 2 本までです。\n別の行"}""",
            """{"detail": ["同時に動かせる学習は"]}""",
            "not json",
        )
        for (body in bodies) {
            val (dropped, _) = call(HttpStatusCode.Conflict, body) { rerunJob("j2") }
            assertEquals(ApiResult.Failed(ApiProblem.UnexpectedStatus(409)), dropped)
        }
    }

    @Test
    fun separatesFailuresBeforeAndAfterSending() = runTest {
        suspend fun rerunWith(error: java.io.IOException): ApiResult<TrainingJob> {
            val store = ConnectionStore(MemoryDataStore(), FakeTokenCipher())
            store.save(Connection("http://mac.example.ts.net:8000", "abcdefghijklmnopqrstuvwxyz012345"))
            return StudioClient(store, StudioApi(MockEngine { throw error })).rerunJob("j2")
        }

        // 送る前の失敗 (接続できない) は学習を開始していない
        assertEquals(ApiResult.Failed(ApiProblem.Unreachable), rerunWith(java.net.ConnectException("つながらない")))
        // 送った後に切れた場合と時間切れは ML-Studio に届いている場合がある
        assertEquals(ApiResult.Failed(ApiProblem.LostAfterSending), rerunWith(java.io.IOException("途中で切れた")))
        assertEquals(ApiResult.Failed(ApiProblem.TimedOut), rerunWith(java.net.SocketTimeoutException("応答が来ない")))
    }

    @Test
    fun canRerunOnlyEndedJobs() {
        assertTrue(TrainingJob(job = "j", state = "completed").canRerun)
        assertTrue(TrainingJob(job = "j", state = "stopped").canRerun)
        assertTrue(TrainingJob(job = "j", state = "failed").canRerun)
        assertFalse(TrainingJob(job = "j", state = "running").canRerun)
        assertFalse(TrainingJob(job = "j", state = "finishing").canRerun)
        // 状態が分からないジョブは終わった時刻があっても表示しない
        assertFalse(TrainingJob(job = "j", state = "unknown", finishedAt = "2026-11-30T21:05:00+09:00").canRerun)
    }

    @Test
    fun rejectsBadJobIdWithoutSending() = runTest {
        val (result, engine) = call(body = "{}") { stopJob("../x") }

        assertEquals(ApiResult.Failed(ApiProblem.NotFound), result)
        assertTrue(engine.requestHistory.isEmpty())
    }

    @Test
    fun readsEarlyStopFromJobs() = runTest {
        val body = """
            {"items": [
              {"job": "j3", "state": "completed", "epoch": {"current": 25, "total": 50},
               "early_stop": {"epoch": 25, "best_epoch": 15, "monitor": "valid/loss", "mode": "min"}},
              {"job": "j2", "state": "completed", "early_stop": null},
              {"job": "j1", "state": "completed"}
            ]}
        """.trimIndent()

        val (result, _) = call(body = body) { fetchTraining("a1b2c3d4e5f6") }

        val jobs = (result as ApiResult.Ok).value
        assertEquals(EarlyStop(epoch = 25, bestEpoch = 15, monitor = "valid/loss", mode = MonitorMode.Min), jobs[0].earlyStop)
        // null と, 項目を返さない古い ML-Studio は, 早期終了を表示しない
        assertNull(jobs[1].earlyStop)
        assertNull(jobs[2].earlyStop)
    }

    @Test
    fun readsEarlyStopFromStopAndRerunResponses() = runTest {
        val body = """{"job": "j2", "state": "completed", "early_stop": {"epoch": 8, "best_epoch": null, "monitor": null, "mode": null}}"""

        val (stopped, _) = call(body = body) { stopJob("j2") }
        val (rerun, _) = call(HttpStatusCode.Created, body) { rerunJob("j2") }

        assertEquals(EarlyStop(epoch = 8), (stopped as ApiResult.Ok).value.earlyStop)
        assertEquals(EarlyStop(epoch = 8), (rerun as ApiResult.Ok).value.earlyStop)
    }

    @Test
    fun readsBrokenEarlyStopWithoutBreakingTheList() = runTest {
        // 崩れた値でも一覧の全体は読め, 読めない項目だけを外す
        val body = """
            {"items": [
              {"job": "a", "state": "completed", "early_stop": {"epoch": "25"}},
              {"job": "b", "state": "completed", "early_stop": {"epoch": true}},
              {"job": "c", "state": "completed", "early_stop": {"epoch": 2.5}},
              {"job": "d", "state": "completed", "early_stop": {"epoch": 0}},
              {"job": "e", "state": "completed", "early_stop": [25]},
              {"job": "f", "state": "completed", "early_stop": 25},
              {"job": "g", "state": "completed",
               "early_stop": {"epoch": 25.0, "best_epoch": "15", "monitor": 3, "mode": "lower"}},
              {"job": "h", "state": "completed",
               "early_stop": {"epoch": 25, "best_epoch": -1, "monitor": "  ", "mode": "max"}}
            ]}
        """.trimIndent()

        val (result, _) = call(body = body) { fetchTraining("a1b2c3d4e5f6") }

        val jobs = (result as ApiResult.Ok).value
        assertEquals(8, jobs.size)
        for (job in jobs.take(6)) assertNull(job.job, job.earlyStop)
        assertEquals(EarlyStop(epoch = 25), jobs[6].earlyStop)
        assertEquals(EarlyStop(epoch = 25, mode = MonitorMode.Max), jobs[7].earlyStop)
    }

    @Test
    fun trimsSpacesAroundMonitorName() = runTest {
        val body = """{"items": [{"job": "a", "state": "completed", "early_stop": {"epoch": 25, "monitor": "  valid/loss\t"}}]}"""

        val (result, _) = call(body = body) { fetchTraining("a1b2c3d4e5f6") }

        assertEquals("valid/loss", (result as ApiResult.Ok).value.single().earlyStop?.monitor)
    }

    @Test
    fun keepsEarlyStopThroughSavedList() {
        // SnapshotStore と同じ設定
        val savedJson = Json { ignoreUnknownKeys = true }
        // 最後に読めた一覧として保存し, 読み直しても早期終了が残る
        val job = savedJson.decodeFromString<TrainingJob>(
            """{"job": "j3", "state": "completed", "early_stop": {"epoch": 25, "best_epoch": 15, "monitor": "acc", "mode": "max"}}""",
        )

        val saved = savedJson.decodeFromString<TrainingJob>(savedJson.encodeToString(job))

        assertEquals(EarlyStop(epoch = 25, bestEpoch = 15, monitor = "acc", mode = MonitorMode.Max), saved.earlyStop)
    }
}
