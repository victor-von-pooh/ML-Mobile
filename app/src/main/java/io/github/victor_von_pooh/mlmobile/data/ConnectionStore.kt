package io.github.victor_von_pooh.mlmobile.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * 端末に覚える値のファイル (アプリだけが読める置き場に置かれる).
 *
 * `by preferencesDataStore` は, 1 つのファイルに 1 つの DataStore を作って使い回す書き方.
 * 同じファイルに 2 つの DataStore を作ると壊れるので, ファイルの外側 (トップレベル) に 1 度だけ書く.
 */
val Context.connectionDataStore: DataStore<Preferences> by preferencesDataStore(name = "connection")

/**
 * つなぐ先の ML-Studio (宛先とトークン) と, 学習の終わりの知らせを読んだ所までの時刻 (`since`) を覚える.
 *
 * `since` は「どの時刻より後に終わった学習をまだ知らせていないか」の印で, つなぐ先ごとの値なので,
 * つなぐ先と同じファイルに置き, つなぐ先を変えるときは同じ書き込みで消す (別の ML-Studio の時刻を引き継がないため).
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

    /**
     * つなぐ先を覚える. 前に覚えた物は置き換える.
     *
     * 宛先が前と違えば, 別の ML-Studio につないだことになるので `since` を消す (知らせを初めからにする).
     * 同じ宛先で QR コードを読み直しただけ (トークンだけが替わる) なら `since` を残し,
     * つながらなかった間に終わった学習も知らせる.
     */
    suspend fun save(connection: Connection) {
        // edit の中の書き換えはまとめて 1 度にファイルへ書かれる (途中で止まっても半分だけ書かれない)
        dataStore.edit { preferences ->
            if (preferences[URL] != connection.url) preferences.remove(EVENTS_SINCE)
            preferences[URL] = connection.url
            preferences[TOKEN] = connection.token
        }
    }

    /** 覚えたつなぐ先を消す. */
    suspend fun clear() {
        dataStore.edit { preferences ->
            preferences.remove(URL)
            preferences.remove(TOKEN)
            preferences.remove(EVENTS_SINCE)
        }
    }

    /** 学習の終わりを読んだ所までの時刻 (ML-Studio が返した `now`). まだ無ければ null. */
    suspend fun eventsSince(): String? = dataStore.data.first()[EVENTS_SINCE]

    /**
     * `since` を [since] に替える (null なら消して初めからにする). [connection] が今覚えているつなぐ先と同じときだけ書く.
     *
     * 知らせの確認は時間がかかるので, その間に別の ML-Studio につなぎ替えることがある.
     * そのとき古いつなぐ先の時刻で新しいつなぐ先の `since` を上書きしないよう, 確認と書き込みを 1 つの `edit` の中で行う.
     *
     * @return 書いたら true. つなぐ先が替わっていて書かなかったら false
     */
    suspend fun saveEventsSince(connection: Connection, since: String?): Boolean {
        var written = false
        dataStore.edit { preferences ->
            if (preferences[URL] == connection.url && preferences[TOKEN] == connection.token) {
                if (since == null) preferences.remove(EVENTS_SINCE) else preferences[EVENTS_SINCE] = since
                written = true
            }
        }
        return written
    }

    private companion object {
        val URL = stringPreferencesKey("url")
        val TOKEN = stringPreferencesKey("token")
        val EVENTS_SINCE = stringPreferencesKey("events_since")
    }
}
