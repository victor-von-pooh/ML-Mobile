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
import org.junit.Test

/** 問題の一覧と進捗 (`GET /problems`) の応答の読み方を確認する. */
class ProblemsTest {
    /** ML-Studio の応答の見本. 読めない段階 (null), 知らない状態, 知らない項目を含む. */
    private val json = """
        {"items": [
          {"id": "a1b2c3d4e5f6", "name": "解約の引き止め", "added": 1,
           "progress": {
             "problem": {"state": "done", "summary": "学習のプロジェクトを書き出しました", "back": null},
             "data": {"state": "stale", "summary": "問題の答えが変わりました", "back": "problem"},
             "model": {"state": "none", "summary": "", "back": null},
             "train": null,
             "infer": {"state": "paused", "summary": "", "back": null}
           }},
          {"id": "0123456789ab", "name": "", "progress": {}}
        ]}
    """.trimIndent()

    private suspend fun fetch(status: HttpStatusCode = HttpStatusCode.OK): Pair<ApiResult<List<Problem>>, MockEngine> {
        val engine = MockEngine {
            respond(json, status, headersOf(HttpHeaders.ContentType, "application/json"))
        }
        val store = ConnectionStore(MemoryDataStore(), FakeTokenCipher())
        store.save(Connection("http://mac.example.ts.net:8000", "abcdefghijklmnopqrstuvwxyz012345"))
        return StudioClient(store, StudioApi(engine)).fetchProblems() to engine
    }

    @Test
    fun readsProblemsAndProgress() = runTest {
        val (result, engine) = fetch()

        assertEquals(
            "http://mac.example.ts.net:8000/api/mobile/v1/problems",
            engine.requestHistory.single().url.toString(),
        )
        val problems = (result as ApiResult.Ok).value
        assertEquals(listOf("a1b2c3d4e5f6", "0123456789ab"), problems.map { it.id })

        val first = problems[0]
        assertEquals("解約の引き止め", first.displayName)
        assertEquals(ProgressState.Done, first.progressOf(Stage.Problem)?.progressState)
        assertEquals("学習のプロジェクトを書き出しました", first.progressOf(Stage.Problem)?.summary)
        assertEquals(ProgressState.Stale, first.progressOf(Stage.Data)?.progressState)
        assertEquals("problem", first.progressOf(Stage.Data)?.back)
        assertEquals(ProgressState.None, first.progressOf(Stage.Model)?.progressState)
    }

    @Test
    fun keepsUnreadableStageAsNull() = runTest {
        val problems = (fetch().first as ApiResult.Ok).value

        // 段階の値が null でも, キーが応答に無くても, 一覧を読めなくせずにその段階だけを null にする
        assertNull(problems[0].progressOf(Stage.Train))
        Stage.entries.forEach { assertNull(problems[1].progressOf(it)) }
    }

    @Test
    fun readsUnknownStateAsUnknown() = runTest {
        val problems = (fetch().first as ApiResult.Ok).value

        assertEquals(ProgressState.Unknown, problems[0].progressOf(Stage.Infer)?.progressState)
    }

    @Test
    fun usesIdWhenNameIsBlank() = runTest {
        val problems = (fetch().first as ApiResult.Ok).value

        assertEquals("0123456789ab", problems[1].displayName)
    }

    @Test
    fun acceptsNullNameAndSummary() = runTest {
        // 名前と短い文が null の応答でも一覧を読み, 名前は識別子で表示し, 短い文は null のままにする
        val engine = MockEngine {
            respond(
                """{"items": [{"id": "a1b2c3d4e5f6", "name": null,
                   "progress": {"problem": {"state": "done", "summary": null, "back": null}}}]}""",
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        val store = ConnectionStore(MemoryDataStore(), FakeTokenCipher())
        store.save(Connection("http://mac.example.ts.net:8000", "abcdefghijklmnopqrstuvwxyz012345"))

        val problem = (StudioClient(store, StudioApi(engine)).fetchProblems() as ApiResult.Ok).value.single()

        assertNull(problem.name)
        assertEquals("a1b2c3d4e5f6", problem.displayName)
        assertEquals(ProgressState.Done, problem.progressOf(Stage.Problem)?.progressState)
        assertNull(problem.progressOf(Stage.Problem)?.summary)
    }

    @Test
    fun passesFailureThrough() = runTest {
        assertEquals(ApiResult.Failed(ApiProblem.ServerError(502)), fetch(HttpStatusCode.BadGateway).first)
    }

    @Test
    fun mapsEveryStateValue() {
        val values = mapOf(
            "skip" to ProgressState.Skip,
            "blocked" to ProgressState.Blocked,
            "running" to ProgressState.Running,
            "stale" to ProgressState.Stale,
            "partial" to ProgressState.Partial,
            "done" to ProgressState.Done,
            "none" to ProgressState.None,
            "" to ProgressState.Unknown,
            "DONE" to ProgressState.Unknown,
        )
        values.forEach { (value, state) -> assertEquals(value, state, ProgressState.of(value)) }
    }
}
