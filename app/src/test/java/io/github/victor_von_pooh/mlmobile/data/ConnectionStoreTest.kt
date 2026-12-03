package io.github.victor_von_pooh.mlmobile.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.victor_von_pooh.mlmobile.testing.FakeTokenCipher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * 接続先の保存を, 一時のフォルダのファイルと偽の暗号 ([FakeTokenCipher]) で調べる (DataStore は端末なしでも動く).
 * 本物の Keystore の暗号は端末の上の画面のテスト側 (KeystoreTokenCipherTest) で調べる.
 */
class ConnectionStoreTest {
    // テストごとに空のフォルダを作り, 終わったら消す
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun activeUrlIsReadWithoutDecryptingAndForgetsNothing() = runTest {
        val dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope) {
            folder.newFile("connection.preferences_pb")
        }
        var forgotten = 0
        val store = ConnectionStore(dataStore, FakeTokenCipher(), onForget = { forgotten++ })
        assertNull(store.activeUrl())

        store.save(Connection("http://mac.example.ts.net:8000", "secret-token"))

        assertEquals("http://mac.example.ts.net:8000", store.activeUrl())
        // 宛先だけを読むので, 読んでも何も消えず, 忘れる処理も呼ばれない
        assertEquals(0, forgotten)
        assertEquals("http://mac.example.ts.net:8000", store.connection.first()?.url)
    }

    @Test
    fun savesReadsAndClears() = runTest {
        // backgroundScope はテストの終わりに止まるコルーチンの範囲. DataStore の中の仕事をここで動かす
        val dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope) {
            folder.newFile("connection.preferences_pb")
        }
        val store = ConnectionStore(dataStore, FakeTokenCipher())
        val connection = Connection("http://mac.example.ts.net:8000", "secret-token")

        assertNull(store.connection.first())

        store.save(connection)
        assertEquals(connection, store.connection.first())

        store.clear()
        assertNull(store.connection.first())
    }

    private fun newStore(scope: kotlinx.coroutines.CoroutineScope) =
        ConnectionStore(PreferenceDataStoreFactory.create(scope = scope) { folder.newFile("connection.preferences_pb") }, FakeTokenCipher())

    private val url = "http://mac.example.ts.net:8000"

    /** DataStore の中の値を, 保存したままの形で読む (暗号にして書いたかを見るため). */
    private suspend fun raw(dataStore: DataStore<Preferences>): Preferences = dataStore.data.first()

    @Test
    fun writesTheTokenOnlyAsCipherText() = runTest {
        val dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope) { folder.newFile("c.preferences_pb") }
        val cipher = FakeTokenCipher()
        val store = ConnectionStore(dataStore, cipher)

        store.save(Connection(url, "secret-token"))

        val saved = raw(dataStore)
        // 平文の欄は空で, 暗号の欄は `<IV>:<暗号文>` の形. どこにもトークンの文字が見えない
        assertNull(saved[stringPreferencesKey("token")])
        val encrypted = saved[stringPreferencesKey("token_encrypted")]!!
        assertFalse(encrypted.contains("secret-token"))
        assertEquals(2, encrypted.split(":").size)
        assertTrue(saved.asMap().values.none { it.toString().contains("secret-token") })
    }

    @Test
    fun usesANewIvForEachSave() = runTest {
        val dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope) { folder.newFile("c.preferences_pb") }
        val store = ConnectionStore(dataStore, FakeTokenCipher())
        val key = stringPreferencesKey("token_encrypted")

        store.save(Connection(url, "same-token"))
        val first = raw(dataStore)[key]!!.substringBefore(":")
        store.save(Connection(url, "same-token"))
        val second = raw(dataStore)[key]!!.substringBefore(":")

        assertNotEquals(first, second)
    }

    @Test
    fun migratesAPlainTokenToCipherText() = runTest {
        val dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope) { folder.newFile("c.preferences_pb") }
        // 暗号にする前のバージョンが書いた形
        dataStore.edit {
            it[stringPreferencesKey("url")] = url
            it[stringPreferencesKey("token")] = "old-plain-token"
        }
        val store = ConnectionStore(dataStore, FakeTokenCipher())

        // 読めて, そのまま使える
        assertEquals(Connection(url, "old-plain-token"), store.connection.first())

        // 平文は消え, 暗号に書き直されている. もう一度読んでも同じ
        val saved = raw(dataStore)
        assertNull(saved[stringPreferencesKey("token")])
        assertNotNull(saved[stringPreferencesKey("token_encrypted")])
        assertEquals(Connection(url, "old-plain-token"), store.connection.first())
        assertFalse(store.wasDiscarded())
    }

    @Test
    fun keepsThePlainTokenWhenMigrationCannotEncrypt() = runTest {
        val dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope) { folder.newFile("c.preferences_pb") }
        dataStore.edit {
            it[stringPreferencesKey("url")] = url
            it[stringPreferencesKey("token")] = "old-plain-token"
        }
        val cipher = FakeTokenCipher().apply { failEncrypt = true }
        val store = ConnectionStore(dataStore, cipher)

        // 暗号にできなくても, 接続先は読める (次に読んだときにまたやり直す)
        assertEquals(Connection(url, "old-plain-token"), store.connection.first())
        assertEquals("old-plain-token", raw(dataStore)[stringPreferencesKey("token")])

        cipher.failEncrypt = false
        store.connection.first()
        assertNull(raw(dataStore)[stringPreferencesKey("token")])
    }

    @Test
    fun discardsEverythingWhenTheKeyIsLost() = runTest {
        val dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope) { folder.newFile("c.preferences_pb") }
        val cipher = FakeTokenCipher()
        val store = ConnectionStore(dataStore, cipher)
        val connection = Connection(url, "secret-token")
        store.save(connection)
        store.saveEventsSince(connection, "2026-12-01T10:00:00+09:00")
        assertFalse(store.wasDiscarded())

        // 端末の設定を戻すなどして鍵が無くなった
        cipher.keyLost = true

        assertNull(store.connection.first())
        assertTrue(store.wasDiscarded())
        assertNull(store.eventsSince())
        assertNull(raw(dataStore)[stringPreferencesKey("url")])
        assertNull(raw(dataStore)[stringPreferencesKey("token_encrypted")])
    }

    @Test
    fun keepsEverythingWhenDecryptionFailsOnlyTemporarily() = runTest {
        val dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope) { folder.newFile("c.preferences_pb") }
        val cipher = FakeTokenCipher()
        val store = ConnectionStore(dataStore, cipher)
        val connection = Connection(url, "secret-token")
        store.save(connection)

        // 一時の不具合: 今回は読めないが, 消さない
        cipher.decryptFailsTemporarily = true
        assertNull(store.connection.first())
        assertFalse(store.wasDiscarded())
        assertNotNull(raw(dataStore)[stringPreferencesKey("token_encrypted")])
        assertNotNull(raw(dataStore)[stringPreferencesKey("url")])

        // 直れば次の読みで読める
        cipher.decryptFailsTemporarily = false
        assertEquals(connection, store.connection.first())
    }

    @Test
    fun countsAFailedMigrationOnlyOncePerLaunch() = runTest {
        val dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope) { folder.newFile("c.preferences_pb") }
        dataStore.edit {
            it[stringPreferencesKey("url")] = url
            it[stringPreferencesKey("token")] = "old-plain-token"
        }
        val failures = intPreferencesKey("token_migration_failures")
        val cipher = FakeTokenCipher().apply { failEncrypt = true }

        // 同じインスタンス (= 同じ起動) では, 何度読んでも回数は 1 しか増えず, 消えない
        val store = ConnectionStore(dataStore, cipher)
        repeat(5) { assertEquals(Connection(url, "old-plain-token"), store.connection.first()) }
        assertEquals(1, raw(dataStore)[failures])
        assertFalse(store.wasDiscarded())

        // 新しいインスタンス (= 次の起動) では, もう 1 つ増える
        val second = ConnectionStore(dataStore, cipher)
        assertEquals(Connection(url, "old-plain-token"), second.connection.first())
        second.connection.first()
        assertEquals(2, raw(dataStore)[failures])
        assertFalse(second.wasDiscarded())
    }

    @Test
    fun discardsAPlainTokenAfterThreeLaunchesWithFailedMigrations() = runTest {
        val dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope) { folder.newFile("c.preferences_pb") }
        dataStore.edit {
            it[stringPreferencesKey("url")] = url
            it[stringPreferencesKey("token")] = "old-plain-token"
        }
        val cipher = FakeTokenCipher().apply { failEncrypt = true }

        // 1 回目と 2 回目の起動は平文のまま使う
        repeat(2) {
            val store = ConnectionStore(dataStore, cipher)
            assertEquals(Connection(url, "old-plain-token"), store.connection.first())
            assertFalse(store.wasDiscarded())
        }

        // 3 回目の起動で消して, 再読み取りを案内する (履歴を消す通知も表示する)
        var forgotten = 0
        val third = ConnectionStore(dataStore, cipher, onForget = { forgotten++ })
        assertNull(third.connection.first())
        assertEquals(1, forgotten)
        assertTrue(third.wasDiscarded())
        assertNull(raw(dataStore)[stringPreferencesKey("token")])
        assertNull(raw(dataStore)[stringPreferencesKey("url")])
    }

    @Test
    fun clearingOrSwitchingConnectionDropsSnapshots() = runTest {
        val dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope) { folder.newFile("s.preferences_pb") }
        val snapshots = SnapshotStore(java.io.File(folder.root, "snapshots"))
        val serializer = kotlinx.serialization.builtins.ListSerializer(Problem.serializer())
        val store = ConnectionStore(dataStore, FakeTokenCipher(), onForget = { snapshots.clearAll() })
        suspend fun saveSnapshot() = snapshots.slot(url, SnapshotStore.PROBLEMS, serializer).save(listOf(Problem(id = "a1b2c3d4e5f6")))
        suspend fun hasSnapshot() = snapshots.slot(url, SnapshotStore.PROBLEMS, serializer).restore() != null
        store.save(Connection(url, "secret-token"))

        // 同じ宛先でトークンだけ替えたときは残す
        saveSnapshot()
        store.save(Connection(url, "new-token"))
        assertTrue(hasSnapshot())

        // 別の ML-Studio に接続し直したら消す
        store.save(Connection("http://other.example.ts.net:8000", "other-token"))
        assertFalse(hasSnapshot())

        // 接続先を消したときも消す
        saveSnapshot()
        store.clear()
        assertFalse(hasSnapshot())
    }

    @Test
    fun switchingOrRemovingActiveConnectionDropsSnapshots() = runTest {
        val dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope) { folder.newFile("m.preferences_pb") }
        val snapshots = SnapshotStore(java.io.File(folder.root, "snapshots-multi"))
        val serializer = kotlinx.serialization.builtins.ListSerializer(Problem.serializer())
        val store = ConnectionStore(dataStore, FakeTokenCipher(), onForget = { snapshots.clearAll() })
        val urlB = "http://other.example.ts.net:8000"
        suspend fun saveSnapshot() = snapshots.slot(url, SnapshotStore.PROBLEMS, serializer).save(listOf(Problem(id = "a1b2c3d4e5f6")))
        suspend fun hasSnapshot() = snapshots.slot(url, SnapshotStore.PROBLEMS, serializer).restore() != null
        store.save(Connection(url, "token-a"))
        store.save(Connection(urlB, "token-b"))

        // 今使う件を替えたら消す (B から A へ)
        saveSnapshot()
        assertEquals(SwitchResult.Switched, store.switchTo(url))
        assertFalse(hasSnapshot())

        // 今と同じ件へは何も変わらないので残す
        saveSnapshot()
        assertEquals(SwitchResult.Switched, store.switchTo(url))
        assertTrue(hasSnapshot())

        // 今使う件を消して, ほかの件に替わるときも消す
        store.remove(url)
        assertFalse(hasSnapshot())
    }

    @Test
    fun tellsAnUnreadableSavedConnectionApartFromNoConnection() = runTest {
        val dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope) { folder.newFile("c.preferences_pb") }
        val cipher = FakeTokenCipher()
        val store = ConnectionStore(dataStore, cipher)
        // 何も保存していなければ偽
        assertFalse(store.hasUnreadableSaved())

        store.save(Connection(url, "secret-token"))

        // 一時の不具合で読めないあいだは, 保存したままだと分かる
        cipher.decryptFailsTemporarily = true
        assertNull(store.connection.first())
        assertTrue(store.hasUnreadableSaved())
        assertFalse(store.wasDiscarded())
    }

    @Test
    fun discardsABrokenCipherText() = runTest {
        val dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope) { folder.newFile("c.preferences_pb") }
        val store = ConnectionStore(dataStore, FakeTokenCipher())
        store.save(Connection(url, "secret-token"))
        // 形が崩れた値 (`:` が無い) に書き換わった
        dataStore.edit { it[stringPreferencesKey("token_encrypted")] = "broken" }

        assertNull(store.connection.first())
        assertTrue(store.wasDiscarded())
    }

    @Test
    fun theDiscardedMarkGoesAwayOnSaveAndOnClear() = runTest {
        val dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope) { folder.newFile("c.preferences_pb") }
        val cipher = FakeTokenCipher()
        val store = ConnectionStore(dataStore, cipher)
        store.save(Connection(url, "token-a"))
        cipher.keyLost = true
        store.connection.first()
        assertTrue(store.wasDiscarded())

        // QR コードをもう一度読み取って保存し直した
        cipher.keyLost = false
        store.save(Connection(url, "token-b"))
        assertFalse(store.wasDiscarded())
        assertEquals(Connection(url, "token-b"), store.connection.first())

        // 消した後もタグは残らない
        cipher.keyLost = true
        store.connection.first()
        store.clear()
        assertFalse(store.wasDiscarded())
    }

    @Test
    fun savingFailsWithoutWritingWhenTheTokenCannotBeEncrypted() = runTest {
        val cipher = FakeTokenCipher().apply { failEncrypt = true }
        val store = ConnectionStore(
            PreferenceDataStoreFactory.create(scope = backgroundScope) { folder.newFile("c.preferences_pb") },
            cipher,
        )

        assertThrows(TokenCipherException::class.java) { runBlocking { store.save(Connection(url, "token-a")) } }

        assertNull(store.connection.first())
    }

    @Test
    fun sealedTokenRoundTripsAndRejectsBrokenText() {
        val sealed = SealedToken(byteArrayOf(1, 2, 3), byteArrayOf(9, 8, 7, 6))
        val decoded = SealedToken.decode(sealed.encode())!!
        assertArrayEquals(sealed.iv, decoded.iv)
        assertArrayEquals(sealed.cipherText, decoded.cipherText)

        assertNull(SealedToken.decode(""))
        assertNull(SealedToken.decode("abc"))
        assertNull(SealedToken.decode("AQID:"))
        assertNull(SealedToken.decode("AQID:BAUG:BwgJ"))
        assertNull(SealedToken.decode("!!!:BAUG"))
    }

    @Test
    fun eventsSinceIsKeptForSameUrlAndResetForOtherUrlOrClear() = runTest {
        val store = newStore(backgroundScope)
        val connection = Connection("http://mac.example.ts.net:8000", "token-a")
        store.save(connection)
        assertNull(store.eventsSince())

        assertEquals(true, store.saveEventsSince(connection, "2026-12-01T10:00:00+09:00"))
        assertEquals("2026-12-01T10:00:00+09:00", store.eventsSince())

        // 同じ宛先で QR コードをもう一度読み取った (トークンだけが替わった) ときは残す
        store.save(Connection("http://mac.example.ts.net:8000", "token-b"))
        assertEquals("2026-12-01T10:00:00+09:00", store.eventsSince())

        // 別の ML-Studio に接続したときは初めからにする
        store.save(Connection("http://other.example.ts.net:8000", "token-c"))
        assertNull(store.eventsSince())

        // 接続先を消したときも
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
        // 確認している間に別の ML-Studio に接続し直した
        store.save(Connection("http://other.example.ts.net:8000", "token-b"))

        assertEquals(false, store.saveEventsSince(old, "2026-12-01T10:00:00+09:00"))
        assertNull(store.eventsSince())

        // 接続先を消した後も書かない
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

    @Test
    fun callsOnForgetWhenClearedOrWhenHostChanges() = runTest {
        var forgotten = 0
        val dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope) { folder.newFile("forget.preferences_pb") }
        val store = ConnectionStore(dataStore, FakeTokenCipher(), onForget = { forgotten++ })

        // 初めて保存するときと, 同じ宛先で保存し直すときは呼ばない
        store.save(Connection(url, "token-a"))
        store.save(Connection(url, "token-b"))
        assertEquals(0, forgotten)

        // 別の宛先 (別の ML-Studio) に替えたら呼ぶ
        store.save(Connection("http://other.example.ts.net:8000", "token-c"))
        assertEquals(1, forgotten)

        store.clear()
        assertEquals(2, forgotten)
    }
}
