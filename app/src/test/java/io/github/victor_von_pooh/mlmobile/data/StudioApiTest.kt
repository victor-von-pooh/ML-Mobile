package io.github.victor_von_pooh.mlmobile.data

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandler
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteChannel
import io.ktor.utils.io.writeFully
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.Serializable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.ConnectException
import java.net.UnknownHostException

/**
 * ML-Studio への問い合わせと, 応答から理由への振り分けを確認する.
 *
 * Ktor の MockEngine はネットワークに出ず, テストが決めた応答を返す. 送った要求も中で確認できる.
 * runTest は suspend の関数をテストの中で呼ぶための道具.
 */
class StudioApiTest {
    private val connection = Connection("http://mac.example.ts.net:8000", "secret-token")

    /** ML-Studio の `GET /info` の応答の見本. */
    private val infoJson = """
        {"name": "ML-Studio", "version": "0.4.0", "api_version": 1, "versions": [1],
         "machine": "mac", "now": "2026-11-30T21:00:00+09:00"}
    """.trimIndent()

    @Test
    fun readsInfoWithTokenHeader() = runTest {
        var path = ""
        var token: String? = null
        val api = api { request ->
            path = request.url.toString()
            token = request.headers["x-studio-token"]
            json(infoJson)
        }

        val result = api.fetchInfo(connection)

        assertEquals("http://mac.example.ts.net:8000/api/mobile/v1/info", path)
        assertEquals("secret-token", token)
        val info = (result as InfoResult.Ok).info
        assertEquals("ML-Studio", info.name)
        assertEquals("0.4.0", info.version)
        assertEquals("mac", info.machine)
    }

    @Test
    fun skipsUnknownFieldsAndAcceptsNull() = runTest {
        // ML-Studio は v1 の中で項目を追加してよく, 分からない値は null にする
        val api = api {
            json("""{"name": "ML-Studio", "version": null, "api_version": 1, "versions": [1, 2],
                "machine": null, "now": null, "added": {"x": 1}}""")
        }

        val result = api.fetchInfo(connection)

        assertEquals(InfoResult.Ok(StudioInfo(name = "ML-Studio", apiVersion = 1, versions = listOf(1, 2))), result)
    }

    @Test
    fun sortsStatusIntoProblems() = runTest {
        val cases = mapOf(
            HttpStatusCode.Unauthorized to ConnectProblem.Unauthorized,
            HttpStatusCode.TooManyRequests to ConnectProblem.TooManyFailures,
            HttpStatusCode.NotFound to ConnectProblem.NoMobileApi,
            HttpStatusCode.InternalServerError to ConnectProblem.UnexpectedStatus(500),
            HttpStatusCode.BadGateway to ConnectProblem.UnexpectedStatus(502),
        )
        for ((status, problem) in cases) {
            val api = api { json("""{"detail": "x"}""", status) }

            assertEquals(status.toString(), InfoResult.Failed(problem), api.fetchInfo(connection))
        }
    }

    @Test
    fun refusesWhenVersionOneIsMissing() = runTest {
        val api = api {
            json("""{"name": "ML-Studio", "version": "9.0.0", "api_version": 2, "versions": [2],
                "machine": "mac", "now": null}""")
        }

        assertEquals(
            InfoResult.Failed(ConnectProblem.UnsupportedApiVersion(listOf(2))),
            api.fetchInfo(connection),
        )
    }

    @Test
    fun refusesUnreadableBody() = runTest {
        // JSON でない, 名前が無い
        for (body in listOf("<html></html>", """{"version": "0.4.0", "versions": [1]}""")) {
            val api = api { json(body) }

            assertEquals(body, InfoResult.Failed(ConnectProblem.UnreadableBody), api.fetchInfo(connection))
        }
    }

    @Test
    fun reportsUnreachable() = runTest {
        // ネットワークの誤り (名前を解決できない, 接続できない, 時間切れ) は IOException の仲間で届く
        val api = api { throw IOException("接続できない") }

        assertEquals(InfoResult.Failed(ConnectProblem.Unreachable), api.fetchInfo(connection))
    }

    @Test
    fun doesNotFollowRedirects() = runTest {
        // ML-Studio を名乗る相手が別の宛先へ移れと応答しても, 付いて行かない (トークンを他所へ送らない)
        val engine = MockEngine { request ->
            if (request.url.host == "mac.example.ts.net") {
                respond(
                    content = "",
                    status = HttpStatusCode.Found,
                    headers = headersOf(HttpHeaders.Location, "http://evil.example.com/steal"),
                )
            } else {
                respond("""{"name": "x", "versions": [1]}""")
            }
        }

        val result = StudioApi(engine).fetchInfo(connection)

        assertEquals(InfoResult.Failed(ConnectProblem.UnexpectedStatus(302)), result)
        // 送ったのは ML-Studio の宛先への 1 つだけ
        assertEquals(listOf("mac.example.ts.net"), engine.requestHistory.map { it.url.host })
    }

    @Test
    fun refusesTooLargeBody() = runTest {
        // 上限を超える本文は読まない. 宣言された大きさが上限を超える場合と, 読んだ量が超える場合
        val large = """{"name": "${"a".repeat(StudioApi.MAX_BODY_BYTES.toInt())}", "versions": [1]}"""
        val api = api { json(large) }

        assertEquals(InfoResult.Failed(ConnectProblem.UnreadableBody), api.fetchInfo(connection))
    }

    @Test
    fun doesNotSendOutsideTailscale() = runTest {
        // 保存した値が書き換わっていても, ts.net の外の宛先には送らない
        val engine = MockEngine { json(infoJson) }
        val outside = Connection("http://evil.example.com:8000", "secret-token")

        val result = StudioApi(engine).fetchInfo(outside)

        assertEquals(InfoResult.Failed(ConnectProblem.NotTailscaleAddress("http://evil.example.com:8000")), result)
        assertEquals(0, engine.requestHistory.size)
    }

    /** QR コードから読んだ接続コードの見本. */
    private val link = PairingLink("http://mac.example.ts.net:8000", "AbCd-12_efGH3456")

    @Test
    fun pairSendsCodeWithoutToken() = runTest {
        val engine = MockEngine { request ->
            // 交換の前はトークンを持っていないので, ヘッダーにトークンを付けない
            assertNull(request.headers["x-studio-token"])
            assertEquals(HttpMethod.Post, request.method)
            assertEquals("http://mac.example.ts.net:8000/api/mobile/v1/pair", request.url.toString())
            val body = request.body as TextContent
            assertEquals("""{"code":"AbCd-12_efGH3456"}""", body.text)
            assertEquals("application/json", body.contentType.withoutParameters().toString())
            json("""{"token": "secret-token"}""")
        }

        val result = StudioApi(engine).pair(link)

        assertEquals(PairResult.Ok(Connection("http://mac.example.ts.net:8000", "secret-token")), result)
        assertEquals(1, engine.requestHistory.size)
    }

    @Test
    fun pairSendsDeviceName() = runTest {
        val engine = MockEngine { request ->
            val body = request.body as TextContent
            assertEquals("""{"code":"AbCd-12_efGH3456","name":"Pixel 8"}""", body.text)
            json("""{"token": "secret-token"}""")
        }

        val result = StudioApi(engine).pair(link, deviceName = "Pixel 8")

        assertEquals(PairResult.Ok(Connection("http://mac.example.ts.net:8000", "secret-token")), result)
    }

    @Test
    fun pairTidiesDeviceNameBeforeSending() = runTest {
        val engine = MockEngine { request ->
            val body = request.body as TextContent
            assertEquals("""{"code":"AbCd-12_efGH3456","name":"Pixel 8"}""", body.text)
            json("""{"token": "secret-token"}""")
        }

        val result = StudioApi(engine).pair(link, deviceName = " Pixel\n 8\u0000 ")

        assertEquals(PairResult.Ok(Connection("http://mac.example.ts.net:8000", "secret-token")), result)
    }

    @Test
    fun pairOmitsEmptyDeviceName() = runTest {
        val engine = MockEngine { request ->
            assertEquals("""{"code":"AbCd-12_efGH3456"}""", (request.body as TextContent).text)
            json("""{"token": "secret-token"}""")
        }

        val api = StudioApi(engine)
        api.pair(link, deviceName = null)
        api.pair(link, deviceName = "")
        api.pair(link, deviceName = " \n\t")

        assertEquals(3, engine.requestHistory.size)
    }

    @Test
    fun pairSortsStatusIntoProblems() = runTest {
        val cases = mapOf(
            // 期限切れ, 使用済み, 合わない接続コードは同じ 401
            HttpStatusCode.Unauthorized to ConnectProblem.CodeRejected,
            HttpStatusCode.PayloadTooLarge to ConnectProblem.CodeTooLarge,
            HttpStatusCode.TooManyRequests to ConnectProblem.TooManyFailures,
            HttpStatusCode.NotFound to ConnectProblem.NoMobileApi,
            HttpStatusCode.BadGateway to ConnectProblem.UnexpectedStatus(502),
            HttpStatusCode.Found to ConnectProblem.UnexpectedStatus(302),
        )
        for ((status, problem) in cases) {
            val api = api { json("""{"detail": "x"}""", status) }

            assertEquals(status.toString(), PairResult.Failed(problem), api.pair(link))
        }
    }

    @Test
    fun pairRefusesUnusableToken() = runTest {
        // トークンが無い, ヘッダーに入れられない文字を含む, JSON でない
        val tooLong = "a".repeat(ConnectLink.MAX_TOKEN_LENGTH + 1)
        for (body in listOf("""{"detail": "x"}""", """{"token": "a b"}""", """{"token": ""}""", """{"token": "$tooLong"}""", "<html></html>")) {
            val api = api { json(body) }

            assertEquals(body, PairResult.Failed(ConnectProblem.UnreadableBody), api.pair(link))
        }
    }

    @Test
    fun pairReportsUnreachableBeforeSending() = runTest {
        // 名前を解決できない, 接続できない: 接続コードはまだ送っていない
        for (error in listOf(UnknownHostException("x"), ConnectException("x"))) {
            val api = api { throw error }

            assertEquals(error.toString(), PairResult.Failed(ConnectProblem.Unreachable), api.pair(link))
        }
    }

    @Test
    fun pairReportsInterruptedAfterSending() = runTest {
        // 応答を待つ間に切れた: ML-Studio が交換を済ませたかもしれない
        val api = api { throw IOException("途中で切れた") }

        assertEquals(PairResult.Failed(ConnectProblem.PairInterrupted), api.pair(link))
    }

    @Test
    fun pairDoesNotSendOutsideTailscaleOrBrokenCode() = runTest {
        val engine = MockEngine { json("""{"token": "secret-token"}""") }
        val api = StudioApi(engine)

        assertEquals(
            PairResult.Failed(ConnectProblem.NotTailscaleAddress("http://evil.example.com:8000")),
            api.pair(PairingLink("http://evil.example.com:8000", "AbCd-12_efGH3456")),
        )
        assertEquals(
            PairResult.Failed(ConnectProblem.BrokenLink),
            api.pair(PairingLink("http://mac.example.ts.net:8000", "a\"b")),
        )
        assertEquals(0, engine.requestHistory.size)
    }

    @Test
    fun pairDoesNotFollowRedirects() = runTest {
        // 転送の応答に付いて行かず, 接続コードを他の宛先に送らない
        val engine = MockEngine { request ->
            if (request.url.host == "mac.example.ts.net") {
                respond(
                    content = "",
                    status = HttpStatusCode.TemporaryRedirect,
                    headers = headersOf(HttpHeaders.Location, "http://evil.example.com/steal"),
                )
            } else {
                json("""{"token": "stolen"}""")
            }
        }

        assertEquals(PairResult.Failed(ConnectProblem.UnexpectedStatus(307)), StudioApi(engine).pair(link))
        assertEquals(listOf("mac.example.ts.net"), engine.requestHistory.map { it.url.host })
    }

    /** 一覧の応答の 1 件の見本の型. */
    @Serializable
    private data class Item(val id: String)

    @Test
    fun getReadsItemsWithQuery() = runTest {
        val engine = MockEngine { request ->
            assertEquals("/api/mobile/v1/events", request.url.encodedPath)
            // 値は URL の形に符号化して送られ, ML-Studio の側で元の値に戻る
            assertEquals("2026-11-30T21:00:00+09:00", request.url.parameters["since"])
            assertEquals("secret-token", request.headers["x-studio-token"])
            json("""{"items": [{"id": "a", "added": 1}, {"id": "b"}], "now": "x"}""")
        }

        val result = StudioApi(engine).get(
            connection,
            "/events",
            ItemList.serializer(Item.serializer()),
            query = mapOf("since" to "2026-11-30T21:00:00+09:00"),
        )

        assertEquals(ApiResult.Ok(ItemList(listOf(Item("a"), Item("b")))), result)
    }

    @Test
    fun getSortsStatusIntoProblems() = runTest {
        val cases = mapOf(
            HttpStatusCode.Unauthorized to ApiProblem.Unauthorized,
            HttpStatusCode.TooManyRequests to ApiProblem.TooManyFailures,
            HttpStatusCode.NotFound to ApiProblem.NotFound,
            HttpStatusCode.InternalServerError to ApiProblem.ServerError(500),
            HttpStatusCode.BadGateway to ApiProblem.ServerError(502),
            HttpStatusCode.ServiceUnavailable to ApiProblem.ServerError(503),
            HttpStatusCode.BadRequest to ApiProblem.UnexpectedStatus(400),
            HttpStatusCode.Found to ApiProblem.UnexpectedStatus(302),
        )
        for ((status, problem) in cases) {
            val api = api { json("""{"detail": "x"}""", status) }

            assertEquals(status.toString(), ApiResult.Failed(problem), api.get(connection, "/problems", Item.serializer()))
        }
    }

    @Test
    fun getReportsUnreachableAndUnreadable() = runTest {
        assertEquals(
            ApiResult.Failed(ApiProblem.Unreachable),
            api { throw java.net.ConnectException("接続できない") }.get(connection, "/problems", Item.serializer()),
        )
        // 送る前の失敗と見分けられないネットワークの失敗は, 送った後に切れたものとして扱う (届いている場合があるため)
        assertEquals(
            ApiResult.Failed(ApiProblem.LostAfterSending),
            api { throw IOException("途中で切れた") }.get(connection, "/problems", Item.serializer()),
        )
        assertEquals(
            ApiResult.Failed(ApiProblem.UnreadableBody),
            api { json("""{"items": 1}""") }.get(connection, "/problems", ItemList.serializer(Item.serializer())),
        )
    }

    @Test
    fun stopsReadingTooLargeBody() = runTest {
        // 大きさを宣言せずに 32 MiB を流し続ける応答. 上限の 1 つ先まで読んだら, 残りを読まずに捨てる
        // (本文を全て読んでから返すと, 書き込む側が最後まで書き切ってしまう)
        val chunk = ByteArray(8 * 1024) { 'a'.code.toByte() }
        val total = 32L * 1024 * 1024
        var written = 0L
        val engine = MockEngine {
            val body = ByteChannel()
            // 書き込む側は別のスレッドで動かす. 読む側が読むのをやめると, 書く途中で止められる
            backgroundScope.launch(Dispatchers.Default) {
                try {
                    while (written < total) {
                        body.writeFully(chunk)
                        body.flush()
                        written += chunk.size
                    }
                    body.close()
                } catch (_: Throwable) {
                    // 読み手が読むのをやめて閉じた
                }
            }
            respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        }

        val result = StudioApi(engine).get(connection, "/problems", Item.serializer())

        assertEquals(ApiResult.Failed(ApiProblem.UnreadableBody), result)
        // 書けたのは上限と通り道の溜め (数 MiB) の分だけで, 32 MiB の 4 分の 1 にも届かない
        assertTrue("書けた量: $written", written < total / 4)
    }

    @Test
    fun getDoesNotSendBadPath() = runTest {
        // 識別子に `/` や `..` や `?` や `%` を混ぜて別の経路を呼ばせない. ML-Studio と同じく 404 とし, 送らない
        val engine = MockEngine { json("""{"id": "x"}""") }
        val api = StudioApi(engine)
        for (path in listOf("", "problems", "/", "/problems/../info", "/problems/a?b", "/problems/a%2Fb", "/problems//a", "/" + "a".repeat(129))) {
            assertEquals(path, ApiResult.Failed(ApiProblem.NotFound), api.get(connection, path, Item.serializer()))
        }
        assertEquals(0, engine.requestHistory.size)
    }

    @Test
    fun getDoesNotSendOutsideTailscale() = runTest {
        val engine = MockEngine { json("""{"id": "x"}""") }
        val outside = Connection("http://evil.example.com:8000", "secret-token")

        val result = StudioApi(engine).get(outside, "/problems", Item.serializer())

        assertEquals(
            ApiResult.Failed(ApiProblem.BadConnection(ConnectProblem.NotTailscaleAddress("http://evil.example.com:8000"))),
            result,
        )
        assertEquals(0, engine.requestHistory.size)
    }

    /** [handler] で応答する MockEngine を下の層にした StudioApi を作る. */
    private fun api(handler: MockRequestHandler) = StudioApi(MockEngine(handler))

    /** JSON の応答を返す. MockEngine の応答を返す処理の中で使う. */
    private fun io.ktor.client.engine.mock.MockRequestHandleScope.json(
        body: String,
        status: HttpStatusCode = HttpStatusCode.OK,
    ) = respond(
        content = body,
        status = status,
        headers = headersOf(HttpHeaders.ContentType, "application/json"),
    )
}
