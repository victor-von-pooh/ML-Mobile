package io.github.victor_von_pooh.mlmobile.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.victor_von_pooh.mlmobile.AppContainer
import io.github.victor_von_pooh.mlmobile.ui.connect.ForgetNotice
import io.github.victor_von_pooh.mlmobile.ui.connect.ForgetNotices
import io.github.victor_von_pooh.mlmobile.data.CheckInterval
import io.github.victor_von_pooh.mlmobile.data.ConnectionStore
import io.github.victor_von_pooh.mlmobile.data.NotificationKinds
import io.github.victor_von_pooh.mlmobile.data.QuietHours
import io.github.victor_von_pooh.mlmobile.data.RemoveResult
import io.github.victor_von_pooh.mlmobile.data.SavedStudio
import io.github.victor_von_pooh.mlmobile.data.SwitchResult
import io.github.victor_von_pooh.mlmobile.data.SettingsStore
import io.github.victor_von_pooh.mlmobile.notification.TrainingEventsScheduler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * 設定の画面に表示する項目の全て.
 *
 * @property loaded 保存した値を読み終えたか. 読み終えるまでは画面に何も表示しない (初めの値を見せて, すぐ替わらないようにするため)
 * @property notificationsEnabled 学習の終わりを通知するか
 * @property kinds 通知する終わりの種類 (完了, 中断, 失敗). 全体の通知がオフでも値は保存している
 * @property checkInterval 学習の終わりを確認する間隔
 * @property quietHours 通知しない時間帯
 * @property studios 保存した ML-Studio の一覧 (今使う 1 件が先頭). 保存していなければ空
 * @property switchProblem 直前の切り替えができなかった理由. 無ければ null
 * @property busy 切り替えや削除の途中か (二度タップで画面の移動が重ならないよう, タップできなくする)
 */
data class SettingsState(
    val loaded: Boolean = false,
    val notificationsEnabled: Boolean = true,
    val kinds: NotificationKinds = NotificationKinds.All,
    val checkInterval: CheckInterval = CheckInterval.Default,
    val quietHours: QuietHours = QuietHours(),
    val studios: List<SavedStudio> = emptyList(),
    val switchProblem: SwitchProblem? = null,
    val busy: Boolean = false,
) {
    /** 新しい ML-Studio を追加できるか (保存した件数が上限に届いていないか). */
    val canAdd: Boolean get() = studios.size < ConnectionStore.MAX_STUDIOS
}

/** 切り替えができなかった理由. */
enum class SwitchProblem {
    /** 保存したトークンを一時的な不具合で今は読めない. アプリを開き直せば読めるかもしれない. */
    Temporary,

    /** 保存したトークンを読めず, その件を削除した. QR コードをもう一度読み取って追加し直す. */
    Unreadable,

    /** 予期しない失敗で切り替えや削除を終えられなかった. もう一度試せる. */
    Failed,
}

/** 保存した設定の値. 2 つの Flow に分けて束ね, 型を保ったまま 1 つの状態にするためのコンテナ. */
private data class Preferences(
    val enabled: Boolean,
    val kinds: NotificationKinds,
    val interval: CheckInterval,
    val quiet: QuietHours,
)

/** 接続先の一覧と操作の途中の状態. [Preferences] と同じ理由のコンテナ. */
private data class Connections(val studios: List<SavedStudio>, val problem: SwitchProblem?, val busy: Boolean)

/**
 * 設定の画面の動き.
 *
 * 変えた値は [SettingsStore] に保存し, 学習の終わりを確認するジョブは [scheduler] で登録し直す
 * (通知をオフにしたら取り消し, オンにしたら戻し, 間隔を替えたら新しい間隔で登録し直す).
 *
 * @param settings 設定の保存
 * @param connections 接続先の保存. 保存した ML-Studio の切り替えと削除をここで行う
 * @param scheduler 学習の終わりを確認するジョブを登録する入口
 */
class SettingsViewModel(
    private val settings: SettingsStore,
    private val connections: ConnectionStore,
    private val scheduler: TrainingEventsScheduler,
    private val notices: ForgetNotices = ForgetNotices(),
) : ViewModel() {
    private val switchProblem = MutableStateFlow<SwitchProblem?>(null)

    /** 切り替えや削除の途中か. 成功すると画面を移るので, 戻すのは失敗して画面に留まるときだけ. */
    private val busy = MutableStateFlow(false)

    /** 画面に表示する項目. 保存した値が変わるたびに新しくなる. */
    val state: StateFlow<SettingsState> = combine(
        combine(settings.notificationsEnabled, settings.notificationKinds, settings.checkInterval, settings.quietHours, ::Preferences),
        combine(connections.studios, switchProblem, busy, ::Connections),
    ) { preferences, connection ->
        SettingsState(
            loaded = true,
            notificationsEnabled = preferences.enabled,
            kinds = preferences.kinds,
            checkInterval = preferences.interval,
            quietHours = preferences.quiet,
            studios = connection.studios,
            switchProblem = connection.problem,
            busy = connection.busy,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), SettingsState())

    /**
     * 値の保存とジョブの登録を 1 つずつ順に行うためのロック. 続けてタップされても, 保存と登録の順がずれないようにする
     * (保存は後の操作の値, 登録は前の操作の値になると, 設定と実際のジョブが食い違うため).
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

    /** 学習の終わりの通知をオンにする ([enabled] が真) かオフにする. ジョブも合わせて登録するか取り消す. */
    fun setNotificationsEnabled(enabled: Boolean) {
        apply {
            settings.setNotificationsEnabled(enabled)
            if (enabled) {
                // オフにしていた間に終わった学習を, オンに戻した途端にまとめて通知しない. 読んだ所までの時刻を消し,
                // 次の確認を最初の回 (今の時刻を保存するだけ) にする (通知が許可されていない間の扱いと同じ)
                connections.connection.first()?.let {
                    connections.saveEventsSince(it, null)
                    connections.saveResultsSeen(it, null)
                }
                scheduler.schedule(settings.checkInterval.first(), replace = true)
            } else {
                scheduler.cancel()
            }
        }
    }

    /**
     * 通知する終わりの種類を替える. 4 つともオフにしても確認は続ける (全体の通知をオフにするのとは別).
     * 確認のジョブは止めないので, since は進み続け, 後でオンに戻しても古い終わりはまとめて通知しない.
     * 確認のたびに設定を読むので, ジョブの登録し直しは不要.
     */
    fun setNotifyCompleted(enabled: Boolean) = apply { settings.setNotifyCompleted(enabled) }

    /** 中断の通知をオンにするかオフにするか. */
    fun setNotifyStopped(enabled: Boolean) = apply { settings.setNotifyStopped(enabled) }

    /** 失敗の通知をオンにするかオフにするか. */
    fun setNotifyFailed(enabled: Boolean) = apply { settings.setNotifyFailed(enabled) }

    /** 学習の警告の通知をオンにするかオフにするか. */
    fun setNotifyWarning(enabled: Boolean) = apply { settings.setNotifyWarning(enabled) }

    /** 新しい結果の通知をオンにするかオフにするか. */
    fun setNotifyResults(enabled: Boolean) = apply {
        settings.setNotifyResults(enabled)
        // オンに戻したとき, オフの間に増えた結果をまとめて通知しないよう, 確認済みの記録を消す (次の確認は初回になる)
        if (enabled) connections.connection.first()?.let { connections.saveResultsSeen(it, null) }
    }

    /**
     * 通知しない時間帯を使うかどうか. 確認のたびに設定を読むので, ジョブの登録し直しは不要.
     * 確認のジョブは動かし続け, 時間帯の間は通知だけを送らない.
     */
    fun setQuietEnabled(enabled: Boolean) = apply { settings.setQuietEnabled(enabled) }

    /** 時間帯の始まりを 0 時からの分で替える. */
    fun setQuietStart(minute: Int) = apply { settings.setQuietStart(minute) }

    /** 時間帯の終わりを 0 時からの分で替える. */
    fun setQuietEnd(minute: Int) = apply { settings.setQuietEnd(minute) }

    /** 確認の間隔を [interval] にする. 通知がオンのときだけ, ジョブを新しい間隔で登録し直す (オフのときは動かさない). */
    fun setCheckInterval(interval: CheckInterval) {
        apply {
            settings.setCheckInterval(interval)
            if (settings.notificationsEnabled.first()) scheduler.schedule(interval, replace = true)
        }
    }

    /**
     * 保存した ML-Studio [url] に切り替える. 切り替えたら [onSwitched] を呼ぶ (接続し直す画面へ移る).
     * できなかったときは [SwitchProblem] を画面に表示し, 移らない.
     */
    fun switchTo(url: String, onSwitched: () -> Unit) {
        // 処理の途中のタップし直しは受けない (画面の移動が 2 重にならないため)
        if (!busy.compareAndSet(expect = false, update = true)) return
        viewModelScope.launch {
            switchProblem.value = null
            // 自分で選んだ切り替えなので, 前の削除の案内は残さない
            notices.clear()
            // 画面を移る (成功) 以外では必ず戻す. 移る処理が投げたときも戻す (leaving は移り終えてから立てる). 例外で戻らないと, 設定のボタンがタップできないままになる
            var leaving = false
            try {
                when (connections.switchTo(url)) {
                    SwitchResult.Switched -> {
                        onSwitched()
                        leaving = true
                    }
                    SwitchResult.TemporarilyUnreadable -> switchProblem.value = SwitchProblem.Temporary
                    SwitchResult.Unreadable -> switchProblem.value = SwitchProblem.Unreadable
                    SwitchResult.NotFound -> Unit
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                switchProblem.value = SwitchProblem.Failed
            } finally {
                if (!leaving) busy.value = false
            }
        }
    }

    /**
     * 保存した ML-Studio [url] を削除する (トークンも消える). 今使う件を消したときは, ほかの件があれば替えて
     * [onSwitched], 無ければ [onDisconnected] を呼ぶ (どちらも接続し直す画面へ移る). 今使っていない件なら画面に留まる.
     */
    fun remove(url: String, onSwitched: () -> Unit, onDisconnected: () -> Unit) {
        if (!busy.compareAndSet(expect = false, update = true)) return
        viewModelScope.launch {
            switchProblem.value = null
            var leaving = false
            try {
                when (val result = connections.remove(url)) {
                    RemoveResult.Removed -> Unit
                    is RemoveResult.SwitchedToOther -> {
                        // 接続の画面で削除したときと同じ案内を, 切り替えた後の問題のタブに出す
                        notices.post(ForgetNotice(result.removed.name ?: result.removed.url, result.next.name ?: result.next.url))
                        onSwitched()
                        leaving = true
                    }
                    is RemoveResult.NoneLeft -> {
                        onDisconnected()
                        leaving = true
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                switchProblem.value = SwitchProblem.Failed
            } finally {
                if (!leaving) busy.value = false
            }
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
                        notices = container.forgetNotices,
                    )
                }
            }
    }
}
