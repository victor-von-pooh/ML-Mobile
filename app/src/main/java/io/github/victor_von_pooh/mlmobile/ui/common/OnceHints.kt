package io.github.victor_von_pooh.mlmobile.ui.common

import androidx.compose.runtime.staticCompositionLocalOf
import io.github.victor_von_pooh.mlmobile.data.SettingsStore
import kotlinx.coroutines.flow.Flow

/**
 * 初めてのときだけ出す説明と, 見たかの記録を結ぶ. 説明の部品は [LocalOnceHints] から受け取る.
 *
 * 操作の仕方を覚えた後も毎回説明を出すと画面の場所を取るので, 1 度操作したら次からは出さない.
 *
 * @property seen もう見た説明のキーの集まり
 * @property markSeen 説明のキーを見たことにする
 */
class OnceHints(val seen: Flow<Set<String>>, val markSeen: suspend (String) -> Unit) {
    companion object {
        /** loss の曲線の指の操作の説明 (ピンチ, ドラッグ, タップ). */
        const val CURVE_TOUCH = "curve_touch"

        /** loss の曲線の TalkBack での操作の説明. 指の操作の説明とは別に記録する (後で TalkBack を使い始めた人にも出すため). */
        const val CURVE_TALKBACK = "curve_talkback"

        /** 設定の保存 [store] に記録する. */
        fun of(store: SettingsStore): OnceHints = OnceHints(store.hintsSeen, store::markHintSeen)
    }
}

/**
 * 画面に渡す [OnceHints]. 接続した後の画面 (`MainScreen`) が渡す.
 * 渡さないとき (画面のテストの入れ物, プレビュー) は null で, 説明を毎回出す.
 *
 * `staticCompositionLocalOf` は, 値が変わると下の全体を描き直す. 画面を開いている間は替わらない値なので, こちらを使う.
 */
val LocalOnceHints = staticCompositionLocalOf<OnceHints?> { null }
