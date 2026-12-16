package io.github.victor_von_pooh.mlmobile.ui.training

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.data.ScreenNames
import io.github.victor_von_pooh.mlmobile.data.TrainingWarning
import io.github.victor_von_pooh.mlmobile.ui.common.LocalScreenNames

/**
 * 警告の短い文. 画面と通知の題で使う. 文は ML-Studio が返す名前の表 ([ScreenNames.WARNINGS]) から出す. 表に無ければ値のまま.
 * 警告が無い ([TrainingWarning.None]) ときは null.
 */
fun warningText(warning: TrainingWarning, names: ScreenNames): String? =
    if (warning == TrainingWarning.None) null else names.name(ScreenNames.WARNINGS, warning.value)

/**
 * カードに表示する警告の行. 三角のアイコンと短い文を並べる. 警告が無ければ何も描かない.
 *
 * 色だけに頼らないよう, アイコンと文を必ず付け, 色は警告の色 (`error`) にする.
 * 読み上げでは, アイコンは読ませず, 文を「警告: …」と読ませる.
 */
@Composable
fun TrainingWarningRow(warning: TrainingWarning, modifier: Modifier = Modifier) {
    val text = warningText(warning, LocalScreenNames.current) ?: return
    val spoken = stringResource(R.string.training_warning_spoken, text)
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_warning),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
            modifier = Modifier.size(20.dp),
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.error,
            // 読み上げは文の前に「警告」を付けたものにする (アイコンは読ませないので, 警告だと伝わる文はここだけ)
            modifier = Modifier.semantics { contentDescription = spoken },
        )
    }
}
