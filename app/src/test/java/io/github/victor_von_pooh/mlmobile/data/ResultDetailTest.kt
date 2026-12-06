package io.github.victor_von_pooh.mlmobile.data

import io.github.victor_von_pooh.mlmobile.testing.FakeTokenCipher
import io.github.victor_von_pooh.mlmobile.testing.MemoryDataStore
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 結果の詳細 (`GET /problems/{problem}/results/{result}`) の送り方と読み方を確認する. */
class ResultDetailTest {
    private suspend fun fetch(body: String, status: HttpStatusCode = HttpStatusCode.OK, problem: String = "a1b2c3d4e5f6", result: String = "r1"): Pair<ApiResult<InferenceResult>, MockEngine> {
        val engine = MockEngine { respond(body, status, headersOf(HttpHeaders.ContentType, "application/json")) }
        val store = ConnectionStore(MemoryDataStore(), FakeTokenCipher())
        store.save(Connection("http://mac.example.ts.net:8000", "abcdefghijklmnopqrstuvwxyz012345"))
        return StudioClient(store, StudioApi(engine)).fetchResultDetail(problem, result) to engine
    }

    @Test
    fun readsHeadlinePointsAndVerdictText() = runTest {
        val body = """
            {"id": "r1", "bundle": "解約", "kind": "table",
             "brief": {"decided": "a", "verdict": "unknown", "reason": "b", "next": "c",
                       "headline": "12 件のうち 7 件を選ぶ", "headline_note": null, "points": ["一つ目。", "二つ目。"]},
             "experiment_verdict": {"level": "good", "reason": "上回りました", "text": "0.92 は 0.75 を上回る"},
             "job": null, "part": null, "chain": null}
        """.trimIndent()
        val (result, engine) = fetch(body)

        assertEquals(
            "http://mac.example.ts.net:8000/api/mobile/v1/problems/a1b2c3d4e5f6/results/r1",
            engine.requestHistory.single().url.toString(),
        )
        val detail = (result as ApiResult.Ok).value
        assertEquals("12 件のうち 7 件を選ぶ", detail.brief?.headline)
        assertNull(detail.brief?.headlineNote)
        assertEquals(listOf("一つ目。", "二つ目。"), detail.brief?.points)
        assertEquals("0.92 は 0.75 を上回る", detail.experimentVerdict?.text)
    }

    @Test
    fun listItemHasNoDetailValues() = runTest {
        val detail = (fetch("""{"id": "r1", "brief": {"decided": "a", "verdict": "reliable", "reason": "b", "next": "c"}}""").first as ApiResult.Ok).value

        assertNull(detail.brief?.headline)
        assertTrue(detail.brief!!.points.isEmpty())
        assertNull(detail.experimentVerdict)
    }

    @Test
    fun doesNotSendBadIdentifiers() = runTest {
        val (result, engine) = fetch("{}", result = "../x")

        assertEquals(ApiResult.Failed(ApiProblem.NotFound), result)
        assertTrue(engine.requestHistory.isEmpty())
    }

    @Test
    fun oldStudioAnswersNotFound() = runTest {
        val (result, _) = fetch("""{"detail": "スマホ用の API が見つかりません"}""", status = HttpStatusCode.NotFound)

        assertEquals(ApiResult.Failed(ApiProblem.NotFound), result)
    }
}
