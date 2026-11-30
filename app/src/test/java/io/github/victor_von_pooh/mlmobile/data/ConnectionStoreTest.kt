package io.github.victor_von_pooh.mlmobile.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** つなぐ先の保存を, 一時のフォルダのファイルで確かめる (DataStore は端末なしでも動く). */
class ConnectionStoreTest {
    // テストごとに空のフォルダを作り, 終わったら消す
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun savesReadsAndClears() = runTest {
        // backgroundScope はテストの終わりに止まるコルーチンの範囲. DataStore の中の仕事をここで動かす
        val dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope) {
            folder.newFile("connection.preferences_pb")
        }
        val store = ConnectionStore(dataStore)
        val connection = Connection("http://mac.example.ts.net:8000", "secret-token")

        assertNull(store.connection.first())

        store.save(connection)
        assertEquals(connection, store.connection.first())

        store.clear()
        assertNull(store.connection.first())
    }

    private fun newStore(scope: kotlinx.coroutines.CoroutineScope) =
        ConnectionStore(PreferenceDataStoreFactory.create(scope = scope) { folder.newFile("connection.preferences_pb") })

    @Test
    fun eventsSinceIsKeptForSameUrlAndResetForOtherUrlOrClear() = runTest {
        val store = newStore(backgroundScope)
        val connection = Connection("http://mac.example.ts.net:8000", "token-a")
        store.save(connection)
        assertNull(store.eventsSince())

        assertEquals(true, store.saveEventsSince(connection, "2026-12-01T10:00:00+09:00"))
        assertEquals("2026-12-01T10:00:00+09:00", store.eventsSince())

        // 同じ宛先で QR コードを読み直した (トークンだけが替わった) ときは残す
        store.save(Connection("http://mac.example.ts.net:8000", "token-b"))
        assertEquals("2026-12-01T10:00:00+09:00", store.eventsSince())

        // 別の ML-Studio につないだときは初めからにする
        store.save(Connection("http://other.example.ts.net:8000", "token-c"))
        assertNull(store.eventsSince())

        // つなぐ先を消したときも
        val other = Connection("http://other.example.ts.net:8000", "token-c")
        store.saveEventsSince(other, "2026-12-01T11:00:00+09:00")
        store.clear()
        assertNull(store.eventsSince())
    }

    @Test
    fun eventsSinceIsNotWrittenForAReplacedConnection() = runTest {
        val store = newStore(backgroundScope)
        val old = Connection("http://mac.example.ts.net:8000", "token-a")
        store.save(old)
        // 確認している間に別の ML-Studio につなぎ替えた
        store.save(Connection("http://other.example.ts.net:8000", "token-b"))

        assertEquals(false, store.saveEventsSince(old, "2026-12-01T10:00:00+09:00"))
        assertNull(store.eventsSince())

        // つなぐ先を消した後も書かない
        store.clear()
        assertEquals(false, store.saveEventsSince(old, "2026-12-01T10:00:00+09:00"))
        assertNull(store.eventsSince())
    }

    @Test
    fun savingNullSinceRemovesIt() = runTest {
        val store = newStore(backgroundScope)
        val connection = Connection("http://mac.example.ts.net:8000", "token-a")
        store.save(connection)
        store.saveEventsSince(connection, "2026-12-01T10:00:00+09:00")

        store.saveEventsSince(connection, null)

        assertNull(store.eventsSince())
    }
}
