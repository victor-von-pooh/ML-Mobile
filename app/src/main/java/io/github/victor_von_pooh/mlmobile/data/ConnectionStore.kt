package io.github.victor_von_pooh.mlmobile.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * 端末に覚える値のファイル (アプリだけが読める置き場に置かれる).
 *
 * `by preferencesDataStore` は, 1 つのファイルに 1 つの DataStore を作って使い回す書き方.
 * 同じファイルに 2 つの DataStore を作ると壊れるので, ファイルの外側 (トップレベル) に 1 度だけ書く.
 */
val Context.connectionDataStore: DataStore<Preferences> by preferencesDataStore(name = "connection")

/**
 * つなぐ先の殻 (宛先とトークン) を覚える.
 *
 * DataStore は値を非同期に読み書きし, 変わるたびに新しい値を Flow で流す.
 * 画面を描く糸 (スレッド. 処理を 1 つずつ順に進める流れ. このアプリのコメントでは「糸」と呼ぶ) を
 * ファイルの読み書きで止めないため, SharedPreferences でなくこちらを使う.
 * 控え (backup) は切ってあるので, ここに書いた値はクラウドや新しい端末に写らない.
 */
class ConnectionStore(private val dataStore: DataStore<Preferences>) {
    /** 覚えたつなぐ先. 覚えていなければ null. */
    val connection: Flow<Connection?> = dataStore.data.map { preferences ->
        val url = preferences[URL]
        val token = preferences[TOKEN]
        if (url != null && token != null) Connection(url, token) else null
    }

    /** つなぐ先を覚える. 前に覚えた物は置き換える. */
    suspend fun save(connection: Connection) {
        // edit の中の書き換えはまとめて 1 度にファイルへ書かれる (途中で止まっても半分だけ書かれない)
        dataStore.edit { preferences ->
            preferences[URL] = connection.url
            preferences[TOKEN] = connection.token
        }
    }

    /** 覚えたつなぐ先を消す. */
    suspend fun clear() {
        dataStore.edit { preferences ->
            preferences.remove(URL)
            preferences.remove(TOKEN)
        }
    }

    private companion object {
        val URL = stringPreferencesKey("url")
        val TOKEN = stringPreferencesKey("token")
    }
}
