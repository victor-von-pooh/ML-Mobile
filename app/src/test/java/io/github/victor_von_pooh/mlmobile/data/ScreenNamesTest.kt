package io.github.victor_von_pooh.mlmobile.data

import io.github.victor_von_pooh.mlmobile.testing.FakeTokenCipher
import io.github.victor_von_pooh.mlmobile.testing.MemoryDataStore
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** ML-Studio から受け取る名前の表 (`GET /names`) の読み方と持ち方を確認する. */
class ScreenNamesTest {
    private val dir: File = Files.createTempDirectory("screen-names").toFile()

    private val names = ScreenNames(mapOf(ScreenNames.STAGES to mapOf("problem" to "問題の設定")))

    @Test
    fun readsTablesAndSkipsBrokenValues() {
        val parsed = parseScreenNames(
            Json.parseToJsonElement(
                """{"stages": {"problem": "問題の設定", "data": 1}, "levels": "壊れた表", "new_table": {"a": "名前"}}""",
            ),
        )

        // 文字でない名前とオブジェクトでない表は読み飛ばし, 知らない表は持つ
        assertEquals(
            ScreenNames(mapOf(ScreenNames.STAGES to mapOf("problem" to "問題の設定"), "new_table" to mapOf("a" to "名前"))),
            parsed,
        )
        assertEquals(ScreenNames.EMPTY, parseScreenNames(Json.parseToJsonElement("[]")))
    }

    @Test
    fun showsKeyWhenTableOrKeyIsMissing() {
        assertEquals("問題の設定", names.name(ScreenNames.STAGES, "problem"))
        assertEquals("data", names.name(ScreenNames.STAGES, "data"))
        assertEquals("good", names.name(ScreenNames.LEVELS, "good"))
        assertEquals("train/loss", names.name(ScreenNames.SERIES, "train", fallback = "train/loss"))
        // 空の名前も無いのと同じ
        assertEquals("done", ScreenNames(mapOf(ScreenNames.STATES to mapOf("done" to " "))).name(ScreenNames.STATES, "done"))
    }

    @Test
    fun oldStudioWithoutNamesGivesEmptyTable() = runTest {
        val engine = MockEngine { respond("", HttpStatusCode.NotFound) }
        val store = ConnectionStore(MemoryDataStore(), FakeTokenCipher())
        store.save(Connection("http://mac.example.ts.net:8000", "secret-token"))

        assertEquals(ApiResult.Ok(ScreenNames.EMPTY), StudioClient(store, StudioApi(engine)).fetchScreenNames())
        assertEquals("http://mac.example.ts.net:8000/api/mobile/v1/names", engine.requestHistory.single().url.toString())
    }

    @Test
    fun fetchesNamesFromStudio() = runTest {
        val engine = MockEngine {
            respond("""{"states": {"done": "済み"}}""", headers = headersOf(HttpHeaders.ContentType, "application/json"))
        }
        val store = ConnectionStore(MemoryDataStore(), FakeTokenCipher())
        store.save(Connection("http://mac.example.ts.net:8000", "secret-token"))

        val result = StudioClient(store, StudioApi(engine)).fetchScreenNames()

        assertEquals(ApiResult.Ok(ScreenNames(mapOf(ScreenNames.STATES to mapOf("done" to "済み")))), result)
    }

    @Test
    fun fetchingNamesDoesNotChangeConnectionState() = runTest {
        val engine = MockEngine { respond("", HttpStatusCode.ServiceUnavailable) }
        val store = ConnectionStore(MemoryDataStore(), FakeTokenCipher())
        store.save(Connection("http://mac.example.ts.net:8000", "secret-token"))
        val status = StudioStatus()

        StudioClient(store, StudioApi(engine), status).fetchScreenNames()

        // 名前の表は画面の裏で読むので, 上の帯や接続の画面に出す状態は書き換えない
        assertEquals(ConnectionState.Unknown, status.connection.value)
    }

    @Test
    fun clearWhileLoadingDoesNotWriteBackOldTable() = runTest {
        val file = File(dir, "names.json")
        val store = ScreenNamesStore(file, StandardTestDispatcher(testScheduler))

        // 読んでいる間に接続先を消すと, 前の接続先の表を書き戻さない
        store.load(1) {
            store.clear()
            ApiResult.Ok(names)
        }

        assertEquals(ScreenNames.EMPTY, store.names.value)
        assertFalse(file.exists())
    }

    @Test
    fun loadsOncePerConnectionAndKeepsOldTableOnFailure() = runTest {
        val store = ScreenNamesStore(File(dir, "names.json"), StandardTestDispatcher(testScheduler))
        var calls = 0

        store.load(1) { calls++; ApiResult.Ok(names) }
        store.load(1) { calls++; ApiResult.Ok(ScreenNames.EMPTY) }
        assertEquals(1, calls)
        assertEquals(names, store.names.value)

        // 別の接続先で読めなければ, 前の表を残す
        store.load(2) { calls++; ApiResult.Failed(ApiProblem.Unreachable) }
        assertEquals(names, store.names.value)
        // 読めなかった接続先は, 次に読み直す
        store.load(2) { calls++; ApiResult.Ok(ScreenNames.EMPTY) }
        assertEquals(3, calls)
        assertEquals(ScreenNames.EMPTY, store.names.value)
    }

    @Test
    fun savedTableIsReadWithoutNetworkAndClearedWithConnection() = runTest {
        val file = File(dir, "names.json")
        ScreenNamesStore(file, StandardTestDispatcher(testScheduler)).load(1) { ApiResult.Ok(names) }

        // アプリが止まった後に作り直しても, 端末に書いた表を通信せずに読む (ウィジェット, タイル, 通知)
        val restarted = ScreenNamesStore(file, StandardTestDispatcher(testScheduler))
        assertEquals(names, restarted.cached())

        restarted.clear()
        assertEquals(ScreenNames.EMPTY, restarted.names.value)
        assertFalse(file.exists())
        assertEquals(ScreenNames.EMPTY, ScreenNamesStore(file, StandardTestDispatcher(testScheduler)).cached())
    }

    @Test
    fun watchLoadsWhenConnectionChangesAndRetriesWhenStudioIsReached() = runTest {
        val store = ScreenNamesStore(File(dir, "names.json"), StandardTestDispatcher(testScheduler))
        val keys = MutableStateFlow<Int?>(null)
        val state = MutableStateFlow(ConnectionState.Unknown)
        var result: ApiResult<ScreenNames> = ApiResult.Failed(ApiProblem.Unreachable)
        var calls = 0
        // backgroundScope の仕事は advanceUntilIdle では進まないので, runCurrent で今の時刻の仕事を全て進める
        store.watch(backgroundScope, keys, state) { calls++; result }
        runCurrent()
        // 接続していなければ読まない
        assertEquals(0, calls)

        keys.value = 1
        runCurrent()
        assertEquals(1, calls)

        // 届かない間は読まず, 届いたら読み直す
        state.value = ConnectionState.Unreachable
        runCurrent()
        assertEquals(1, calls)
        result = ApiResult.Ok(names)
        state.value = ConnectionState.Connected
        runCurrent()
        assertEquals(2, calls)
        assertEquals(names, store.names.value)

        // 読めた後は, 同じ接続先では読み直さない
        state.value = ConnectionState.Unknown
        runCurrent()
        assertEquals(2, calls)
        // 接続し直すと読む
        keys.value = 2
        runCurrent()
        assertEquals(3, calls)
    }
}
