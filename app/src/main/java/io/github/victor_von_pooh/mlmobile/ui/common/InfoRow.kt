package io.github.victor_von_pooh.mlmobile.ui.common

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import io.github.victor_von_pooh.mlmobile.R

/**
 * カードの 1 行. 項目の名前を左に, 値を右に太字で表示する. 学習のジョブのカードと結果のカードが使う.
 *
 * @param label 項目の名前の文の番号
 * @param value 値の文の番号と入れる値. 値が無いときは `Message(R.string.value_none)` (「-」) を渡す
 * @param wrapValue 値が長くなりうるときは真. 値が残りの幅の中で折り返し, 項目の名前を詰めない (識別子など)
 */
@Composable
fun InfoRow(@StringRes label: Int, value: Message, modifier: Modifier = Modifier, wrapValue: Boolean = false) {
    Row(modifier = modifier.fillMaxWidth()) {
        val labelText = stringResource(label)
        // *value.args.toTypedArray() は, 並びを 1 つずつの引数に広げて渡す書き方
        val valueText = stringResource(value.id, *value.args.toTypedArray())
        // 読み上げでは, 項目の名前と値を 1 つにつなげて読む (「エポック 3 / 20」). 値が無いときの「-」は
        // 記号として読まれてしまうので「なし」と読ませる. 名前の文字は値に含めるので, 名前だけを別に読ませない
        val spoken = if (value.id == R.string.value_none) {
            stringResource(R.string.value_spoken_none, labelText)
        } else {
            stringResource(R.string.value_spoken, labelText, valueText)
        }
        Text(
            text = labelText,
            style = MaterialTheme.typography.bodyMedium,
            // clearAndSetSemantics {} は, この文字の読み上げを空にする (値の側がまとめて読むため)
            modifier = (if (wrapValue) Modifier else Modifier.weight(1f)).clearAndSetSemantics {},
        )
        Text(
            text = valueText,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
            modifier = (if (wrapValue) Modifier.weight(1f) else Modifier).semantics { contentDescription = spoken },
            textAlign = if (wrapValue) TextAlign.End else TextAlign.Unspecified,
        )
    }
}
