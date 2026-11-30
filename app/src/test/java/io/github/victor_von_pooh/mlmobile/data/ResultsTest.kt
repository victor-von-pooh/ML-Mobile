package io.github.victor_von_pooh.mlmobile.data

import io.github.victor_von_pooh.mlmobile.testing.MemoryDataStore
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 結果の要約の経路 (`GET /problems/{problem}/results`) の答えの読み方と送り方を確かめる. */
class ResultsTest {
    private val resultsJson = """
        {"items": [
          {"id": "r3", "bundle": "解約の予測", "kind": "image", "created_at": "2026-12-01T09:30:00+09:00",
           "brief": {"decided": "解約を見分けます", "verdict": "reliable", "reason": "当てになります. 正解率は 91% です",
                     "next": "新しい顧客で試してください", "extra": 1}, "extra": 1},
          {"id": "r2", "bundle": "既製の分類", "kind": "ready", "created_at": "2026-11-30T21:05:00+09:00", "brief": null},
          {"id": "r1", "bundle": "新しい種類", "kind": "audio", "created_at": null,
           "brief": {"decided": "a", "verdict": "maybe", "reason": "b", "next": "c"}},
          {"id": "r0"}
        ]}
    """.trimIndent()

    private suspend fun <T> call(
        status: HttpStatusCode = HttpStatusCode.OK,
        body: String,
        action: suspend StudioClient.() -> T,
    ): Pair<T, MockEngine> {
        val engine = MockEngine { respond(body, status, headersOf(HttpHeaders.ContentType, "application/json")) }
        val store = ConnectionStore(MemoryDataStore())
        store.save(Connection("http://mac.example.ts.net:8000", "abcdefghijklmnopqrstuvwxyz012345"))
        return StudioClient(store, StudioApi(engine)).action() to engine
    }

    @Test
    fun readsResultsInGivenOrder() = runTest {
        val (result, engine) = call(body = resultsJson) { fetchResults("a1b2c3d4e5f6") }

        assertEquals(
            "http://mac.example.ts.net:8000/api/mobile/v1/problems/a1b2c3d4e5f6/results",
            engine.requestHistory.single().url.toString(),
        )
        val results = (result as ApiResult.Ok).value
        // 並べ替えず, ML-Studio が返した新しい順のまま読む
        assertEquals(listOf("r3", "r2", "r1", "r0"), results.map { it.id })
        val first = results[0]
        assertEquals("解約の予測", first.bundle)
        assertEquals(BundleKind.Image, first.bundleKind)
        assertEquals("2026-12-01T09:30:00+09:00", first.createdAt)
        val brief = first.brief!!
        assertEquals("解約を見分けます", brief.decided)
        assertEquals(Verdict.Reliable, brief.verdictType)
        assertEquals("当てになります. 正解率は 91% です", brief.reason)
        assertEquals("新しい顧客で試してください", brief.next)
    }

    @Test
    fun readsNullBriefAsNull() = runTest {
        val results = (call(body = resultsJson) { fetchResults("a1b2c3d4e5f6") }.first as ApiResult.Ok).value

        assertNull(results[1].brief)
        assertEquals(BundleKind.Ready, results[1].bundleKind)
    }

    @Test
    fun readsUnknownVerdictAndKindWithoutFailing() = runTest {
        val results = (call(body = resultsJson) { fetchResults("a1b2c3d4e5f6") }.first as ApiResult.Ok).value

        // 知らない値でも一覧の全体は読め, 型は「知らない値」になる
        assertEquals(BundleKind.Unrecognized, results[2].bundleKind)
        assertNull(results[2].createdAt)
        assertEquals(Verdict.Unrecognized, results[2].brief!!.verdictType)
    }

    @Test
    fun readsItemWithOnlyIdAsEmptyValues() = runTest {
        val results = (call(body = resultsJson) { fetchResults("a1b2c3d4e5f6") }.first as ApiResult.Ok).value

        val bare = results[3]
        assertNull(bare.bundle)
        assertEquals(BundleKind.Unrecognized, bare.bundleKind)
        assertNull(bare.brief)
    }

    @Test
    fun readsEmptyList() = runTest {
        val result = call(body = """{"items": []}""") { fetchResults("a1b2c3d4e5f6") }.first

        assertEquals(ApiResult.Ok(emptyList<InferenceResult>()), result)
    }

    @Test
    fun readsFailureReason() = runTest {
        val notFound = call(status = HttpStatusCode.NotFound, body = "{}") { fetchResults("a1b2c3d4e5f6") }.first
        val badBody = call(body = "[]") { fetchResults("a1b2c3d4e5f6") }.first

        assertEquals(ApiResult.Failed(ApiProblem.NotFound), notFound)
        assertEquals(ApiResult.Failed(ApiProblem.UnreadableBody), badBody)
    }

    @Test
    fun mapsVerdictAndKind() {
        assertEquals(Verdict.Unreliable, Verdict.of("unreliable"))
        assertEquals(Verdict.Unknown, Verdict.of("unknown"))
        assertEquals(Verdict.Unrecognized, Verdict.of(null))
        assertEquals(BundleKind.Unrecognized, BundleKind.of(null))
    }
}
