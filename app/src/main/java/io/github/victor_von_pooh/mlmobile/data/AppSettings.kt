package io.github.victor_von_pooh.mlmobile.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.datastore.preferences.core.emptyPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException
import java.time.LocalTime

/**
 * 設定の値のファイル. 接続先のファイル (`connection`) とは分ける
 * (接続先を消しても, 通知の設定は残すため).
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
        /** 初めの間隔. 学習の終わりを早く通知するため, 最短にする. */
        val Default = Minutes15

        /** 保存した分の数 [minutes] から間隔を取得する. 未知の値 (書き換わった, 将来消えた) は [Default]. */
        fun fromMinutes(minutes: Int?): CheckInterval = entries.firstOrNull { it.minutes == minutes?.toLong() } ?: Default
    }
}

/**
 * 通知する種類. 学習の終わり方 (完了, 中断, 失敗) と学習の警告ごとにオンにするかオフにするかを決める.
 *
 * 全てオンが初めの値 (今までの動きと同じ). 全体の通知のスイッチ ([SettingsStore.notificationsEnabled]) とは別に保存する.
 *
 * @property completed 完了 ([JobState.Completed]) を通知するか
 * @property stopped 中断 ([JobState.Stopped]) を通知するか
 * @property failed 失敗 ([JobState.Failed]) を通知するか
 * @property warning 学習の警告 ([TrainingWarning]) を通知するか
 * @property results 結果の一覧に新しい結果が増えたことを通知するか
 */
data class NotificationKinds(
    val completed: Boolean = true,
    val stopped: Boolean = true,
    val failed: Boolean = true,
    val warning: Boolean = true,
    val results: Boolean = true,
) {
    /** 終わった状態 [state] を通知するか. 終わっていない状態と未知の値は通知しない. */
    fun allows(state: JobState): Boolean =
        when (state) {
            JobState.Completed -> completed
            JobState.Stopped -> stopped
            JobState.Failed -> failed
            JobState.Running, JobState.Finishing, JobState.Unknown -> false
        }

    companion object {
        /** 全ての種類を通知する. */
        val All = NotificationKinds()
    }
}

/**
 * 通知しない時間帯. 日をまたぐ範囲 (例: 23:00 から 7:00) も扱う.
 *
 * 時刻は 0 時からの分 (0 から 1439) で持つ. 始まりは含み, 終わりは含まない (7:00 が終わりなら 7:00 ちょうどから通知する).
 * 始まりと終わりが同じときは, 時間帯を使わないのと同じに扱う.
 *
 * @property enabled 時間帯を使うか. 初めは使わない
 * @property startMinute 始まりの時刻 (0 時からの分)
 * @property endMinute 終わりの時刻 (0 時からの分)
 */
data class QuietHours(
    val enabled: Boolean = false,
    val startMinute: Int = DEFAULT_START_MINUTE,
    val endMinute: Int = DEFAULT_END_MINUTE,
) {
    /** 時間帯が空 (始まりと終わりが同じ) か. */
    val isEmptyRange: Boolean get() = startMinute == endMinute

    /** [time] が通知しない時間帯の中か. 使っていないときと空の時間帯は false. */
    fun isQuietAt(time: LocalTime): Boolean {
        if (!enabled || isEmptyRange) return false
        val minute = time.hour * 60 + time.minute
        return if (startMinute < endMinute) {
            minute in startMinute until endMinute
        } else {
            // 日をまたぐ範囲: 始まりから 24 時まで, または 0 時から終わりまで
            minute >= startMinute || minute < endMinute
        }
    }

    companion object {
        /** 初めの始まり (23:00). 使うと決めたとき, 夜の間になるようにする. */
        const val DEFAULT_START_MINUTE = 23 * 60

        /** 初めの終わり (7:00). */
        const val DEFAULT_END_MINUTE = 7 * 60
    }
}

/**
 * 設定の画面で変えられる値 (学習の終わりの通知の有無と確認の間隔) を端末に保存する.
 *
 * 値は DataStore に書くので, アプリを開き直しても残る. 保存した値が無いときは, 通知はオン ([notificationsEnabled]),
 * 間隔は [CheckInterval.Default] (今までの動きと同じ) になる.
 */
class SettingsStore(private val dataStore: DataStore<Preferences>) {
    // ファイルを読めなかったとき (IOException) は, 落とさずに保存した値が無いのと同じに扱う (初めの値で動く)
    private val data: Flow<Preferences> = dataStore.data.catch { e ->
        if (e is IOException) emit(emptyPreferences()) else throw e
    }

    /** 学習の終わりを通知するか. 変わるたびに新しい値が流れる. */
    val notificationsEnabled: Flow<Boolean> = data.map { it[NOTIFICATIONS_ENABLED] ?: true }

    /** 確認の間隔. */
    val checkInterval: Flow<CheckInterval> = data.map { CheckInterval.fromMinutes(it[CHECK_INTERVAL_MINUTES]) }

    /** 学習の終わりの通知をオンにするかオフにするかを保存する. */
    suspend fun setNotificationsEnabled(enabled: Boolean) {
        dataStore.edit { it[NOTIFICATIONS_ENABLED] = enabled }
    }

    /** 通知する終わりの種類. 保存した値が無い種類はオン. */
    val notificationKinds: Flow<NotificationKinds> = data.map {
        NotificationKinds(
            completed = it[NOTIFY_COMPLETED] ?: true,
            stopped = it[NOTIFY_STOPPED] ?: true,
            failed = it[NOTIFY_FAILED] ?: true,
            warning = it[NOTIFY_WARNING] ?: true,
            results = it[NOTIFY_RESULTS] ?: true,
        )
    }

    /** 完了の通知をオンにするかオフにするかを保存する. */
    suspend fun setNotifyCompleted(enabled: Boolean) {
        dataStore.edit { it[NOTIFY_COMPLETED] = enabled }
    }

    /** 中断の通知をオンにするかオフにするかを保存する. */
    suspend fun setNotifyStopped(enabled: Boolean) {
        dataStore.edit { it[NOTIFY_STOPPED] = enabled }
    }

    /** 失敗の通知をオンにするかオフにするかを保存する. */
    suspend fun setNotifyFailed(enabled: Boolean) {
        dataStore.edit { it[NOTIFY_FAILED] = enabled }
    }

    /** 学習の警告の通知をオンにするかオフにするかを保存する. */
    suspend fun setNotifyWarning(enabled: Boolean) {
        dataStore.edit { it[NOTIFY_WARNING] = enabled }
    }

    /** 新しい結果の通知をオンにするかオフにするかを保存する. */
    suspend fun setNotifyResults(enabled: Boolean) {
        dataStore.edit { it[NOTIFY_RESULTS] = enabled }
    }

    /** 通知しない時間帯. 保存した値が無いときは使わない. 時刻が範囲の外の値は初めの値にする. */
    val quietHours: Flow<QuietHours> = data.map {
        QuietHours(
            enabled = it[QUIET_ENABLED] ?: false,
            startMinute = it[QUIET_START_MINUTE]?.takeIf { m -> m in 0 until MINUTES_PER_DAY } ?: QuietHours.DEFAULT_START_MINUTE,
            endMinute = it[QUIET_END_MINUTE]?.takeIf { m -> m in 0 until MINUTES_PER_DAY } ?: QuietHours.DEFAULT_END_MINUTE,
        )
    }

    /** 通知しない時間帯を使うかどうかを保存する. */
    suspend fun setQuietEnabled(enabled: Boolean) {
        dataStore.edit { it[QUIET_ENABLED] = enabled }
    }

    /** 時間帯の始まりを 0 時からの分で保存する. */
    suspend fun setQuietStart(minute: Int) {
        dataStore.edit { it[QUIET_START_MINUTE] = minute.coerceIn(0, MINUTES_PER_DAY - 1) }
    }

    /** 時間帯の終わりを 0 時からの分で保存する. */
    suspend fun setQuietEnd(minute: Int) {
        dataStore.edit { it[QUIET_END_MINUTE] = minute.coerceIn(0, MINUTES_PER_DAY - 1) }
    }

    /** 確認の間隔を保存する. */
    suspend fun setCheckInterval(interval: CheckInterval) {
        dataStore.edit { it[CHECK_INTERVAL_MINUTES] = interval.minutes.toInt() }
    }

    /**
     * 学習のタブで通知の許可を 1 度求め終えたか. 許可した, 断った, 「今はしない」を選んだのどれかで真になる.
     * 真になった後は学習のタブで求めず, 設定の画面にだけ案内を残す (アプリを開き直しても, 断った人に何度も求めないため).
     */
    val notificationPromptDone: Flow<Boolean> = data.map { it[NOTIFICATION_PROMPT_DONE] ?: false }

    /** 学習のタブで通知の許可を求め終えたことを保存する. */
    suspend fun setNotificationPromptDone() {
        dataStore.edit { it[NOTIFICATION_PROMPT_DONE] = true }
    }

    /**
     * 初めてのときだけ出す説明のうち, もう見たもののキーの集まり (loss の曲線の操作の説明など).
     * 端末についての記録なので, 複数の ML-Studio で共通にし, 接続先を消しても残す.
     */
    val hintsSeen: Flow<Set<String>> = data.map { it[HINTS_SEEN] ?: emptySet() }

    /** 説明 [key] を見たことを保存する. */
    suspend fun markHintSeen(key: String) {
        dataStore.edit { it[HINTS_SEEN] = (it[HINTS_SEEN] ?: emptySet()) + key }
    }

    /** 今の設定を 1 度だけ読む (アプリの始まりに仕事を登録するときに使う). */
    suspend fun snapshot(): Snapshot = Snapshot(notificationsEnabled.first(), checkInterval.first())

    /** ある時点の設定. */
    data class Snapshot(val notificationsEnabled: Boolean, val checkInterval: CheckInterval)

    private companion object {
        val NOTIFICATIONS_ENABLED = booleanPreferencesKey("notifications_enabled")
        val NOTIFY_COMPLETED = booleanPreferencesKey("notify_completed")
        val NOTIFY_STOPPED = booleanPreferencesKey("notify_stopped")
        val NOTIFY_FAILED = booleanPreferencesKey("notify_failed")
        val NOTIFY_WARNING = booleanPreferencesKey("notify_warning")
        val NOTIFY_RESULTS = booleanPreferencesKey("notify_results")
        val QUIET_ENABLED = booleanPreferencesKey("quiet_enabled")
        val QUIET_START_MINUTE = intPreferencesKey("quiet_start_minute")
        val QUIET_END_MINUTE = intPreferencesKey("quiet_end_minute")
        const val MINUTES_PER_DAY = 24 * 60
        val CHECK_INTERVAL_MINUTES = intPreferencesKey("check_interval_minutes")
        val NOTIFICATION_PROMPT_DONE = booleanPreferencesKey("notification_prompt_done")
        val HINTS_SEEN = stringSetPreferencesKey("hints_seen")
    }
}
