package io.github.victor_von_pooh.mlmobile.shortcut

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * アプリのアイコンを長押ししたときのショートカットが開くタブ.
 * ショートカットの定義は res/xml/shortcuts.xml で, タップするとここの [action] を載せた Intent で [io.github.victor_von_pooh.mlmobile.MainActivity] が開く.
 *
 * @property action ショートカットの Intent の action. 名前をアプリのパッケージ名で始め, 他のアプリの action と重ねない
 */
enum class ShortcutTarget(val action: String) {
    /** 学習のタブ. 問題は今アプリで選んでいるもののまま (選んでいなければ, 問題のタブで選ぶ案内が表示される). */
    Training("io.github.victor_von_pooh.mlmobile.action.OPEN_TRAINING"),

    /** 写真のタブ. 問題の扱いは学習のタブと同じ. */
    Photo("io.github.victor_von_pooh.mlmobile.action.OPEN_PHOTO"),
}

/**
 * Intent の action からショートカットの行き先を決める. 知らない action と null は null (何も開かない).
 *
 * MainActivity は他のアプリからも開けるので, 受け付けるのは action だけにし, 問題の名前やトークンなどの
 * extra は読まない (外から画面に好きな値を表示させないため). 問題は今選んでいるものを使う.
 */
fun shortcutTargetOf(action: String?): ShortcutTarget? = ShortcutTarget.entries.firstOrNull { it.action == action }

/**
 * ショートカットで開く要求の置き場. アプリに 1 つ ([io.github.victor_von_pooh.mlmobile.AppContainer] が持つ).
 *
 * ショートカットをタップした時点では, 画面がまだ ML-Studio との接続の画面にいることがある. そこで要求を保持し,
 * 接続した後の画面ができたら読んで [consume] で空にする (通知の
 * [io.github.victor_von_pooh.mlmobile.notification.TrainingOpenRequests] と同じ流れ). 接続できないままなら接続の画面が表示される.
 * 接続先を消す, 替える, 読めなくて捨てるときは [clear] で空にする.
 */
class ShortcutRequests {
    private val _request = MutableStateFlow<ShortcutTarget?>(null)

    /** 受けていない要求. 無ければ null. */
    val request: StateFlow<ShortcutTarget?> = _request.asStateFlow()

    /** 要求を保持する. まだ受けていない要求は置き換える. */
    fun post(target: ShortcutTarget) {
        _request.value = target
    }

    /** 保持している要求を捨てる. */
    fun clear() {
        _request.value = null
    }

    /** 要求 [target] を受けたので空にする. その間に別の要求が来ていたら残す. */
    fun consume(target: ShortcutTarget) {
        _request.compareAndSet(target, null)
    }
}
