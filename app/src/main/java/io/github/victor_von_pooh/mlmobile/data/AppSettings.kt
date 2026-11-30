package io.github.victor_von_pooh.mlmobile.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.datastore.preferences.core.emptyPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException

/**
 * 設定の値のファイル. つなぐ先のファイル (`connection`) とは分ける
 * (つなぐ先を消しても, 知らせの設定は残すため).
 *
 * 同じファイルに DataStore を 2 つ作ると壊れるので, ファイルの外側 (トップレベル) に 1 度だけ書く.
 */
val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

/**
 * 学習の終わりを確認する間隔.
 *
 * WorkManager の定期の仕事は 15 分より短くできないので, 最短を 15 分にする.
 *
 * @property minutes 間隔 (分)
 */
enum class CheckInterval(val minutes: Long) {
    Minutes15(15),
    Minutes30(30),
    Hour1(60),
    Hours3(180),
    ;

    companion object {
        /** 初めの間隔. 学習の終わりを早く知らせるため, 最短にする. */
        val Default = Minutes15

        /** 覚えた分の数 [minutes] から間隔を引く. 知らない値 (書き換わった, 将来消えた) は [Default]. */
        fun fromMinutes(minutes: Int?): CheckInterval = entries.firstOrNull { it.minutes == minutes?.toLong() } ?: Default
    }
}

/**
 * 設定の画面で変えられる値 (学習の終わりの知らせの有無と確認の間隔) を端末に覚える.
 *
 * 値は DataStore に書くので, アプリを開き直しても残る. 保存した値が無いときは, 知らせは入り ([notificationsEnabled]),
 * 間隔は [CheckInterval.Default] (今までの動きと同じ) になる.
 */
class SettingsStore(private val dataStore: DataStore<Preferences>) {
    // ファイルを読めなかったとき (IOException) は, 落とさずに保存した値が無いのと同じに扱う (初めの値で動く)
    private val data: Flow<Preferences> = dataStore.data.catch { e ->
        if (e is IOException) emit(emptyPreferences()) else throw e
    }

    /** 学習の終わりを通知で知らせるか. 変わるたびに新しい値が流れる. */
    val notificationsEnabled: Flow<Boolean> = data.map { it[NOTIFICATIONS_ENABLED] ?: true }

    /** 確認の間隔. */
    val checkInterval: Flow<CheckInterval> = data.map { CheckInterval.fromMinutes(it[CHECK_INTERVAL_MINUTES]) }

    /** 学習の終わりの知らせを入れるか切るかを覚える. */
    suspend fun setNotificationsEnabled(enabled: Boolean) {
        dataStore.edit { it[NOTIFICATIONS_ENABLED] = enabled }
    }

    /** 確認の間隔を覚える. */
    suspend fun setCheckInterval(interval: CheckInterval) {
        dataStore.edit { it[CHECK_INTERVAL_MINUTES] = interval.minutes.toInt() }
    }

    /** 今の設定を 1 度だけ読む (アプリの始まりに仕事を入れるときに使う). */
    suspend fun snapshot(): Snapshot = Snapshot(notificationsEnabled.first(), checkInterval.first())

    /** ある時点の設定. */
    data class Snapshot(val notificationsEnabled: Boolean, val checkInterval: CheckInterval)

    private companion object {
        val NOTIFICATIONS_ENABLED = booleanPreferencesKey("notifications_enabled")
        val CHECK_INTERVAL_MINUTES = intPreferencesKey("check_interval_minutes")
    }
}
