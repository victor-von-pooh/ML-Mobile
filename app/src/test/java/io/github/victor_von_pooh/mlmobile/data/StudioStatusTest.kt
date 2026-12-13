package io.github.victor_von_pooh.mlmobile.data

import io.github.victor_von_pooh.mlmobile.testing.FakeTokenCipher
import io.github.victor_von_pooh.mlmobile.testing.MemoryDataStore
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.Serializable
import org.junit.Assert.assertEquals
import org.junit.Test

/** 問い合わせの結果から接続の状態を決め, [StudioClient] が記録することを確認する. */
class StudioStatusTest {
    @Serializable
    private data class Item(val id: String)

    @Test
    fun decidesStateFromResult() {
        assertEquals(ConnectionState.Connected, ConnectionState.of(ApiResult.Ok(1)))
        assertEquals(ConnectionState.Unreachable, ConnectionState.of(ApiResult.Failed(ApiProblem.Unreachable)))
        assertEquals(ConnectionState.Unreachable, ConnectionState.of(ApiResult.Failed(ApiProblem.TimedOut)))
        assertEquals(ConnectionState.Unreachable, ConnectionState.of(ApiResult.Failed(ApiProblem.LostAfterSending)))
        assertEquals(ConnectionState.NeedsConnect, ConnectionState.of(ApiResult.Failed(ApiProblem.Unauthorized)))
        assertEquals(ConnectionState.NeedsConnect, ConnectionState.of(ApiResult.Failed(ApiProblem.NoConnection)))
        // ML-Studio が返したエラーは, 届いているので接続中
        assertEquals(ConnectionState.Connected, ConnectionState.of(ApiResult.Failed(ApiProblem.NotFound)))
        assertEquals(ConnectionState.Connected, ConnectionState.of(ApiResult.Failed(ApiProblem.ServerError(502))))
    }

    @Test
    fun clientRecordsEachResult() = runTest {
        var status = HttpStatusCode.OK
        val engine = MockEngine {
            respond("""{"id": "a"}""", status, headersOf(HttpHeaders.ContentType, "application/json"))
        }
        val store = ConnectionStore(MemoryDataStore(), FakeTokenCipher())
        val studioStatus = StudioStatus()
        val client = StudioClient(store, StudioApi(engine), studioStatus)
        assertEquals(ConnectionState.Unknown, studioStatus.connection.value)

        // 接続先が無ければ送らずに失敗し, 再接続が必要になる
        client.get("/problems", Item.serializer())
        assertEquals(ConnectionState.NeedsConnect, studioStatus.connection.value)

        store.save(Connection("http://mac.example.ts.net:8000", "secret-token"))
        client.get("/problems", Item.serializer())
        assertEquals(ConnectionState.Connected, studioStatus.connection.value)

        status = HttpStatusCode.Unauthorized
        client.get("/problems", Item.serializer())
        assertEquals(ConnectionState.NeedsConnect, studioStatus.connection.value)

        studioStatus.reset()
        assertEquals(ConnectionState.Unknown, studioStatus.connection.value)
    }

    @Test
    fun doesNotRecordResultOfPreviousConnection() = runTest {
        val store = ConnectionStore(MemoryDataStore(), FakeTokenCipher())
        store.save(Connection("http://mac.example.ts.net:8000", "secret-token"))
        // 応答が返る前に, 別の ML-Studio へ替える
        val engine = MockEngine {
            store.save(Connection("http://other.example.ts.net:8000", "other-token"))
            respond("""{"id": "a"}""", headers = headersOf(HttpHeaders.ContentType, "application/json"))
        }
        val studioStatus = StudioStatus()

        StudioClient(store, StudioApi(engine), studioStatus).get("/problems", Item.serializer())

        assertEquals(ConnectionState.Unknown, studioStatus.connection.value)
    }
}
