package io.github.victor_von_pooh.mlmobile.widget

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import kotlinx.coroutines.flow.first
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json

/**
 * ウィジェット用に保存する値のファイル. 接続先のファイル (`connection`) とは分ける
 * (ウィジェットの値を壊しても, トークンを保存したファイルに響かないため). バックアップにはコピーされない.
 */
val Context.widgetDataStore: DataStore<Preferences> by preferencesDataStore(name = "widget")

/**
 * ウィジェットが描く値の保存. アプリで選んだ問題と, 最後に読んだ学習の状態の 2 つを保存する.
 *
 * ウィジェットはアプリの画面と別に描かれ, アプリが閉じていることも多い. そのため, アプリの中だけにある
 * 「選んだ問題」(画面の状態) をここへ書き写しておく.
 * 読めない値 (JSON の形が合わない, ファイルを読めない) は無かったものとして扱う
 * (バージョンが変わっても, ウィジェットを落とさず「まだ更新していません」に戻すため).
 */
class WidgetStore(private val dataStore: DataStore<Preferences>) {
    private val json = Json { ignoreUnknownKeys = true }

    /** アプリで選んでいる問題. 無ければ null. */
    suspend fun problem(): WidgetProblem? = readOrNull()?.let { decode(it[PROBLEM], WidgetProblem.serializer()) }

    /** 最後に読んだ状態. まだ読んでいなければ null. */
    suspend fun snapshot(): WidgetSnapshot? = readOrNull()?.let { decode(it[SNAPSHOT], WidgetSnapshot.serializer()) }

    /**
     * 選んだ問題を保存し, 前の問題の状態を消す (別の問題の状態を, 新しい問題のものとして表示しないため).
     * 1 つの書き込みで行うので, 途中の形は読まれない.
     */
    suspend fun saveProblem(problem: WidgetProblem) {
        dataStore.edit {
            it[PROBLEM] = json.encodeToString(WidgetProblem.serializer(), problem)
            it.remove(SNAPSHOT)
        }
    }

    /**
     * 読んだ状態を保存する. 今の問題が [forProblem] と同じときだけ書く.
     *
     * 読んでいる間に問題が選び替わることがあるので, 確認と書き込みを 1 つの書き込みの中で行う
     * (前の問題の状態が残らないため).
     *
     * @param stillCurrent 読み始めたときの接続先が今も続いているか. 違えば書かない (前の接続先の結果を残さないため)
     * @return 書いたら true. 問題か接続先が替わっていて書かなかったら false
     */
    suspend fun saveSnapshot(
        snapshot: WidgetSnapshot,
        forProblem: WidgetProblem?,
        stillCurrent: suspend () -> Boolean = { true },
    ): Boolean {
        var written = false
        dataStore.edit {
            if (decode(it[PROBLEM], WidgetProblem.serializer()) == forProblem && stillCurrent()) {
                it[SNAPSHOT] = json.encodeToString(WidgetSnapshot.serializer(), snapshot)
                written = true
            }
        }
        return written
    }

    /** 読んだ状態だけを忘れる (選んでいる問題は残す). */
    suspend fun clearSnapshot() {
        dataStore.edit { it.remove(SNAPSHOT) }
    }

    /** 選んでいる問題と読んだ状態を忘れる. 接続先が無くなったり替わったりしたとき. */
    suspend fun clear() {
        dataStore.edit {
            it.remove(PROBLEM)
            it.remove(SNAPSHOT)
        }
    }

    private suspend fun readOrNull(): Preferences? =
        try {
            dataStore.data.first()
        } catch (_: IOException) {
            null
        }

    private fun <T> decode(text: String?, serializer: KSerializer<T>): T? {
        if (text == null) return null
        return try {
            json.decodeFromString(serializer, text)
        } catch (_: IllegalArgumentException) {
            // SerializationException は IllegalArgumentException の仲間
            null
        }
    }

    private companion object {
        val PROBLEM = stringPreferencesKey("problem")
        val SNAPSHOT = stringPreferencesKey("snapshot")
    }
}
