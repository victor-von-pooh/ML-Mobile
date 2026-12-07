package io.github.victor_von_pooh.mlmobile.ui.connect

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 今使う接続先を削除して別の ML-Studio に替わったときの案内の置き場. アプリに 1 つ ([io.github.victor_von_pooh.mlmobile.AppContainer] が持つ).
 *
 * 案内を出すのは, 接続の画面の「接続先を削除」と設定の「削除」. 読むのは接続した後の画面 (問題のタブ).
 * 接続の画面は接続できると接続した後の画面へ移り, ViewModel ごと消える. そのため, 案内は画面より長く残る
 * この置き場に置き, 接続した後の画面が読む (一瞬で消えて読めなくなるのを避けるため).
 * 案内は, 読んだ人が閉じたとき, 設定や接続の画面へ移ったとき, 新しく削除や接続を始めたときに [clear] で消す.
 */
class ForgetNotices {
    private val _notice = MutableStateFlow<ForgetNotice?>(null)

    /** 読まれていない案内. 無ければ null. */
    val notice: StateFlow<ForgetNotice?> = _notice.asStateFlow()

    /** 案内を置く. 前の案内は置き換える. */
    fun post(notice: ForgetNotice) {
        _notice.value = notice
    }

    /** 案内を消す. */
    fun clear() {
        _notice.value = null
    }

    /** 案内 [notice] を閉じたので消す. その間に別の案内が置かれていたら残す. */
    fun dismiss(notice: ForgetNotice) {
        _notice.compareAndSet(notice, null)
    }
}
