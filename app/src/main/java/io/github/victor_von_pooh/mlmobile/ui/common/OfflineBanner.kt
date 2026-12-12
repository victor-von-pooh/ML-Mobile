package io.github.victor_von_pooh.mlmobile.ui.common

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme

/**
 * ML-Studio に接続できないとき (Tailscale が切れている, Mac がスリープしているなど) の帯.
 * 読めなかったときのエラーのカードと, 最後に読めた一覧の帯 ([SnapshotBanner]) を 1 つにまとめたもの.
 *
 * - 1 行目は「ML-Studio に接続できません。11/30 21:05 の時点の一覧です。」. 最後に読めた一覧を表示しないときは
 *   「ML-Studio に接続できません。」だけにする. 右に文字だけの「再読み込み」を置く
 * - 2 行目は, 最後に読めた一覧の表示中に使えない操作の 1 文 ([note]). 無ければ表示しない
 * - 確認すること (Mac の ML-Studio と Tailscale) の長い文は, 帯の文をタップすると開く. もう一度タップすると閉じる
 *
 * 外では接続がよく切れるので, 帯は小さくまとめ, 最後に読めた一覧が 1 画面目に見えるようにする.
 * 色はエラーのカード (赤系) でなく落ち着いた色 (テーマの secondaryContainer) にする. 待てば読めることが多く,
 * ユーザーが何かを直す必要は少ないため. 401 など ML-Studio が返したエラーは, 今までどおりエラーのカード ([ProblemPanel]) で表示する.
 *
 * 読み上げでは, 帯が表示されたときに 1 度だけ, 1 行目と 2 行目を続けて読む (`liveRegion`).
 * `liveRegion` は文だけの部分に付け, 開閉の状態を持つ部分には付けない (開き閉じのたびに読み直さないため).
 * 開いているかは `stateDescription` で伝える (▲ と ▼ の形だけで伝えないため).
 *
 * @param onRetry 「再読み込み」をタップしたとき
 * @param savedAt 表示している最後に読めた一覧の時刻 (時差付きの ISO 8601). その一覧を表示しないときは null.
 *   時刻が読めなければ「前に読めた一覧です」の文にする
 * @param note 2 行目の 1 文. 無ければ表示しない
 * @param subject 最後に読めたものの呼び方. 学習のタブは [SnapshotSubject.Progress] にし, 1 行目を「…の時点の進捗です。」にする
 */
@Composable
fun OfflineBanner(
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    savedAt: String? = null,
    note: String? = null,
    subject: SnapshotSubject = SnapshotSubject.List,
) {
    // 開いているかは, 画面を回転しても残す
    var open by rememberSaveable { mutableStateOf(false) }
    val onClickLabel = stringResource(if (open) R.string.offline_banner_close else R.string.offline_banner_open)
    val checkLabel = stringResource(R.string.offline_banner_check_label)
    val openState = stringResource(if (open) R.string.stage_detail_opened else R.string.stage_detail_closed)
    val time = savedAt?.let { formatTime(it) }
    val headline = when {
        savedAt == null -> stringResource(R.string.offline_banner)
        subject == SnapshotSubject.Progress && time != null -> stringResource(R.string.offline_banner_snapshot_progress, time)
        subject == SnapshotSubject.Progress -> stringResource(R.string.offline_banner_snapshot_progress_no_time)
        time != null -> stringResource(R.string.offline_banner_snapshot, time)
        else -> stringResource(R.string.offline_banner_snapshot_no_time)
    }
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        ),
    ) {
        Column(modifier = Modifier.padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // 文の部分をタップできる範囲にする. 読み上げでは, この範囲を「確認すること」のボタンとして読む
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clickable(onClickLabel = onClickLabel, role = Role.Button) { open = !open }
                        .semantics {
                            contentDescription = checkLabel
                            stateDescription = openState
                        }
                        .padding(vertical = 8.dp),
                ) {
                    // 文は, ボタンとまとめずに 1 つの読み上げの単位にする (mergeDescendants). liveRegion はこの文だけの単位に付け,
                    // 開閉の状態 (stateDescription) が変わっても 1 行目と 2 行目を読み直さないようにする
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(text = headline, style = MaterialTheme.typography.bodyMedium)
                        if (note != null) Text(text = note, style = MaterialTheme.typography.bodySmall)
                    }
                    // 印は読み上げない (開いているかは stateDescription で伝えるため)
                    Text(
                        text = stringResource(if (open) R.string.stage_detail_mark_open else R.string.stage_detail_mark_closed),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier
                            .padding(start = 8.dp)
                            .clearAndSetSemantics {},
                    )
                }
                // 名前は, 読み上げで出る操作と同じ名前「再読み込み」にする
                TextButton(onClick = onRetry) { Text(stringResource(R.string.common_retry)) }
            }
            if (open) {
                Text(
                    text = stringResource(R.string.offline_banner_check),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(end = 12.dp, bottom = 8.dp),
                )
            }
        }
    }
}

/** Android Studio で見た目を確認するためのプレビュー. アプリには表示されない. */
@Preview(showBackground = true)
@Composable
private fun OfflineBannerPreview() {
    MLMobileTheme {
        OfflineBanner(
            onRetry = {},
            savedAt = "2026-11-30T21:05:00+09:00",
            note = "接続するまで「学習を止める」は使えません。",
        )
    }
}
