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
}
