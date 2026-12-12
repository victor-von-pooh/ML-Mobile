package io.github.victor_von_pooh.mlmobile.ui.common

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
 * いま表示している一覧が, ML-Studio から読めたデータでなく, 最後に読めた一覧を保存したものか.
 *
 * 一覧のキャッシュの表示中は, ML-Studio に何かを要求する操作 (学習を止める) と, キャッシュに無いデータを読む操作 (曲線, 結果の詳細と共有) を表示しない.
 * 画面の中身を描く部品が, 引数を増やさずにこれを見て操作を隠せるよう, 値の受け渡しの仕組み
 * (CompositionLocal. 親から子へ引数を通さずに値を渡す Compose の仕組み) で渡す. 既定は偽.
 */
val LocalShowingSnapshot = compositionLocalOf { false }

/**
 * 最後に読めた何を表示しているか. 帯の文で「…の時点の一覧です」と「…の時点の進捗です」のどちらを使うかを決める.
 * 学習のタブで見ているのはジョブの進捗なので, 「一覧」では何が古いのかが分かりにくい. そのため学習のタブだけ [Progress] にする.
 */
enum class SnapshotSubject { List, Progress }

/**
 * 一覧のキャッシュを表示していることを伝える帯. 「11/30 21:05 の時点の一覧です. ML-Studio に接続すると更新されます」.
 *
 * 読み上げでは, 帯が表示されたときに 1 度だけ読み上げる (一覧を読み込めなかったときのエラーのカードと同じ).
 * 色は, エラーのカード (赤系) と区別できる落ち着いた色 (テーマの secondaryContainer と onSecondaryContainer) にする.
 * 読み込めなかった理由はエラーのカードが伝え, 帯は「古いかもしれない」ことだけを伝えるので, 色で区別する.
 *
 * @param savedAt 一覧を保存した時刻の文字 (時差付きの ISO 8601). 読めなければ「前に読めた一覧です」の文にする
 * @param note 帯に添える 1 文 (一覧のキャッシュの表示中に使えない操作の案内など). 無ければ表示しない
 * @param subject 表示しているものの呼び方. 学習のタブは [SnapshotSubject.Progress]
 */
@Composable
fun SnapshotBanner(savedAt: String, modifier: Modifier = Modifier, note: String? = null, subject: SnapshotSubject = SnapshotSubject.List) {
    val time = formatTime(savedAt)
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        ),
    ) {
        // 2 つの文を 1 つにまとめて, 表示されたときに続けて読み上げる
        Column(
            modifier = Modifier
                .padding(16.dp)
                .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = when {
                    time == null && subject == SnapshotSubject.Progress -> stringResource(R.string.snapshot_banner_progress_no_time)
                    time == null -> stringResource(R.string.snapshot_banner_no_time)
                    subject == SnapshotSubject.Progress -> stringResource(R.string.snapshot_banner_progress, time)
                    else -> stringResource(R.string.snapshot_banner, time)
                },
            )
            if (note != null) Text(note)
        }
    }
}

/** Android Studio で見た目を確認するためのプレビュー. アプリには表示されない. */
@Preview(showBackground = true)
@Composable
private fun SnapshotBannerPreview() {
    MLMobileTheme {
        SnapshotBanner(savedAt = "2026-11-30T21:05:00+09:00")
    }
}
