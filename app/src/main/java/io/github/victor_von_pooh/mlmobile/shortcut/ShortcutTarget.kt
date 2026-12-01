package io.github.victor_von_pooh.mlmobile.shortcut

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * アプリのアイコンを長押ししたときのショートカットが開くタブ.
 * ショートカットの定義は res/xml/shortcuts.xml で, 押すとここの [action] を載せた Intent で [io.github.victor_von_pooh.mlmobile.MainActivity] が開く.
 *
 * @property action ショートカットの Intent の action. 名前をアプリのパッケージ名で始め, 他のアプリの action と重ねない
 */
enum class ShortcutTarget(val action: String) {
    /** 学習のタブ. 問題は今アプリで選んでいる物のまま (選んでいなければ, 問題のタブで選ぶ案内が出る). */
    Training("io.github.victor_von_pooh.mlmobile.action.OPEN_TRAINING"),

    /** 写真のタブ. 問題の扱いは学習のタブと同じ. */
    Photo("io.github.victor_von_pooh.mlmobile.action.OPEN_PHOTO"),
}

/**
 * Intent の action からショートカットの行き先を決める. 知らない action と null は null (何も開かない).
 *
 * MainActivity は他のアプリからも開けるので, 受け付けるのは action だけにし, 問題の名前やトークンなどの
 * extra は読まない (外から画面に好きな値を出させないため). 問題は今選んでいる物を使う.
 */
fun shortcutTargetOf(action: String?): ShortcutTarget? = ShortcutTarget.entries.firstOrNull { it.action == action }

/**
 * ショートカットで開く頼みの置き場. アプリに 1 つ ([io.github.victor_von_pooh.mlmobile.AppContainer] が持つ).
 *
 * ショートカットを押した時点では, 画面がまだ ML-Studio との接続の画面にいることがある. そこで頼みを預け,
 * つながった後の画面ができたら読んで [consume] で空にする (通知の
 * [io.github.victor_von_pooh.mlmobile.notification.TrainingOpenRequests] と同じ流れ). つながらないままなら接続の画面が出る.
 * つなぐ先を消す, 替える, 読めなくて捨てるときは [clear] で空にする.
 */
class ShortcutRequests {
    private val _request = MutableStateFlow<ShortcutTarget?>(null)

    /** 受けていない頼み. 無ければ null. */
    val request: StateFlow<ShortcutTarget?> = _request.asStateFlow()

    /** 頼みを預ける. まだ受けていない頼みは置き換える. */
    fun post(target: ShortcutTarget) {
        _request.value = target
    }

    /** 預かっている頼みを捨てる. */
    fun clear() {
        _request.value = null
    }

    /** 頼み [target] を受けたので空にする. その間に別の頼みが来ていたら残す. */
    fun consume(target: ShortcutTarget) {
        _request.compareAndSet(target, null)
    }
}
