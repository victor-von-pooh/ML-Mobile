package io.github.victor_von_pooh.mlmobile.ui.connect

import io.github.victor_von_pooh.mlmobile.data.ConnectProblem
import io.github.victor_von_pooh.mlmobile.data.Connection
import io.github.victor_von_pooh.mlmobile.data.ConnectionStore
import io.github.victor_von_pooh.mlmobile.data.StudioApi
import io.github.victor_von_pooh.mlmobile.testing.MemoryDataStore
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.MockRequestHandler
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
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

/**
 * 殻との接続の画面の動き (ViewModel) を確かめる.
 *
 * viewModelScope は画面の糸 (Dispatchers.Main) で動くが, JVM のテストには画面の糸が無い.
 * そこで Dispatchers.setMain でテストの糸に差し替え, runTest の時計 (仮の時間) で進める.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ConnectViewModelTest {
    private val url = "http://mac.example.ts.net:8000"
    private val token = "abcdefghijklmnopqrstuvwxyz012345"
    private val link = "mlstudio://connect?v=1&url=http%3A%2F%2Fmac.example.ts.net%3A8000&token=$token"
    private val infoJson = """{"name": "ML-Studio", "version": "0.4.0", "api_version": 1, "versions": [1]}"""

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
        val store = ConnectionStore(MemoryDataStore())
        val viewModel = ConnectViewModel(store, api { json(infoJson) })
        advanceUntilIdle()
        assertEquals(ConnectStatus.NoConnection, viewModel.state.value.status)

        viewModel.onScanned(link)
        advanceUntilIdle()

        assertEquals("ML-Studio", (viewModel.state.value.status as ConnectStatus.Connected).info.name)
        assertEquals(Connection(url, token), store.connection.first())
        assertEquals(true, viewModel.state.value.hasSaved)
    }

    @Test
    fun doesNotSaveWhenRefused() = runTest {
        val store = ConnectionStore(MemoryDataStore())
        val viewModel = ConnectViewModel(store, api { json("""{"detail": "x"}""", HttpStatusCode.Unauthorized) })

        viewModel.onScanned(link)
        advanceUntilIdle()

        assertEquals(ConnectStatus.Failed(ConnectProblem.Unauthorized), viewModel.state.value.status)
        assertNull(store.connection.first())
    }

    @Test
    fun doesNotAskShellWhenLinkIsBroken() = runTest {
        val engine = mockEngine { json(infoJson) }
        val viewModel = ConnectViewModel(ConnectionStore(MemoryDataStore()), StudioApi(engine))

        viewModel.onScanned("mlstudio://connect?v=2&url=x&token=y")
        advanceUntilIdle()

        assertEquals(ConnectStatus.Failed(ConnectProblem.UnsupportedLinkVersion("2")), viewModel.state.value.status)
        assertEquals(0, engine.requestHistory.size)
    }

    @Test
    fun forgetStopsChecking() = runTest {
        // 殻の答えを止めておき, 答える前に「つなぐ先を消す」を押す
        val answer = CompletableDeferred<Unit>()
        val store = ConnectionStore(MemoryDataStore())
        val viewModel = ConnectViewModel(
            store,
            api {
                answer.await()
                json(infoJson)
            },
        )
        viewModel.onScanned(link)
        runCurrent()
        assertEquals(ConnectStatus.Checking, viewModel.state.value.status)

        viewModel.forget()
        answer.complete(Unit)
        advanceUntilIdle()

        // 止めた問い合わせの答えで「つながりました」にならず, 覚えもしない
        assertEquals(ConnectStatus.NoConnection, viewModel.state.value.status)
        assertNull(store.connection.first())
    }

    @Test
    fun connectsSavedOnStart() = runTest {
        val store = ConnectionStore(MemoryDataStore())
        store.save(Connection(url, token))

        val viewModel = ConnectViewModel(store, api { json(infoJson) })
        advanceUntilIdle()

        assertEquals("ML-Studio", (viewModel.state.value.status as ConnectStatus.Connected).info.name)
    }

    @Test
    fun opensMainOnlyWhenSavedConnectsOnStart() = runTest {
        // アプリを開いて覚えたつなぐ先でつながったら, つながった後の画面へ進む
        val store = ConnectionStore(MemoryDataStore())
        store.save(Connection(url, token))
        val viewModel = ConnectViewModel(store, api { json(infoJson) })
        advanceUntilIdle()

        assertTrue(viewModel.state.value.restored)
        assertTrue(shouldOpenMain(viewModel.state.value, autoOpen = true))
        // つながった後の画面から戻ってきたときは進まない
        assertFalse(shouldOpenMain(viewModel.state.value, autoOpen = false))

        // QR コードを読み直してつながったときは, 殻の名前を見せるために進まない
        viewModel.onScanned(link)
        advanceUntilIdle()

        assertFalse(viewModel.state.value.restored)
        assertFalse(shouldOpenMain(viewModel.state.value, autoOpen = true))
    }

    @Test
    fun doesNotOpenMainWhenSavedIsRefused() = runTest {
        val store = ConnectionStore(MemoryDataStore())
        store.save(Connection(url, token))
        val viewModel = ConnectViewModel(store, api { json("""{"detail": "x"}""", HttpStatusCode.Unauthorized) })
        advanceUntilIdle()

        assertEquals(ConnectStatus.Failed(ConnectProblem.Unauthorized), viewModel.state.value.status)
        assertFalse(shouldOpenMain(viewModel.state.value, autoOpen = true))
    }

    @Test
    fun clearsSavedOutsideTailscale() = runTest {
        // 覚えた値が書き換わって ts.net の外を指していたら, 送らずに消す
        val store = ConnectionStore(MemoryDataStore())
        store.save(Connection("http://evil.example.com:8000", token))
        val engine = mockEngine { json(infoJson) }

        val viewModel = ConnectViewModel(store, StudioApi(engine))
        advanceUntilIdle()

        assertEquals(
            ConnectStatus.Failed(ConnectProblem.NotTailscaleAddress("http://evil.example.com:8000")),
            viewModel.state.value.status,
        )
        assertNull(store.connection.first())
        assertEquals(0, engine.requestHistory.size)
    }

    /** テストの時計で動く MockEngine (網の答えを待つ間も仮の時間で進めるため). */
    private fun TestScope.mockEngine(handler: MockRequestHandler) = MockEngine(
        MockEngineConfig().apply {
            dispatcher = UnconfinedTestDispatcher(testScheduler)
            addHandler(handler)
        },
    )

    private fun TestScope.api(handler: MockRequestHandler) = StudioApi(mockEngine(handler))

    private fun io.ktor.client.engine.mock.MockRequestHandleScope.json(
        body: String,
        status: HttpStatusCode = HttpStatusCode.OK,
    ) = respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))
}
