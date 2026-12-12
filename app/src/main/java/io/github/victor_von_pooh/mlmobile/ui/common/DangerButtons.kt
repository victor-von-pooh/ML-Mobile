package io.github.victor_von_pooh.mlmobile.ui.common

import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

/**
 * 取り消せない操作 (学習を止める, 削除, 履歴を消す) のボタン. 赤の枠と赤の文字にして, 他の操作と区別する.
 *
 * 塗りのボタンにしないのは, 塗りは「次に押す 1 つ」に使うので, 取り消せない操作を一番目立つボタンにしないため.
 * 押せないときは枠も文字も薄くする (`OutlinedButton` の既定の枠は押せるかで色が変わらないので, 自分で薄くする).
 */
@Composable
internal fun DangerOutlinedButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val danger = MaterialTheme.colorScheme.error
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.testTag(DANGER_BUTTON_TAG).then(modifier),
        border = BorderStroke(1.dp, if (enabled) danger else danger.copy(alpha = DISABLED_ALPHA)),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = danger),
    ) {
        Text(text)
    }
}

/**
 * 確認のダイアログで, 取り消せない操作を実行するボタン. ダイアログのボタンは文字だけのボタン (Material 3 の決まり) のまま,
 * 文字を赤にして「やめる」と見分ける.
 */
@Composable
internal fun DangerTextButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    TextButton(
        onClick = onClick,
        modifier = Modifier.testTag(DANGER_BUTTON_TAG).then(modifier),
        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
    ) {
        Text(text)
    }
}

/** 押せないボタンの枠の濃さ. Material 3 の押せない部品と同じ値. */
private const val DISABLED_ALPHA = 0.38f

/** 画面のテストが, 取り消せない操作のボタン ([DangerOutlinedButton], [DangerTextButton]) を見分けるためのタグ. */
internal const val DANGER_BUTTON_TAG = "danger_button"
