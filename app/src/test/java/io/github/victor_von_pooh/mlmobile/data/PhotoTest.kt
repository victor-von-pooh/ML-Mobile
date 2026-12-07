package io.github.victor_von_pooh.mlmobile.data

import io.github.victor_von_pooh.mlmobile.testing.FakeTokenCipher
import io.github.victor_von_pooh.mlmobile.testing.MemoryDataStore
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.plugins.HttpTimeoutConfig
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 写真の経路 (パッケージの一覧と, 写真を multipart で送る経路) の送り方と応答の読み方を確認する. */
class PhotoTest {
    private val token = "abcdefghijklmnopqrstuvwxyz012345"
    private val connection = Connection("http://mac.example.ts.net:8000", token)

    /** JPEG の先頭のバイト (FF D8 FF) を含む, 中身の見本. 改行や制御文字も混ぜて, 本文の中で探せるようにする. */
    private val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()) + "PHOTO-BYTES".encodeToByteArray()

    private val predictionJson = """
        {"id": "r9", "bundle": "図形の分類", "created_at": "2026-12-01T10:00:00+09:00",
         "classes": [{"name": "丸", "probability": 0.873}, {"name": "四角", "probability": 0.127}],
         "conclusion": "丸の可能性が高いです", "extra": 1}
    """.trimIndent()

    private fun engine(
        status: HttpStatusCode = HttpStatusCode.Created,
        body: String = predictionJson,
    ) = MockEngine { respond(body, status, headersOf(HttpHeaders.ContentType, "application/json")) }

    private suspend fun client(engine: MockEngine): StudioClient {
        val store = ConnectionStore(MemoryDataStore(), FakeTokenCipher())
        store.save(connection)
        return StudioClient(store, StudioApi(engine))
    }

    @Test
    fun readsPhotoBundles() = runTest {
        val engine = engine(
            HttpStatusCode.OK,
            """{"items": [{"id": "b1", "name": "図形の分類", "kind": "image"},
                          {"id": "b2", "name": null, "kind": "hologram", "extra": 1}, {"id": "b3"}]}""",
        )

        val result = client(engine).fetchPhotoBundles("a1b2c3d4e5f6")

        assertEquals(
            "http://mac.example.ts.net:8000/api/mobile/v1/problems/a1b2c3d4e5f6/photo-bundles",
            engine.requestHistory.single().url.toString(),
        )
        val bundles = (result as ApiResult.Ok).value
        assertEquals(listOf("b1", "b2", "b3"), bundles.map { it.id })
        assertEquals(BundleKind.Image, bundles[0].bundleKind)
        // 知らない種類と種類が無いものは「不明」の仲間
        assertEquals(BundleKind.Unrecognized, bundles[1].bundleKind)
        assertEquals(BundleKind.Unrecognized, bundles[2].bundleKind)
        assertNull(bundles[2].name)
    }

    @Test
    fun postsPhotoAsMultipartPartNamedPhoto() = runTest {
        val engine = engine()

        val result = client(engine).uploadPhoto("b1", jpeg)

        val request = engine.requestHistory.single()
        assertEquals(HttpMethod.Post, request.method)
        assertEquals("http://mac.example.ts.net:8000/api/mobile/v1/bundles/b1/photo", request.url.toString())
        // トークンは他の経路と同じヘッダーで付く
        assertEquals(token, request.headers["x-studio-token"])
        // 体は multipart/form-data
        val body = request.body
        assertTrue(body.contentType.toString(), body.contentType!!.match(ContentType.MultiPart.FormData))
        assertNotNull(body.contentType!!.parameter("boundary"))
        // 部分の名前は photo, ファイル名があり (ML-Studio はファイル名のある部分だけを写真として読む), 種類は JPEG
        val text = body.toByteArray().toString(Charsets.ISO_8859_1)
        assertTrue(text, text.contains("""name="photo""""))
        assertTrue(text, text.contains("""filename="photo.jpg""""))
        assertTrue(text, text.contains("Content-Type: image/jpeg"))
        // 中身はそのまま (縮小した JPEG の中身を書き換えない)
        assertTrue(text.contains(jpeg.toString(Charsets.ISO_8859_1)))

        // 201 の応答を読む
        val prediction = (result as ApiResult.Ok).value
        assertEquals("r9", prediction.id)
        assertEquals("図形の分類", prediction.bundle)
        assertEquals(listOf("丸", "四角"), prediction.classes.map { it.name })
        assertEquals(0.873, prediction.classes[0].probability, 1e-9)
        assertEquals("丸の可能性が高いです", prediction.conclusion)
    }

    @Test
    fun readsPredictionWithoutOptionalFields() = runTest {
        val result = client(engine(body = """{"id": "r1", "classes": [], "conclusion": ""}""")).uploadPhoto("b1", jpeg)

        val prediction = (result as ApiResult.Ok).value
        assertEquals("r1", prediction.id)
        assertNull(prediction.bundle)
        assertEquals(emptyList<PhotoClass>(), prediction.classes)
    }

    @Test
    fun readsRedVerdictWithoutClassesAndConclusion() = runTest {
        // 赤の実験から作ったパッケージの応答は classes と conclusion のキー自体を持たない
        val body = """
            {"id": "r2", "bundle": "図形の分類", "created_at": "2026-12-01T10:00:00+09:00",
             "experiment_verdict": {"level": "bad", "reason": "比べる相手を明らかに下回りました。", "text": "20 枚中 3 枚だけ当たりました"}}
        """.trimIndent()

        val prediction = (client(engine(body = body)).uploadPhoto("b1", jpeg) as ApiResult.Ok).value

        assertEquals("r2", prediction.id)
        assertEquals(emptyList<PhotoClass>(), prediction.classes)
        assertNull(prediction.conclusion)
        assertEquals(PhotoHeldVerdict("比べる相手を明らかに下回りました。", "20 枚中 3 枚だけ当たりました"), prediction.heldVerdict)
    }

    @Test
    fun readsRedVerdictWithNullTextAndOddValues() = runTest {
        val noText = """{"id": "r3", "experiment_verdict": {"level": "bad", "reason": "見出し", "text": null}}"""
        assertEquals(PhotoHeldVerdict("見出し", null), (client(engine(body = noText)).uploadPhoto("b1", jpeg) as ApiResult.Ok).value.heldVerdict)

        // 型の合わない値や空白だけの文でも応答の全体を読め, その項目だけ無しにする
        val odd = """{"id": "r4", "experiment_verdict": {"level": "bad", "reason": 5, "text": "  "}}"""
        assertEquals(PhotoHeldVerdict(null, null), (client(engine(body = odd)).uploadPhoto("b1", jpeg) as ApiResult.Ok).value.heldVerdict)
    }

    @Test
    fun ignoresNonRedOrMissingVerdict() = runTest {
        // experiment_verdict が無い (古い ML-Studio と, 緑, 黄, 灰, 判定なし) は従来どおり. 赤でない level と形の違う値も赤として扱わない
        for (verdict in listOf("", """, "experiment_verdict": null""", """, "experiment_verdict": {"level": "good", "reason": "上回りました"}""", """, "experiment_verdict": "bad"""")) {
            val body = """{"id": "r5", "classes": [{"name": "丸", "probability": 0.9}], "conclusion": "丸です"$verdict}"""
            val prediction = (client(engine(body = body)).uploadPhoto("b1", jpeg) as ApiResult.Ok).value
            assertNull(verdict, prediction.heldVerdict)
            assertEquals(listOf("丸"), prediction.classes.map { it.name })
            assertEquals("丸です", prediction.conclusion)
        }
    }

    @Test
    fun waitsLongerOnlyForPhotoRoute() = runTest {
        val engine = engine()
        val client = client(engine)

        client.uploadPhoto("b1", jpeg)
        client.fetchPhotoBundles("a1b2c3d4e5f6")

        // 推論は 120 秒まで待つ ML-Studio に余裕を加え, 150 秒まで待つ. 全体の時間 (request) と, 応答の途中で何も届かない時間 (socket) の両方を伸ばす
        // (socket を決めないと下の層の既定の 10 秒で切れる)
        val (photo, read) = engine.requestHistory
        val timeout = photo.getCapabilityOrNull(io.ktor.client.plugins.HttpTimeoutCapability)
        assertNotNull(timeout)
        assertEquals(150_000L, timeout!!.requestTimeoutMillis)
        assertEquals(150_000L, timeout.socketTimeoutMillis)
        // パッケージの一覧は他の読む経路と同じ 10 秒のまま (要求ごとの上書きが無い)
        val readTimeout: HttpTimeoutConfig? = read.getCapabilityOrNull(io.ktor.client.plugins.HttpTimeoutCapability)
        assertEquals(10_000L, readTimeout?.requestTimeoutMillis)
    }

    @Test
    fun sortsPhotoErrorsIntoProblems() = runTest {
        // ML-Studio の誤りの番号が, 画面で文を振り分けるための理由に分かれる
        val cases = mapOf(
            HttpStatusCode.BadRequest to ApiProblem.UnexpectedStatus(400),
            HttpStatusCode.PayloadTooLarge to ApiProblem.UnexpectedStatus(413),
            HttpStatusCode.UnsupportedMediaType to ApiProblem.UnexpectedStatus(415),
            HttpStatusCode.TooManyRequests to ApiProblem.TooManyFailures,
            HttpStatusCode.NotFound to ApiProblem.NotFound,
            HttpStatusCode.Unauthorized to ApiProblem.Unauthorized,
            HttpStatusCode.BadGateway to ApiProblem.ServerError(502),
        )
        for ((status, problem) in cases) {
            val result = client(engine(status, """{"detail": "x"}""")).uploadPhoto("b1", jpeg)

            assertEquals(status.toString(), ApiResult.Failed(problem), result)
        }
    }

    @Test
    fun doesNotSendWithoutConnectionOrToOtherHosts() = runTest {
        // 接続先が無ければ送らない
        val engine = engine()
        val empty = StudioClient(ConnectionStore(MemoryDataStore(), FakeTokenCipher()), StudioApi(engine))
        assertEquals(ApiResult.Failed(ApiProblem.NoConnection), empty.uploadPhoto("b1", jpeg))

        // ts.net の外の宛先にはトークンも写真も送らない
        val outside = Connection("http://evil.example.com:8000", token)
        val result = StudioApi(engine).postForm(outside, photoPath("b1")!!, photoParts(jpeg), PhotoPrediction.serializer(), 1_000L)
        assertEquals(
            ApiResult.Failed(ApiProblem.BadConnection(ConnectProblem.NotTailscaleAddress("http://evil.example.com:8000"))),
            result,
        )
        assertEquals(0, engine.requestHistory.size)
    }

    @Test
    fun doesNotSendWhenBundleIdIsNotAPathSegment() = runTest {
        val engine = engine()
        val client = client(engine)

        for (bundle in listOf("..", "a?b", "a%2Fb", "a b", "")) {
            assertEquals(bundle, ApiResult.Failed(ApiProblem.NotFound), client.uploadPhoto(bundle, jpeg))
        }
        assertEquals(0, engine.requestHistory.size)
    }

    @Test
    fun doesNotFollowRedirectWithPhoto() = runTest {
        // 別の宛先へ移れと応答されても付いて行かない (写真もトークンも他所へ送らない)
        val engine = MockEngine { request ->
            if (request.url.host == "mac.example.ts.net") {
                respond("", HttpStatusCode.Found, headersOf(HttpHeaders.Location, "http://evil.example.com/steal"))
            } else {
                respond(predictionJson, HttpStatusCode.Created)
            }
        }

        val result = client(engine).uploadPhoto("b1", jpeg)

        assertEquals(ApiResult.Failed(ApiProblem.UnexpectedStatus(302)), result)
        assertEquals(listOf("mac.example.ts.net"), engine.requestHistory.map { it.url.host })
    }

    @Test
    fun separatesTimeoutAfterSendingFromUnreachable() = runTest {
        // 送った後に応答が返らない時間切れは「届かない」と別の理由にする (推論は続いているかもしれないため)
        val timedOut = MockEngine { throw java.net.SocketTimeoutException("答えが来ない") }
        assertEquals(ApiResult.Failed(ApiProblem.TimedOut), client(timedOut).uploadPhoto("b1", jpeg))

        // 接続できないのは今まで通り「届かない」
        val refused = MockEngine { throw java.net.ConnectException("接続できない") }
        assertEquals(ApiResult.Failed(ApiProblem.Unreachable), client(refused).uploadPhoto("b1", jpeg))
    }

    @Test
    fun pathBuildersRequireIdentifierShape() {
        // 識別子は英数字と - と _ の 1 字から 128 字まで. 合わなければ経路を作らない (送らない)
        val builders = listOf<(String) -> String?>(
            ::photoPath, ::photoBundlesPath, ::trainingPath, ::curvePath, ::stopPath, ::resultsPath,
        )
        for (build in builders) {
            assertNotNull(build("a1-B_2"))
            assertNotNull(build("a".repeat(128)))
            for (bad in listOf("", "a/b", "..", "a?b", "a%2Fb", "a b", "a".repeat(129), "日本語", "a\nb")) {
                assertNull(bad, build(bad))
            }
        }
        assertEquals("/problems/p1/results", resultsPath("p1"))
        assertEquals("/jobs/j1/stop", stopPath("j1"))
    }

    @Test
    fun fetchesDoNotSendBadIdentifiers() = runTest {
        val engine = engine(HttpStatusCode.OK, """{"items": []}""")
        val client = client(engine)

        assertEquals(ApiResult.Failed(ApiProblem.NotFound), client.fetchPhotoBundles("a/b"))
        assertEquals(ApiResult.Failed(ApiProblem.NotFound), client.fetchResults("a?b"))
        assertEquals(ApiResult.Failed(ApiProblem.NotFound), client.fetchTraining(".."))
        assertEquals(ApiResult.Failed(ApiProblem.NotFound), client.fetchCurve("a/b"))
        assertEquals(ApiResult.Failed(ApiProblem.NotFound), client.stopJob("a%2F"))
        assertEquals(ApiResult.Failed(ApiProblem.NotFound), client.uploadPhoto("a/b", jpeg))
        assertEquals(0, engine.requestHistory.size)
    }
}
