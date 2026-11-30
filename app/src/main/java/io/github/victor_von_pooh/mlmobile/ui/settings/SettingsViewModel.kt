package io.github.victor_von_pooh.mlmobile.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.victor_von_pooh.mlmobile.AppContainer
import io.github.victor_von_pooh.mlmobile.data.CheckInterval
import io.github.victor_von_pooh.mlmobile.data.Connection
import io.github.victor_von_pooh.mlmobile.data.ConnectionStore
import io.github.victor_von_pooh.mlmobile.data.InfoResult
import io.github.victor_von_pooh.mlmobile.data.SettingsStore
import io.github.victor_von_pooh.mlmobile.notification.TrainingEventsScheduler
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * 設定の画面に出す物の全て.
 *
 * @property loaded 保存した値を読み終えたか. 読み終えるまでは画面に何も出さない (初めの値を見せて, すぐ替わらないようにするため)
 * @property notificationsEnabled 学習の終わりを通知で知らせるか
 * @property checkInterval 学習の終わりを確認する間隔
 * @property connection 今つないでいる ML-Studio. 覚えていなければ null
 * @property studioName 今つないでいる ML-Studio の名前. まだ読めていない, 読めなかったときは null
 */
data class SettingsState(
    val loaded: Boolean = false,
    val notificationsEnabled: Boolean = true,
    val checkInterval: CheckInterval = CheckInterval.Default,
    val connection: Connection? = null,
    val studioName: String? = null,
)

/**
 * 設定の画面の動き.
 *
 * 変えた値は [SettingsStore] に覚え, 学習の終わりの確認の仕事は [scheduler] で入れ直す
 * (知らせを切ったら取り消し, 入れたら戻し, 間隔を替えたら新しい間隔で入れ直す).
 *
 * @param settings 設定の保存
 * @param connections つなぐ先の保存. 「接続を解除する」で消す
 * @param scheduler 学習の終わりの確認の仕事の登録の入口
 * @param loadStudioName つなぐ先の ML-Studio の名前を読む関数 (読めなければ null. 名前は表示だけに使う)
 */
class SettingsViewModel(
    private val settings: SettingsStore,
    private val connections: ConnectionStore,
    private val scheduler: TrainingEventsScheduler,
    private val loadStudioName: suspend (Connection) -> String? = { null },
) : ViewModel() {
    private val studioName = MutableStateFlow<String?>(null)

    /** 画面に出す物. 保存した値が変わるたびに新しくなる. */
    val state: StateFlow<SettingsState> = combine(
        settings.notificationsEnabled,
        settings.checkInterval,
        connections.connection,
        studioName,
    ) { enabled, interval, connection, name ->
        SettingsState(loaded = true, notificationsEnabled = enabled, checkInterval = interval, connection = connection, studioName = name)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), SettingsState())

    init {
        // 名前は通信で読むので, 画面が開いたあとに出る (つながらなくても設定は触れる)
        viewModelScope.launch {
            val connection = connections.connection.first() ?: return@launch
            studioName.update { loadStudioName(connection) }
        }
    }

    /**
     * 値の保存と仕事の登録を 1 つずつ順に行うための鍵. 続けて押されても, 保存と登録の順がずれないようにする
     * (保存は後の操作の値, 登録は前の操作の値になると, 設定と実際の仕事が食い違うため).
     */
    private val applyLock = Mutex()

    /**
     * 保存と登録を 1 まとまりとして最後まで行う. 保存の後に画面が閉じて [viewModelScope] が取り消されても
     * 登録が抜けないよう, `NonCancellable` (取り消されない) で包む.
     */
    private fun apply(block: suspend () -> Unit) {
        viewModelScope.launch {
            withContext(NonCancellable) { applyLock.withLock { block() } }
        }
    }

    /** 学習の終わりの知らせを入れる ([enabled] が真) か切る. 仕事も合わせて登録するか取り消す. */
    fun setNotificationsEnabled(enabled: Boolean) {
        apply {
            settings.setNotificationsEnabled(enabled)
            if (enabled) {
                // 切っていた間に終わった学習を, 入れ直した途端にまとめて知らせない. 読んだ所までの時刻を消し,
                // 次の確認を最初の回 (今の時刻を覚えるだけ) にする (通知が許されていない間の扱いと同じ)
                connections.connection.first()?.let { connections.saveEventsSince(it, null) }
                scheduler.schedule(settings.checkInterval.first(), replace = true)
            } else {
                scheduler.cancel()
            }
        }
    }

    /** 確認の間隔を [interval] にする. 知らせが入っているときだけ, 仕事を新しい間隔で入れ直す (切っているときは動かさない). */
    fun setCheckInterval(interval: CheckInterval) {
        apply {
            settings.setCheckInterval(interval)
            if (settings.notificationsEnabled.first()) scheduler.schedule(interval, replace = true)
        }
    }

    /** 接続を解除する (覚えたつなぐ先を消す). 消し終えてから [onDone] を呼ぶ. */
    fun disconnect(onDone: () -> Unit) {
        viewModelScope.launch {
            connections.clear()
            onDone()
        }
    }

    companion object {
        /** 画面が見えなくなってから値の購読を止めるまでの猶予 (画面の回転で購読を作り直さないため). */
        private const val STOP_TIMEOUT_MILLIS = 5_000L

        /** この ViewModel の作り方. */
        fun factory(container: AppContainer): ViewModelProvider.Factory =
            viewModelFactory {
                initializer {
                    SettingsViewModel(
                        settings = container.settingsStore,
                        connections = container.connectionStore,
                        scheduler = container.eventsScheduler,
                        loadStudioName = { connection ->
                            (container.studioApi.fetchInfo(connection) as? InfoResult.Ok)?.info?.name
                        },
                    )
                }
            }
    }
}
