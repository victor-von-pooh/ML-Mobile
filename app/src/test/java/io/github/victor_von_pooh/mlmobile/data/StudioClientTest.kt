package io.github.victor_von_pooh.mlmobile.data

import io.github.victor_von_pooh.mlmobile.testing.FakeTokenCipher
import io.github.victor_von_pooh.mlmobile.testing.MemoryDataStore
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.Serializable
import org.junit.Assert.assertEquals
import org.junit.Test

/** 保存した接続先の ML-Studio に問い合わせる層を確認する. */
class StudioClientTest {
    @Serializable
    private data class Item(val id: String)

    private val engine = MockEngine {
        respond("""{"id": "a"}""", headers = headersOf(HttpHeaders.ContentType, "application/json"))
    }

    @Test
    fun usesSavedConnection() = runTest {
        val store = ConnectionStore(MemoryDataStore(), FakeTokenCipher())
        store.save(Connection("http://mac.example.ts.net:8000", "secret-token"))

        val result = StudioClient(store, StudioApi(engine)).get("/problems", Item.serializer())

        assertEquals(ApiResult.Ok(Item("a")), result)
        assertEquals("http://mac.example.ts.net:8000/api/mobile/v1/problems", engine.requestHistory.single().url.toString())
    }

    @Test
    fun doesNotSendWithoutConnection() = runTest {
        val client = StudioClient(ConnectionStore(MemoryDataStore(), FakeTokenCipher()), StudioApi(engine))

        assertEquals(ApiResult.Failed(ApiProblem.NoConnection), client.get("/problems", Item.serializer()))
        assertEquals(0, engine.requestHistory.size)
    }
}
