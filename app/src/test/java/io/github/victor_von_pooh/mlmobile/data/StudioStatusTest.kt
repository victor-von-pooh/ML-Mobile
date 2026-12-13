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
    fun keepsResultOfLaterRequestWhenEarlierOneReturnsLate() {
        val status = StudioStatus()
        val first = status.begin()
        val second = status.begin()

        // 後から始めた問い合わせが先に成功し, 先に始めた問い合わせが遅れて届かずに終わる
        status.record(second, ApiResult.Ok(1))
        status.record(first, ApiResult.Failed(ApiProblem.TimedOut))
        assertEquals(ConnectionState.Connected, status.connection.value)

        // 遅れて返った 401 も, 後から始めた成功を上書きしない
        val third = status.begin()
        val fourth = status.begin()
        status.record(fourth, ApiResult.Ok(1))
        status.record(third, ApiResult.Failed(ApiProblem.Unauthorized))
        assertEquals(ConnectionState.Connected, status.connection.value)

        // 出した順に返れば, 新しい方が残る
        val fifth = status.begin()
        val sixth = status.begin()
        status.record(fifth, ApiResult.Ok(1))
        status.record(sixth, ApiResult.Failed(ApiProblem.Unreachable))
        assertEquals(ConnectionState.Unreachable, status.connection.value)
    }

    @Test
    fun ignoresResultStartedBeforeReset() {
        val status = StudioStatus()
        val before = status.begin()

        status.reset()
        status.record(before, ApiResult.Failed(ApiProblem.Unauthorized))

        assertEquals(ConnectionState.Unknown, status.connection.value)
    }

    @Test
    fun recordsResultStartedAfterReset() {
        val status = StudioStatus()
        status.record(status.begin(), ApiResult.Failed(ApiProblem.Unauthorized))

        status.reset()
        // 戻した後に始めた問い合わせの結果は書ける
        status.record(status.begin(), ApiResult.Ok(1))

        assertEquals(ConnectionState.Connected, status.connection.value)
    }

    @Test
    fun recordsPhotoSentToCurrentConnection() = runTest {
        val store = ConnectionStore(MemoryDataStore(), FakeTokenCipher())
        val current = Connection("http://mac.example.ts.net:8000", "secret-token")
        store.save(current)
        val engine = MockEngine {
            respond("""{"id": "a"}""", headers = headersOf(HttpHeaders.ContentType, "application/json"))
        }
        val studioStatus = StudioStatus()

        StudioClient(store, StudioApi(engine), studioStatus).postForm(current, "/predict", emptyList(), Item.serializer(), 1_000)

        assertEquals(ConnectionState.Connected, studioStatus.connection.value)
    }

    @Test
    fun doesNotRecordResultOfPreviousConnection() = runTest {
        val studioStatus = StudioStatus()
        // アプリと同じく, 接続先を替えたら接続の状態を戻す
        val store = ConnectionStore(MemoryDataStore(), FakeTokenCipher(), onForget = { studioStatus.reset() })
        store.save(Connection("http://mac.example.ts.net:8000", "secret-token"))
        // 応答が返る前に, 別の ML-Studio へ替える
        val engine = MockEngine {
            store.save(Connection("http://other.example.ts.net:8000", "other-token"))
            respond("""{"id": "a"}""", headers = headersOf(HttpHeaders.ContentType, "application/json"))
        }

        StudioClient(store, StudioApi(engine), studioStatus).get("/problems", Item.serializer())

        assertEquals(ConnectionState.Unknown, studioStatus.connection.value)
    }

    @Test
    fun resetsWhenSavedAgainWithNewToken() = runTest {
        val studioStatus = StudioStatus()
        val store = ConnectionStore(MemoryDataStore(), FakeTokenCipher(), onSaved = { studioStatus.reset() })
        store.save(Connection("http://mac.example.ts.net:8000", "old-token"))
        val engine = MockEngine {
            respond("", HttpStatusCode.Unauthorized)
        }
        StudioClient(store, StudioApi(engine), studioStatus).get("/problems", Item.serializer())
        assertEquals(ConnectionState.NeedsConnect, studioStatus.connection.value)

        // 同じ ML-Studio の QR コードを読み取り直すと, 宛先は同じでトークンだけが替わる. 赤のままにしない
        store.save(Connection("http://mac.example.ts.net:8000", "new-token"))

        assertEquals(ConnectionState.Unknown, studioStatus.connection.value)
    }

    @Test
    fun doesNotRecordPhotoSentToPreviousConnection() = runTest {
        val store = ConnectionStore(MemoryDataStore(), FakeTokenCipher())
        val old = Connection("http://mac.example.ts.net:8000", "secret-token")
        store.save(old)
        // 写真を縮小している間に, 別の ML-Studio へ替えた
        store.save(Connection("http://other.example.ts.net:8000", "other-token"))
        val engine = MockEngine {
            respond("", HttpStatusCode.Unauthorized)
        }
        val studioStatus = StudioStatus()

        StudioClient(store, StudioApi(engine), studioStatus).postForm(old, "/predict", emptyList(), Item.serializer(), 1_000)

        assertEquals(ConnectionState.Unknown, studioStatus.connection.value)
    }

    @Test
    fun decidesRunningStateFromResult() {
        val job = RunningJob(problem = "p1", problemName = "解約", job = TrainingJob(job = "j1", state = "running"))
        assertEquals(RunningState.Running, RunningState.of(ApiResult.Ok(RunningJobs(listOf(job)))))
        assertEquals(RunningState.Idle, RunningState.of(ApiResult.Ok(RunningJobs(emptyList()))))
        // 一部の問題を読めずに 0 件のときは, 読めなかった問題で動いているかもしれないので分からない
        assertEquals(RunningState.Unknown, RunningState.of(ApiResult.Ok(RunningJobs(emptyList(), failed = 1))))
        assertEquals(RunningState.Running, RunningState.of(ApiResult.Ok(RunningJobs(listOf(job), failed = 1))))
        assertEquals(RunningState.Unknown, RunningState.of(ApiResult.Failed(ApiProblem.Unreachable)))
    }

    @Test
    fun keepsRunningStateOfLaterReadAndResetsOnReset() {
        val status = StudioStatus()
        val running = ApiResult.Ok(
            RunningJobs(listOf(RunningJob(problem = "p1", problemName = "解約", job = TrainingJob(job = "j1", state = "running")))),
        )
        val first = status.begin()
        val second = status.begin()
        // 後から始めた読み込みが先に返り, 先に始めた読み込みが遅れて失敗しても上書きしない
        status.recordRunning(second, running)
        status.recordRunning(first, ApiResult.Failed(ApiProblem.TimedOut))
        assertEquals(RunningState.Running, status.running.value)
        // 接続の状態の記録は, 実行中の学習の有無の番号を進めない
        status.record(status.begin(), ApiResult.Ok(1))
        assertEquals(RunningState.Running, status.running.value)

        // 接続先を替えたら分からないに戻し, 替える前に始めた読み込みの結果は書かない
        val before = status.begin()
        status.reset()
        status.recordRunning(before, running)
        assertEquals(RunningState.Unknown, status.running.value)
    }
}
