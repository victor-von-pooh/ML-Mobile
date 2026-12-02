package io.github.victor_von_pooh.mlmobile.ui.common

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme

/**
 * いま出している一覧が, ML-Studio から読めた物でなく最後に読めた物の控えか.
 *
 * 控えの中では, ML-Studio に何かを頼む操作 (学習を止める), 控えに無い物を読む操作 (曲線, 結果の詳細と共有) を出さない.
 * 画面の中身を描く部品が, 引数を増やさずにこれを見て操作を隠せるよう, 値の受け渡しの仕組み
 * (CompositionLocal. 親から子へ引数を通さずに値を渡す Compose の仕組み) で渡す. 既定は偽.
 */
val LocalShowingSnapshot = compositionLocalOf { false }

/**
 * 控えを出していることを知らせる帯. 「11/30 21:05 の時点の一覧です. ML-Studio につながると新しくなります」.
 *
 * 読み上げでは, 出たときに 1 度読む (読めなかったことの札と同じ). 色は誤りの札 (赤系) と分けて,
 * テーマの surfaceVariant と onSurfaceVariant の落ち着いた色にする (読めない理由は札が伝え, 帯は「古いかもしれない」ことだけを伝えるため).
 * 色は画面の配色から取るので, 暗い表示でも読める.
 *
 * @param savedAt 控えを作った時刻の文字 (時差付きの ISO 8601). 読めなければ「前に読めた一覧です」の文にする
 * @param note 帯に添える 1 文 (控えの中で使えない操作の案内など). 無ければ出さない
 */
@Composable
fun SnapshotBanner(savedAt: String, modifier: Modifier = Modifier, note: String? = null) {
    val time = formatTime(savedAt)
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ),
        // 一覧のカードと同じ灰色系なので, 縁の線で帯だと分かるようにする
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        // 2 つの文を 1 つにまとめて, 出たときに続けて読み上げる
        Column(
            modifier = Modifier
                .padding(16.dp)
                .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = if (time != null) {
                    stringResource(R.string.snapshot_banner, time)
                } else {
                    stringResource(R.string.snapshot_banner_no_time)
                },
            )
            if (note != null) Text(note)
        }
    }
}

/** Android Studio で見た目を確かめるための下書き. アプリには出ない. */
@Preview(showBackground = true)
@Composable
private fun SnapshotBannerPreview() {
    MLMobileTheme {
        SnapshotBanner(savedAt = "2026-11-30T21:05:00+09:00")
    }
}
