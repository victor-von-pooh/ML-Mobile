package io.github.victor_von_pooh.mlmobile.widget

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json

/**
 * ウィジェット用に覚える値のファイル. つなぐ先のファイル (`connection`) とは分ける
 * (ウィジェットの値を壊しても, トークンを覚えたファイルに響かないため). 控えには写らない.
 */
val Context.widgetDataStore: DataStore<Preferences> by preferencesDataStore(name = "widget")

/**
 * ウィジェットが描く値の保存. アプリで選んだ問題と, 最後に読んだ学習の様子の 2 つを覚える.
 *
 * ウィジェットはアプリの画面と別に描かれ, アプリが閉じていることも多い. そのため, アプリの中だけにある
 * 「選んだ問題」(画面の状態) をここへ書き写しておく.
 * JSON は読めなければ捨てる (版が変わって形が合わなくなっても, ウィジェットを落とさず「まだ読んでいません」に戻すため).
 */
class WidgetStore(private val dataStore: DataStore<Preferences>) {
    private val json = Json { ignoreUnknownKeys = true }

    /** アプリで選んでいる問題. 無ければ null. */
    suspend fun problem(): WidgetProblem? = read(PROBLEM, WidgetProblem.serializer())

    /** 選んでいる問題を覚える. */
    suspend fun saveProblem(problem: WidgetProblem) {
        dataStore.edit { it[PROBLEM] = json.encodeToString(WidgetProblem.serializer(), problem) }
    }

    /** 選んでいる問題と読んだ様子を忘れる. つなぐ先が無くなったとき (別の ML-Studio の問題を出さないため). */
    suspend fun clear() {
        dataStore.edit {
            it.remove(PROBLEM)
            it.remove(SNAPSHOT)
        }
    }

    /** 最後に読んだ様子. まだ読んでいなければ null. */
    suspend fun snapshot(): WidgetSnapshot? = read(SNAPSHOT, WidgetSnapshot.serializer())

    /** 読んだ様子を覚える. */
    suspend fun saveSnapshot(snapshot: WidgetSnapshot) {
        dataStore.edit { it[SNAPSHOT] = json.encodeToString(WidgetSnapshot.serializer(), snapshot) }
    }

    private suspend fun <T> read(key: Preferences.Key<String>, serializer: kotlinx.serialization.KSerializer<T>): T? {
        val text = dataStore.data.first()[key] ?: return null
        return try {
            json.decodeFromString(serializer, text)
        } catch (_: kotlinx.serialization.SerializationException) {
            null
        }
    }

    private companion object {
        val PROBLEM = stringPreferencesKey("problem")
        val SNAPSHOT = stringPreferencesKey("snapshot")
    }
}
