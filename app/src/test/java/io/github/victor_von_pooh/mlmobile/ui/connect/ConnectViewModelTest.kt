package io.github.victor_von_pooh.mlmobile.ui.connect

import io.github.victor_von_pooh.mlmobile.data.ConnectProblem
import io.github.victor_von_pooh.mlmobile.data.Connection
import io.github.victor_von_pooh.mlmobile.data.ConnectionStore
import io.github.victor_von_pooh.mlmobile.data.StudioApi
import io.github.victor_von_pooh.mlmobile.testing.FakeTokenCipher
import io.github.victor_von_pooh.mlmobile.testing.MemoryDataStore
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.MockRequestHandler
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.net.ConnectException

/**
 * ML-Studio との接続の画面の動き (ViewModel) を調べる.
 *
 * viewModelScope は画面のスレッド (Dispatchers.Main) で動くが, JVM のテストには画面のスレッドが無い.
 * そこで Dispatchers.setMain でテストのスレッドに差し替え, runTest の時計 (仮の時間) で進める.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ConnectViewModelTest {
    private val url = "http://mac.example.ts.net:8000"
    private val token = "abcdefghijklmnopqrstuvwxyz012345"
    private val code = "AbCd-12_efGH3456"
    private val link = "mlstudio://connect?v=2&url=http%3A%2F%2Fmac.example.ts.net%3A8000&code=$code"
    private val infoJson = """{"name": "ML-Studio", "version": "0.4.0", "api_version": 1, "versions": [1]}"""
    private val pairJson = """{"token": "$token"}"""

    /**
     * 名前の読み出しを, テストの時間に従うスレッドで動かす ConnectViewModel を作る
     * (本物の `Dispatchers.IO` だと `advanceUntilIdle` が待たないため).
     */
    private fun viewModelOf(
        store: ConnectionStore,
        api: StudioApi,
        notices: ForgetNotices = ForgetNotices(),
        deviceName: () -> String? = { null },
    ) = ConnectViewModel(store, api, UnconfinedTestDispatcher(), notices, deviceName)

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun savesOnlyWhenConnected() = runTest {
        val store = ConnectionStore(MemoryDataStore(), FakeTokenCipher())
        val viewModel = viewModelOf(store, api { request -> studio(request) })
        advanceUntilIdle()
        assertEquals(ConnectStatus.NoConnection, viewModel.state.value.status)

        viewModel.onScanned(link)
        advanceUntilIdle()

        assertEquals("ML-Studio", (viewModel.state.value.status as ConnectStatus.Connected).info.name)
        assertEquals(Connection(url, token), store.connection.first())
        assertEquals(true, viewModel.state.value.hasSaved)
    }

    @Test
    fun sendsDeviceNameWhenPairing() = runTest {
        val engine = mockEngine { request -> studio(request) }
        val viewModel = viewModelOf(ConnectionStore(MemoryDataStore(), FakeTokenCipher()), StudioApi(engine)) { "Pixel 8" }

        viewModel.onScanned(link)
        advanceUntilIdle()

        val body = (engine.requestHistory.first().body as TextContent).text
        val expected = """{"code":"$code","name":"Pixel 8"}"""
        assertEquals(expected, body)
    }

    @Test
    fun pairsWithoutNameWhenNameIsNull() = runTest {
        val engine = mockEngine { request -> studio(request) }
        val viewModel = viewModelOf(ConnectionStore(MemoryDataStore(), FakeTokenCipher()), StudioApi(engine)) { null }

        viewModel.onScanned(link)
        advanceUntilIdle()

        val body = (engine.requestHistory.first().body as TextContent).text
        val expected = """{"code":"$code"}"""
        assertEquals(expected, body)
        assertEquals(true, viewModel.state.value.status is ConnectStatus.Connected)
    }

    @Test
    fun pairsBeforeSendingToken() = runTest {
        // 先に接続コードをトークン無しで送り, 受け取ったトークンで /info を読む
        val engine = mockEngine { request -> studio(request) }
        val viewModel = viewModelOf(ConnectionStore(MemoryDataStore(), FakeTokenCipher()), StudioApi(engine))

        viewModel.onScanned(link)
        advanceUntilIdle()

        val sent = engine.requestHistory.map { it.url.encodedPath to it.headers["x-studio-token"] }
        assertEquals(listOf("/api/mobile/v1/pair" to null, "/api/mobile/v1/info" to token), sent)
    }

    @Test
    fun doesNotSaveWhenCodeIsRejected() = runTest {
        val store = ConnectionStore(MemoryDataStore(), FakeTokenCipher())
        val engine = mockEngine { json("""{"detail": "x"}""", HttpStatusCode.Unauthorized) }
        val viewModel = viewModelOf(store, StudioApi(engine))

        viewModel.onScanned(link)
        advanceUntilIdle()

        assertEquals(ConnectStatus.Failed(ConnectProblem.CodeRejected), viewModel.state.value.status)
        assertNull(store.connection.first())
        // 交換に失敗したら /info は読まない
        assertEquals(1, engine.requestHistory.size)
    }

    @Test
    fun doesNotSaveWhenInfoIsRefused() = runTest {
        // 交換できても, /info が読めなければ保存しない
        val store = ConnectionStore(MemoryDataStore(), FakeTokenCipher())
        val viewModel = viewModelOf(
            store,
            api { request -> studio(request, info = { json("""{"detail": "x"}""", HttpStatusCode.Unauthorized) }) },
        )

        viewModel.onScanned(link)
        advanceUntilIdle()

        assertEquals(ConnectStatus.Failed(ConnectProblem.Unauthorized), viewModel.state.value.status)
        assertNull(store.connection.first())
    }

    @Test
    fun retriesWithReceivedTokenAfterPairing() = runTest {
        // 交換の後に /info が届かなかったら, 「もう一度接続する」は受け取ったトークンで /info だけを再読み込みする
        // (接続コードは 1 回で使えなくなるため)
        var infoReachable = false
        // MockEngine の requestHistory は投げた (届かなかった) 要求を残さないので, 送った経路を自分で記録する
        val paths = mutableListOf<String>()
        val engine = mockEngine { request ->
            paths += request.url.encodedPath
            studio(request, info = { if (infoReachable) json(infoJson) else throw IOException("接続できない") })
        }
        val store = ConnectionStore(MemoryDataStore(), FakeTokenCipher())
        val viewModel = viewModelOf(store, StudioApi(engine))
        viewModel.onScanned(link)
        advanceUntilIdle()
        assertEquals(ConnectStatus.Failed(ConnectProblem.Unreachable), viewModel.state.value.status)

        infoReachable = true
        viewModel.retry()
        advanceUntilIdle()

        assertTrue(viewModel.state.value.status is ConnectStatus.Connected)
        assertEquals(Connection(url, token), store.connection.first())
        assertEquals(listOf("/api/mobile/v1/pair", "/api/mobile/v1/info", "/api/mobile/v1/info"), paths)
    }

    @Test
    fun retriesPairingWhenItDidNotReach() = runTest {
        // 交換の要求を送る前に失敗したとき (接続できない) は, 同じ接続コードの交換からやり直す
        var pairReachable = false
        val paths = mutableListOf<String>()
        val engine = mockEngine { request ->
            paths += request.url.encodedPath
            studio(request, pair = { if (pairReachable) json(pairJson) else throw ConnectException("接続できない") })
        }
        val viewModel = viewModelOf(ConnectionStore(MemoryDataStore(), FakeTokenCipher()), StudioApi(engine))
        viewModel.onScanned(link)
        advanceUntilIdle()
        assertEquals(ConnectStatus.Failed(ConnectProblem.Unreachable), viewModel.state.value.status)

        pairReachable = true
        viewModel.retry()
        advanceUntilIdle()

        assertTrue(viewModel.state.value.status is ConnectStatus.Connected)
        assertEquals(listOf("/api/mobile/v1/pair", "/api/mobile/v1/pair", "/api/mobile/v1/info"), paths)
    }

    @Test
    fun doesNotRetryPairingAfterSending() = runTest {
        // 送った後に切れたときは, 接続コードが消えたかもしれないので「もう一度接続する」で交換し直さない
        val paths = mutableListOf<String>()
        val engine = mockEngine { request ->
            paths += request.url.encodedPath
            studio(request, pair = { throw IOException("途中で切れた") })
        }
        val viewModel = viewModelOf(ConnectionStore(MemoryDataStore(), FakeTokenCipher()), StudioApi(engine))
        viewModel.onScanned(link)
        advanceUntilIdle()
        assertEquals(ConnectStatus.Failed(ConnectProblem.PairInterrupted), viewModel.state.value.status)

        viewModel.retry()
        advanceUntilIdle()

        assertEquals(listOf("/api/mobile/v1/pair"), paths)
    }

    @Test
    fun doesNotAskStudioWhenLinkIsOld() = runTest {
        val engine = mockEngine { json(infoJson) }
        val viewModel = viewModelOf(ConnectionStore(MemoryDataStore(), FakeTokenCipher()), StudioApi(engine))

        viewModel.onScanned("mlstudio://connect?v=1&url=http%3A%2F%2Fmac.example.ts.net%3A8000&token=$token")
        advanceUntilIdle()

        assertEquals(ConnectStatus.Failed(ConnectProblem.OldLink), viewModel.state.value.status)
        assertEquals(0, engine.requestHistory.size)
    }

    @Test
    fun forgetStopsChecking() = runTest {
        // ML-Studio の応答を止めておき, 応答する前に「接続先を削除」をタップする
        val answer = CompletableDeferred<Unit>()
        val store = ConnectionStore(MemoryDataStore(), FakeTokenCipher())
        val viewModel = viewModelOf(
            store,
            api { request ->
                answer.await()
                studio(request)
            },
        )
        viewModel.onScanned(link)
        runCurrent()
        assertEquals(ConnectStatus.Checking, viewModel.state.value.status)

        viewModel.forget()
        answer.complete(Unit)
        advanceUntilIdle()

        // 止めた問い合わせの応答で「接続しました」にならず, 保存もしない
        assertEquals(ConnectStatus.NoConnection, viewModel.state.value.status)
        assertNull(store.connection.first())
    }

    @Test
    fun scanningADifferentUrlAddsInsteadOfReplacing() = runTest {
        val store = ConnectionStore(MemoryDataStore(), FakeTokenCipher())
        store.save(Connection("http://lab.example.ts.net:8000", "lab-token"), "研究室の Mac")
        val viewModel = viewModelOf(store, api { request -> studio(request) })
        advanceUntilIdle()

        viewModel.onScanned(link)
        advanceUntilIdle()

        assertEquals(Connection(url, token), store.connection.first())
        assertEquals(listOf(url, "http://lab.example.ts.net:8000"), store.studios.first().map { it.url })
        // 名前は ML-Studio の /info の名前を保存する
        assertEquals("ML-Studio", store.studios.first().first().name)
    }

    @Test
    fun scanningWhenFullIsRefusedBeforePairing() = runTest {
        val store = ConnectionStore(MemoryDataStore(), FakeTokenCipher())
        repeat(ConnectionStore.MAX_STUDIOS) { store.save(Connection("http://s$it.example.ts.net:8000", "t$it")) }
        val engine = mockEngine { request -> studio(request) }
        val viewModel = viewModelOf(store, StudioApi(engine))
        advanceUntilIdle()

        viewModel.onScanned(link)
        advanceUntilIdle()

        assertEquals(ConnectStatus.Failed(ConnectProblem.StudioLimit), viewModel.state.value.status)
        // 使い捨ての接続コードを送っていない
        assertTrue(engine.requestHistory.none { it.url.encodedPath.endsWith("/pair") })
        assertEquals(ConnectionStore.MAX_STUDIOS, store.studios.first().size)
    }

    @Test
    fun forgetSwitchesToTheNextSavedStudio() = runTest {
        val store = ConnectionStore(MemoryDataStore(), FakeTokenCipher())
        store.save(Connection("http://lab.example.ts.net:8000", "lab-token"))
        store.save(Connection(url, token))
        val viewModel = viewModelOf(store, api { json(infoJson) })
        advanceUntilIdle()

        viewModel.forget()
        advanceUntilIdle()

        assertEquals("http://lab.example.ts.net:8000", store.connection.first()?.url)
        assertEquals("ML-Studio", (viewModel.state.value.status as ConnectStatus.Connected).info.name)
        // 替わったことを案内に表示する (名前が無い接続先は宛先)
        assertEquals(ForgetNotice("ML-Studio", "http://lab.example.ts.net:8000"), viewModel.state.value.forgetNotice)
    }

    @Test
    fun forgetPostsNoticeThatOutlivesTheViewModel() = runTest {
        val store = ConnectionStore(MemoryDataStore(), FakeTokenCipher())
        store.save(Connection("http://lab.example.ts.net:8000", "lab-token"))
        store.save(Connection(url, token))
        val notices = ForgetNotices()
        val viewModel = viewModelOf(store, api { json(infoJson) }, notices = notices)
        advanceUntilIdle()

        viewModel.forget()
        advanceUntilIdle()

        // 接続の画面を離れて ViewModel が消えても読めるよう, 置き場に残る
        assertEquals(ForgetNotice("ML-Studio", "http://lab.example.ts.net:8000"), notices.notice.value)
    }

    @Test
    fun forgetWithoutOtherStudioPostsNoNotice() = runTest {
        val store = ConnectionStore(MemoryDataStore(), FakeTokenCipher())
        store.save(Connection(url, token))
        val notices = ForgetNotices()
        val viewModel = viewModelOf(store, api { json(infoJson) }, notices = notices)
        advanceUntilIdle()

        viewModel.forget()
        advanceUntilIdle()

        assertNull(notices.notice.value)
    }

    @Test
    fun connectsSavedOnStart() = runTest {
        val store = ConnectionStore(MemoryDataStore(), FakeTokenCipher())
        store.save(Connection(url, token))

        val viewModel = viewModelOf(store, api { json(infoJson) })
        advanceUntilIdle()

        assertEquals("ML-Studio", (viewModel.state.value.status as ConnectStatus.Connected).info.name)
    }

    @Test
    fun opensMainOnlyWhenSavedConnectsOnStart() = runTest {
        // アプリを開いて保存した接続先に接続できたら, 接続した後の画面へ進む
        val store = ConnectionStore(MemoryDataStore(), FakeTokenCipher())
        store.save(Connection(url, token))
        val viewModel = viewModelOf(store, api { request -> studio(request) })
        advanceUntilIdle()

        assertTrue(viewModel.state.value.restored)
        assertTrue(shouldOpenMain(viewModel.state.value, autoOpen = true))
        // 接続した後の画面から戻ってきたときは進まない
        assertFalse(shouldOpenMain(viewModel.state.value, autoOpen = false))

        // QR コードをもう一度読み取って接続できたときは, ML-Studio の名前を見せるために進まない
        viewModel.onScanned(link)
        advanceUntilIdle()

        assertFalse(viewModel.state.value.restored)
        assertFalse(shouldOpenMain(viewModel.state.value, autoOpen = true))
    }

    @Test
    fun doesNotOpenMainWhenSavedIsRefused() = runTest {
        val store = ConnectionStore(MemoryDataStore(), FakeTokenCipher())
        store.save(Connection(url, token))
        val viewModel = viewModelOf(store, api { json("""{"detail": "x"}""", HttpStatusCode.Unauthorized) })
        advanceUntilIdle()

        assertEquals(ConnectStatus.Failed(ConnectProblem.Unauthorized), viewModel.state.value.status)
        assertFalse(shouldOpenMain(viewModel.state.value, autoOpen = true))
    }

    @Test
    fun clearsSavedOutsideTailscale() = runTest {
        // 保存した値が書き換わって ts.net の外を指していたら, 送らずに消す
        val store = ConnectionStore(MemoryDataStore(), FakeTokenCipher())
        store.save(Connection("http://evil.example.com:8000", token))
        val engine = mockEngine { json(infoJson) }

        val viewModel = viewModelOf(store, StudioApi(engine))
        advanceUntilIdle()

        assertEquals(
            ConnectStatus.Failed(ConnectProblem.NotTailscaleAddress("http://evil.example.com:8000")),
            viewModel.state.value.status,
        )
        assertNull(store.connection.first())
        assertEquals(0, engine.requestHistory.size)
    }

    @Test
    fun asksToReopenTheAppWhenSavedTokenIsTemporarilyUnreadable() = runTest {
        // 一時の不具合で読めないときは, 消さず, 何も保存していないのとは別の案内を表示する
        val cipher = FakeTokenCipher()
        val store = ConnectionStore(MemoryDataStore(), cipher)
        store.save(Connection(url, token))
        cipher.decryptFailsTemporarily = true
        val engine = mockEngine { json(infoJson) }

        val viewModel = viewModelOf(store, StudioApi(engine))
        advanceUntilIdle()

        assertEquals(ConnectStatus.Failed(ConnectProblem.SavedTokenTemporarilyUnreadable), viewModel.state.value.status)
        assertEquals(0, engine.requestHistory.size)
        // 保存した値は消えていない
        cipher.decryptFailsTemporarily = false
        assertEquals(Connection(url, token), store.connection.first())
    }

    @Test
    fun asksToScanAgainWhenSavedTokenCannotBeRead() = runTest {
        // 鍵が無くなって保存したトークンを復号できないときは, 消して, QR コードをもう一度読み取る案内を表示する
        val cipher = FakeTokenCipher()
        val store = ConnectionStore(MemoryDataStore(), cipher)
        store.save(Connection(url, token))
        cipher.keyLost = true
        val engine = mockEngine { json(infoJson) }

        val viewModel = viewModelOf(store, StudioApi(engine))
        advanceUntilIdle()

        assertEquals(ConnectStatus.Failed(ConnectProblem.SavedTokenUnreadable), viewModel.state.value.status)
        assertFalse(viewModel.state.value.hasSaved)
        assertFalse(shouldOpenMain(viewModel.state.value, autoOpen = true))
        // 読めないトークンで ML-Studio に問い合わせない
        assertEquals(0, engine.requestHistory.size)
        assertNull(store.connection.first())
    }

    @Test
    fun savesAgainAfterTheTokenWasDiscarded() = runTest {
        val cipher = FakeTokenCipher()
        val store = ConnectionStore(MemoryDataStore(), cipher)
        store.save(Connection(url, token))
        cipher.keyLost = true
        val viewModel = viewModelOf(store, api { request -> studio(request) })
        advanceUntilIdle()

        // 鍵が戻った後に QR コードをもう一度読み取る
        cipher.keyLost = false
        viewModel.onScanned(link)
        advanceUntilIdle()

        assertTrue(viewModel.state.value.status is ConnectStatus.Connected)
        assertEquals(Connection(url, token), store.connection.first())
        assertFalse(store.wasDiscarded())
    }

    @Test
    fun failsWhenTheTokenCannotBeEncrypted() = runTest {
        // 暗号にできないときは, 接続できても保存できない. 接続できたことにはしない
        val cipher = FakeTokenCipher().apply { failEncrypt = true }
        val store = ConnectionStore(MemoryDataStore(), cipher)
        val viewModel = viewModelOf(store, api { request -> studio(request) })
        advanceUntilIdle()

        viewModel.onScanned(link)
        advanceUntilIdle()

        assertEquals(ConnectStatus.Failed(ConnectProblem.CannotSaveToken), viewModel.state.value.status)
        assertNull(store.connection.first())

        // 直った後の「もう一度接続する」で保存できる
        cipher.failEncrypt = false
        viewModel.retry()
        advanceUntilIdle()
        assertTrue(viewModel.state.value.status is ConnectStatus.Connected)
        assertEquals(Connection(url, token), store.connection.first())
    }

    /** テストの時計で動く MockEngine (ネットワークの応答を待つ間も仮の時間で進めるため). */
    private fun TestScope.mockEngine(handler: MockRequestHandler) = MockEngine(
        MockEngineConfig().apply {
            dispatcher = UnconfinedTestDispatcher(testScheduler)
            addHandler(handler)
        },
    )

    private fun TestScope.api(handler: MockRequestHandler) = StudioApi(mockEngine(handler))

    /**
     * ML-Studio の見本. 経路で応答を分け, `POST /pair` には [pair], `GET /info` には [info] で応答する.
     *
     * 引数の既定は, 交換できて /info も読める応答. 片方だけ変えたいときは名前を付けて渡す.
     */
    private suspend fun MockRequestHandleScope.studio(
        request: HttpRequestData,
        pair: suspend MockRequestHandleScope.() -> HttpResponseData = { json(pairJson) },
        info: suspend MockRequestHandleScope.() -> HttpResponseData = { json(infoJson) },
    ): HttpResponseData =
        when (request.url.encodedPath) {
            "/api/mobile/v1/pair" -> pair()
            "/api/mobile/v1/info" -> info()
            else -> json("""{"detail": "x"}""", HttpStatusCode.NotFound)
        }

    private fun MockRequestHandleScope.json(
        body: String,
        status: HttpStatusCode = HttpStatusCode.OK,
    ) = respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))
}
