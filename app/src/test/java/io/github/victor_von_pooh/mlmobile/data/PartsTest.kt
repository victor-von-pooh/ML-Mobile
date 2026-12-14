package io.github.victor_von_pooh.mlmobile.data

import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.testing.FakeTokenCipher
import io.github.victor_von_pooh.mlmobile.testing.MemoryDataStore
import io.github.victor_von_pooh.mlmobile.ui.common.Message
import io.github.victor_von_pooh.mlmobile.ui.results.resultPartMessage
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 段に分けた問題の値 (ML-Studio のスマホ用の API の「段に分けた問題」) の読み方を確認する. */
class PartsTest {
    private suspend fun <T> call(body: String, action: suspend StudioClient.() -> T): T {
        val engine = MockEngine { respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json")) }
        val store = ConnectionStore(MemoryDataStore(), FakeTokenCipher())
        store.save(Connection("http://mac.example.ts.net:8000", "abcdefghijklmnopqrstuvwxyz012345"))
        return StudioClient(store, StudioApi(engine)).action()
    }

    @Test
    fun readsPartsOfProblem() = runTest {
        val body = """
            {"items": [
              {"id": "a1b2c3d4e5f6", "name": "傘", "progress": {"data": {"state": "none", "summary": "「傘」の段: まだ"}},
               "parts": ["天気", "傘"],
               "part_progress": [
                 {"part": "天気", "progress": {"problem": {"state": "done"}, "data": {"state": "done"}, "model": null, "train": {"state": "running"}}},
                 {"part": "傘", "progress": {"problem": {"state": "done"}, "data": {"state": "none"}}}
               ]},
              {"id": "0123456789ab", "progress": {}}
            ]}
        """.trimIndent()
        val problems = (call(body) { fetchProblems() } as ApiResult.Ok).value

        val chained = problems[0]
        assertTrue(chained.hasParts)
        assertEquals(listOf("天気", "傘"), chained.parts)
        assertEquals(listOf("天気", "傘"), chained.partProgress.map { it.part })
        assertEquals(ProgressState.Running, chained.partProgress[0].progressOf(Stage.Train)?.progressState)
        assertNull(chained.partProgress[0].progressOf(Stage.Model))
        // 段ごとに無い段階 (推論) は null
        assertNull(chained.partProgress[1].progressOf(Stage.Infer))
        // 古い ML-Studio と段が 1 つの問題は, 段の値が空
        assertFalse(problems[1].hasParts)
        assertEquals(emptyList<PartProgress>(), problems[1].partProgress)
    }

    @Test
    fun readsPartOfJob() = runTest {
        val body = """{"items": [{"job": "a", "part": "天気"}, {"job": "b"}]}"""
        val jobs = (call(body) { fetchTraining("a1b2c3d4e5f6") } as ApiResult.Ok).value

        assertEquals(listOf("天気", null), jobs.map { it.part })
    }

    @Test
    fun readsPartOfRunningJob() = runTest {
        val body = """{"items": [{"problem": "a1b2c3d4e5f6", "job": "a", "state": "running", "part": "天気"}], "truncated": false}"""
        val running = (call(body) { fetchRunningList() } as ApiResult.Ok).value

        assertEquals("天気", running.items.single().job.part)
    }

    @Test
    fun readsPartAndChainOfResult() = runTest {
        val body = """
            {"items": [
              {"id": "r1", "part": "傘", "chain": {"final": "傘", "parts": ["天気", "傘"]}},
              {"id": "r2", "part": "天気", "chain": null},
              {"id": "r3"},
              {"id": "r4", "part": 3, "chain": {"final": "傘", "parts": [1]}},
              {"id": "r5", "part": "", "chain": {"final": "", "parts": ["天気"]}}
            ]}
        """.trimIndent()
        val results = (call(body) { fetchResults("a1b2c3d4e5f6") } as ApiResult.Ok).value

        assertEquals(ResultChain(final = "傘", parts = listOf("天気", "傘")), results[0].chain)
        assertEquals(Message(R.string.results_chain_value), resultPartMessage(results[0]))
        assertNull(results[1].chain)
        assertEquals(Message(R.string.part_title_unlisted, listOf("天気")), resultPartMessage(results[1]))
        // 問題の段の並びがあれば, 題と同じ段の呼び名「1 段目「天気」」
        assertEquals(Message(R.string.part_title_named, listOf(1, "天気")), resultPartMessage(results[1], listOf("天気", "傘")))
        // 古い ML-Studio の結果と, 崩れた値は段の行を出さない (一覧の全体は読める)
        for (result in results.drop(2)) {
            assertNull(result.part)
            assertNull(result.chain)
            assertNull(resultPartMessage(result))
        }
    }

    @Test
    fun readsPartOfPhotoBundle() = runTest {
        val body = """{"items": [{"id": "b1", "name": "傘の判定", "kind": "image", "part": "傘"}, {"id": "b2"}]}"""
        val bundles = (call(body) { fetchPhotoBundles("a1b2c3d4e5f6") } as ApiResult.Ok).value

        assertEquals(listOf("傘", null), bundles.map { it.part })
    }
}
