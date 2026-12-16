package io.github.victor_von_pooh.mlmobile.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.data.ScreenNames

/**
 * ML-Studio から受け取った名前の表 ([ScreenNames]). アプリの画面の根元 (MLMobileNavHost) が渡し, 全ての画面が読む.
 * 渡されていないとき (画面のプレビュー) は空の表で, 名前はキーのまま出る.
 *
 * staticCompositionLocalOf は, 値が替わると下の全てを描き直す仕組み. 表は接続し直したときだけ替わるので, 読む所ごとに
 * 替わりを追う仕組み (compositionLocalOf) にしなくてよい.
 */
val LocalScreenNames = staticCompositionLocalOf { ScreenNames.EMPTY }

/** ML-Studio から受け取った名前 [name] をそのまま出す文. strings.xml の番号で文を渡す所 ([Message]) で使う. */
fun nameMessage(name: String): Message = Message(R.string.value_text, listOf(name))

/** 文 [message] を画面に出す文字にする. 引数の [Message] も文にする ([resolve]). */
@Composable
fun messageText(message: Message): String = message.resolve(LocalContext.current)
