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

/** 結果の要約の経路 (`GET /problems/{problem}/results`) の応答の読み方と送り方を確認する. */
class ResultsTest {
    private val resultsJson = """
        {"items": [
          {"id": "r3", "bundle": "解約の予測", "kind": "image", "created_at": "2026-12-01T09:30:00+09:00",
           "brief": {"decided": "解約を見分けます", "verdict": "reliable", "level": "good", "reason": "当てになる。accuracy は 91% です",
                     "next": "新しい顧客で試してください", "extra": 1}, "extra": 1},
          {"id": "r2", "bundle": "学習済みの分類", "kind": "ready", "created_at": "2026-11-30T21:05:00+09:00", "brief": null},
          {"id": "r1", "bundle": "新しい種類", "kind": "hologram", "created_at": null,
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
        val store = ConnectionStore(MemoryDataStore(), FakeTokenCipher())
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
        assertEquals(BriefLevel.Good, brief.levelType)
        assertEquals("当てになる。accuracy は 91% です", brief.reason)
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

        // 未知の値でも一覧の全体は読め, 型は「未知の値」になる
        assertEquals(BundleKind.Unrecognized, results[2].bundleKind)
        assertNull(results[2].createdAt)
        assertEquals(Verdict.Unrecognized, results[2].brief!!.verdictType)
        // 色も無ければ灰
        assertEquals(BriefLevel.Unknown, results[2].brief!!.levelType)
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
        // 色は level から決める. 黄と灰はどちらも判定のキーが unknown
        assertEquals(BriefLevel.Unclear, BriefLevel.of("unclear", Verdict.Unknown))
        assertEquals(BriefLevel.Unknown, BriefLevel.of("unknown", Verdict.Unknown))
        // 色を返さない古い ML-Studio では判定のキーから. unknown は古い名前の表の「注意」に合わせて黄
        assertEquals(BriefLevel.Good, BriefLevel.of(null, Verdict.Reliable))
        assertEquals(BriefLevel.Bad, BriefLevel.of(null, Verdict.Unreliable))
        assertEquals(BriefLevel.Unclear, BriefLevel.of(null, Verdict.Unknown))
        assertEquals(BriefLevel.Unknown, BriefLevel.of(null, Verdict.Unrecognized))
        assertEquals(BriefLevel.Unknown, BriefLevel.of("purple", Verdict.Unrecognized))
        assertEquals(BundleKind.Unrecognized, BundleKind.of(null))
        // 表の分類の推論パッケージ (ML-Studio は推論の段階の値 `table` をそのまま返す)
        assertEquals(BundleKind.Table, BundleKind.of("table"))
        assertEquals(BundleKind.Timeseries, BundleKind.of("timeseries"))
    }

    @Test
    fun readsExperimentVerdictLevelsAndReason() = runTest {
        val body = """
            {"items": [
              {"id": "g", "experiment_verdict": {"level": "good", "reason": "上回りました", "p_value": 0.1}},
              {"id": "u", "experiment_verdict": {"level": "unclear", "reason": "差があるとは言えません"}},
              {"id": "b", "experiment_verdict": {"level": "bad", "reason": "下回りました"}},
              {"id": "n", "experiment_verdict": {"level": null, "reason": "判定できません。"}},
              {"id": "m"}
            ]}
        """.trimIndent()
        val results = (call(body = body) { fetchResults("a1b2c3d4e5f6") }.first as ApiResult.Ok).value

        assertEquals(
            listOf(VerdictLevel.Good, VerdictLevel.Unclear, VerdictLevel.Bad, VerdictLevel.None),
            results.take(4).map { it.experimentVerdict!!.levelType },
        )
        assertEquals("上回りました", results[0].experimentVerdict!!.reason)
        assertEquals("判定できません。", results[3].experimentVerdict!!.reason)
        // 項目が無い (古い ML-Studio) は判定なし
        assertNull(results[4].experimentVerdict)
    }

    @Test
    fun readsUnknownAndBrokenVerdictWithoutFailing() = runTest {
        val body = """
            {"items": [
              {"id": "a", "experiment_verdict": {"level": "excellent", "reason": "新しい段階"}},
              {"id": "b", "experiment_verdict": {"level": 5, "reason": ["x"]}},
              {"id": "c", "experiment_verdict": "bad"},
              {"id": "d", "experiment_verdict": null},
              {"id": "e", "experiment_verdict": {"level": "bad", "reason": " "}},
              {"id": "f", "bundle": "最後まで読める"}
            ]}
        """.trimIndent()
        val results = (call(body = body) { fetchResults("a1b2c3d4e5f6") }.first as ApiResult.Ok).value

        assertEquals(6, results.size)
        // 知らない段階は灰と同じ. 見出しの文はそのまま残す
        assertEquals(VerdictLevel.None, results[0].experimentVerdict!!.levelType)
        assertEquals("新しい段階", results[0].experimentVerdict!!.reason)
        // 型が崩れた項目は null にして読む
        assertEquals(ExperimentVerdict(level = null, reason = null), results[1].experimentVerdict)
        assertEquals(ExperimentVerdict(), results[2].experimentVerdict)
        assertNull(results[3].experimentVerdict)
        // 空白だけの見出しは無いのと同じ
        assertEquals(ExperimentVerdict(level = "bad", reason = null), results[4].experimentVerdict)
        assertEquals("最後まで読める", results[5].bundle)
    }

    @Test
    fun mapsVerdictLevel() {
        assertEquals(VerdictLevel.Bad, VerdictLevel.of("bad"))
        assertEquals(VerdictLevel.None, VerdictLevel.of(null))
        assertEquals(VerdictLevel.None, VerdictLevel.of("BAD"))
    }

    @Test
    fun readsJobOnlyInIdentifierForm() = runTest {
        val body = """
            {"items": [
              {"id": "r4", "job": "a1b2c3d4e5f6"},
              {"id": "r3", "job": null},
              {"id": "r2", "job": 12},
              {"id": "r1", "job": "../x"},
              {"id": "u1", "job": "A1B2C3D4E5F6"},
              {"id": "u2", "job": "a1b2c3d4e5f60"},
              {"id": "u3", "job": "a1b2c3"},
              {"id": "r0"}
            ]}
        """.trimIndent()
        val results = (call(body = body) { fetchResults("a1b2c3d4e5f6") }.first as ApiResult.Ok).value

        // 形の合わない値 (大文字, 13 桁, 短い値) と型の違う値でも一覧の全体は読め, 12 桁の 16 進数の文字列だけを返す
        assertEquals(listOf("a1b2c3d4e5f6", null, null, null, null, null, null, null), results.map { it.job })
    }
}
