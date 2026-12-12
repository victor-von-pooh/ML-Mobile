package io.github.victor_von_pooh.mlmobile.ui.photo

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.data.PhotoHistoryEntry
import io.github.victor_von_pooh.mlmobile.ui.common.DangerOutlinedButton
import io.github.victor_von_pooh.mlmobile.ui.common.DangerTextButton
import io.github.victor_von_pooh.mlmobile.ui.common.SelectedChipIcon
import io.github.victor_von_pooh.mlmobile.ui.common.formatTime
import io.github.victor_von_pooh.mlmobile.ui.results.FilterGroupLabel
import io.github.victor_von_pooh.mlmobile.ui.share.ShareButton
import io.github.victor_von_pooh.mlmobile.ui.share.photoShareText
import io.github.victor_von_pooh.mlmobile.ui.share.shareProblemName
import io.github.victor_von_pooh.mlmobile.ui.share.words
import java.time.Instant

private const val PAGE_SIZE = 10

// 写真の推論の履歴の画面のコンポーネント. 保存と上限は data/PhotoHistory.kt, 呼ぶ流れは PhotoViewModel.

/** 履歴 [entry] を残した時刻の文字 (端末のタイムゾーンの「12/1 09:30」). 読めなければ「-」. */
fun historyTimeText(entry: PhotoHistoryEntry): String = millisTimeText(entry.savedAtMillis)

/** 端末の時刻 [millis] (1970 年からのミリ秒) の文字 (端末のタイムゾーンの「12/1 09:30」). 履歴と共有の文で書式をそろえる. 読めなければ「-」. */
fun millisTimeText(millis: Long): String =
    formatTime(Instant.ofEpochMilli(millis).toString()) ?: "-"

/** 履歴 [entry] で確からしさが最も高い種類を「丸 87.3%」の形にした文字. 種類が無ければ null. */
fun historyTopClassText(entry: PhotoHistoryEntry): String? =
    entry.classes.firstOrNull()?.let { "${it.name} ${percentText(it.probability)}" }

/**
 * 写真の画面の下に表示する履歴のセクション. 今の問題の履歴を新しい順に並べ, タップすると詳細を開く. 全てを消す操作もここに置く.
 *
 * @param history 今の問題の履歴 (新しい順)
 * @param limit 問題ごとに残す件数の上限 (注意書きに表示する)
 * @param loadThumbnail 履歴の縮小画像を読む. 無ければ null
 * @param filter 履歴の絞り込み (保持するのは `MainViewModel`. 回転しても残すため)
 * @param onFilterChange 絞り込みを替えるとき
 * @param onDelete 履歴を 1 件消すとき (識別子)
 * @param onClear 今の問題の履歴を全て消すとき. 絞り込みに関わらず, 今の問題の全てを消す
 */
@Composable
fun ColumnScope.PhotoHistorySection(
    history: List<PhotoHistoryEntry>,
    limit: Int,
    loadThumbnail: suspend (String) -> ImageBitmap?,
    onDelete: (String) -> Unit,
    onClear: () -> Unit,
    filter: PhotoHistoryFilter = PhotoHistoryFilter(),
    onFilterChange: (PhotoHistoryFilter) -> Unit = {},
) {
    // 開いている詳細の履歴の識別子. 画面の回転で閉じないよう rememberSaveable に置く
    var openedId by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmingClear by rememberSaveable { mutableStateOf(false) }
    var shown by rememberSaveable { mutableIntStateOf(PAGE_SIZE) }

    Text(
        text = stringResource(R.string.photo_history_heading),
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.semantics { heading() },
    )
    Text(
        text = stringResource(R.string.photo_history_note, limit),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    // 絞り込みを替える入り口はここ 1 か所. 替えたら先頭の 10 件から表示し直す (利用者の操作, 自動で外すとき, 全て消すときの全てで同じ)
    val changeFilter: (PhotoHistoryFilter) -> Unit = {
        shown = PAGE_SIZE
        onFilterChange(it)
    }
    // 履歴が空でなくなった後に空になったか. 回転の直後は履歴を読み込むまで一覧が空なので, 空になっただけでは外さない
    var hadHistory by remember { mutableStateOf(false) }
    LaunchedEffect(history, filter) {
        if (history.isNotEmpty()) {
            hadHistory = true
            // 履歴を消して無くなったパッケージと種類は外す
            val pruned = filter.pruned(history)
            if (pruned != filter) changeFilter(pruned)
        } else if (hadHistory) {
            // 1 件ずつ消して空になったときと, 接続先の切り替えで消えたときに, 古い絞り込みを残さない
            hadHistory = false
            if (filter.isActive) changeFilter(PhotoHistoryFilter())
        }
    }
    val effective = filter.pruned(history)
    val matched = filterHistory(history, effective)
    if (history.isEmpty()) {
        Text(stringResource(R.string.photo_history_empty))
    } else {
        PhotoHistoryFilterBar(history, matched.size, effective, changeFilter)
        // 最初は新しい 10 件だけ表示し, 続きは「もっと見る」で表示する (縮小画像を一度に大量に読まないため).
        // 「もっと見る」は絞り込んだ後の一覧に効く
        matched.take(shown).forEach { entry ->
            HistoryRow(entry, loadThumbnail, onClick = { openedId = entry.id })
        }
        if (matched.size > shown) {
            TextButton(onClick = { shown += PAGE_SIZE }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.photo_history_more, matched.size - shown))
            }
        }
        // 全て消すのは取り消せないので, 赤の枠のボタンにする
        DangerOutlinedButton(
            text = stringResource(R.string.photo_history_clear),
            onClick = { confirmingClear = true },
            modifier = Modifier.fillMaxWidth(),
        )
    }

    // 消した履歴を開いていたら, 詳細は自然に閉じる (一覧に無いので null になる)
    val opened = history.firstOrNull { it.id == openedId }
    if (opened != null) {
        HistoryDetailDialog(
            entry = opened,
            loadThumbnail = loadThumbnail,
            onClose = { openedId = null },
            onDelete = {
                openedId = null
                onDelete(opened.id)
            },
        )
    }
    if (confirmingClear) {
        AlertDialog(
            onDismissRequest = { confirmingClear = false },
            title = { Text(stringResource(R.string.photo_history_clear_title)) },
            // 絞り込んでいても全てを消す. ダイアログの文で, 表示中の件数だけでないと分かるようにする
            text = {
                val message = if (effective.isActive) R.string.photo_history_clear_message_filtered else R.string.photo_history_clear_message
                Text(stringResource(message, history.size))
            },
            confirmButton = {
                DangerTextButton(
                    text = stringResource(R.string.photo_history_clear_confirm),
                    onClick = {
                        confirmingClear = false
                        // 全て消したら, 履歴の無い絞り込みを残さない
                        changeFilter(PhotoHistoryFilter())
                        onClear()
                    },
                )
            },
            dismissButton = {
                TextButton(onClick = { confirmingClear = false }) {
                    Text(stringResource(R.string.common_dismiss))
                }
            },
        )
    }
}

/**
 * 履歴 1 件の行. 行の全体をタップでき (高さ 48dp 以上), 縮小画像, 最も確からしい種類, 時刻, パッケージの名前を表示する.
 * 読み上げは行の文を 1 つにまとめて読む. 縮小画像は隣の文と同じ内容なので, 一覧では読ませない.
 */
@Composable
private fun HistoryRow(
    entry: PhotoHistoryEntry,
    loadThumbnail: suspend (String) -> ImageBitmap?,
    onClick: () -> Unit,
) {
    // 赤の判定の履歴は種類が無いので, 「結論はまだ出していません」を題にする
    val top = historyTopClassText(entry)
        ?: if (entry.heldVerdict != null) stringResource(R.string.results_held_title) else stringResource(R.string.photo_history_no_result)
    val bundleName = entry.bundleName?.takeUnless { it.isBlank() }
    val none = stringResource(R.string.value_none_spoken)
    val time = historyTimeText(entry)
    val sub = stringResource(R.string.photo_history_row_sub, time, bundleName ?: "-")
    // 時刻やパッケージの名前が無いときの「-」は, 読み上げでは「なし」と読む
    val spokenSub = stringResource(R.string.photo_history_row_sub, if (time == "-") none else time, bundleName ?: none)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = stringResource(R.string.photo_history_open), role = Role.Button, onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(vertical = 4.dp),
    ) {
        HistoryImage(entry, loadThumbnail, description = null, size = 56)
        Column(modifier = Modifier.weight(1f)) {
            Text(text = top, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                text = sub,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { contentDescription = spokenSub },
            )
            // 赤の判定のときは, 一括の行と同じく判定の見出しを副題の次の行に表示する
            entry.heldVerdict?.reason?.let {
                Text(text = it, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/**
 * 縮小画像. 一覧 ([detail] が偽) は [size] dp の正方形に切り抜いて表示する. 詳細は切らずに全体を表示し,
 * 幅は画面に合わせ, 高さは 256dp まで. 読み込み中と読めなかったときは枠を表示する.
 * 一覧の枠の「-」は読み上げない. 詳細の枠は読めなかったことを文で伝える. [description] が null なら読み上げない装飾にする.
 */
@Composable
private fun HistoryImage(
    entry: PhotoHistoryEntry,
    loadThumbnail: suspend (String) -> ImageBitmap?,
    description: String?,
    size: Int,
    detail: Boolean = false,
) {
    val image by produceState<ImageBitmap?>(null, entry.id) { value = loadThumbnail(entry.id) }
    val shown = image
    if (shown != null) {
        Image(
            bitmap = shown,
            contentDescription = description,
            contentScale = if (detail) ContentScale.Fit else ContentScale.Crop,
            modifier = if (detail) Modifier.fillMaxWidth().heightIn(max = 256.dp) else Modifier.size(size.dp),
        )
    } else if (detail) {
        Surface(color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth().heightIn(min = 96.dp)) {
            Box(contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.photo_history_image_unreadable), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    } else {
        Surface(color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.size(size.dp).clearAndSetSemantics {}) {
            Box(contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.photo_history_image_missing), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** 履歴 1 件の詳細. 縮小画像 (読み上げは結果の要約), 時刻, パッケージ, 確からしさの高い種類, 結論を表示し, 閉じる操作と消す操作を置く. */
@Composable
private fun HistoryDetailDialog(
    entry: PhotoHistoryEntry,
    loadThumbnail: suspend (String) -> ImageBitmap?,
    onClose: () -> Unit,
    onDelete: () -> Unit,
) {
    val top = historyTopClassText(entry)
    val description = if (top != null) {
        stringResource(R.string.photo_history_image_description, top)
    } else {
        stringResource(R.string.photo_history_image_description_plain)
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = {
            Text(
                text = stringResource(R.string.photo_history_detail_title),
                modifier = Modifier.semantics { heading() },
            )
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                HistoryImage(entry, loadThumbnail, description = description, size = 256, detail = true)
                val time = historyTimeText(entry)
                val spokenTime = stringResource(R.string.photo_history_time, if (time == "-") stringResource(R.string.value_none_spoken) else time)
                Text(
                    text = stringResource(R.string.photo_history_time, time),
                    modifier = Modifier.semantics { contentDescription = spokenTime },
                )
                val bundleName = entry.bundleName?.takeUnless { it.isBlank() }
                val spokenBundle = stringResource(R.string.photo_history_bundle, bundleName ?: stringResource(R.string.value_none_spoken))
                Text(
                    text = stringResource(R.string.photo_history_bundle, bundleName ?: "-"),
                    modifier = Modifier.semantics { contentDescription = spokenBundle },
                )
                val held = entry.heldVerdict
                if (held != null) {
                    HeldVerdictLines(held)
                } else {
                    if (entry.classes.isNotEmpty()) {
                        Text(
                            text = stringResource(R.string.photo_result_classes),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        entry.classes.forEach { ClassRow(it) }
                    }
                    val conclusion = entry.conclusion?.takeUnless { it.isBlank() }
                    if (conclusion != null) {
                        ConclusionLines(conclusion)
                    }
                }
                val context = LocalContext.current
                ShareButton(
                    bundleName = entry.bundleName,
                    textProvider = {
                        photoShareText(
                            words = context.words(),
                            bundleName = entry.bundleName,
                            problemName = shareProblemName(entry.problemName, entry.problemId),
                            time = historyTimeText(entry).takeUnless { it == "-" },
                            classes = entry.classes,
                            conclusion = entry.conclusion,
                            heldVerdict = held,
                        )
                    },
                )
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.photo_history_close)) } },
        // 消す操作は赤い文字にして, 閉じる操作と見分ける
        dismissButton = { DangerTextButton(text = stringResource(R.string.photo_history_delete), onClick = onDelete) },
    )
}

/**
 * 履歴の一覧の上に置く絞り込み. パッケージのチップと, 最も確からしい種類のチップを並べる.
 * 結果のタブの絞り込み ([io.github.victor_von_pooh.mlmobile.ui.results.ResultsFilterBar]) と同じコンポーネントと決まりにそろえる.
 * 選んでいないチップは「全て」の意味 (何も選ばなければ絞り込まない). チップの組は, 選べる項目が 2 つ以上あるとき (か, 選んでいるとき) だけ表示する.
 * 件数の文は常にあるコンテナ (liveRegion) の中に表示し, 0 件のときは案内と「絞り込みを外す」を表示する.
 *
 * @param history 絞り込む前の履歴
 * @param shownCount 絞り込みの条件に合う履歴の数
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PhotoHistoryFilterBar(
    history: List<PhotoHistoryEntry>,
    shownCount: Int,
    filter: PhotoHistoryFilter,
    onFilterChange: (PhotoHistoryFilter) -> Unit,
) {
    val bundles = historyBundleOptions(history)
    val classes = historyClassOptions(history)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (bundles.size >= 2 || filter.bundleIds.isNotEmpty()) {
            FilterGroupLabel(R.string.photo_history_filter_bundle_group)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                bundles.forEach { bundle ->
                    FilterChip(
                        selected = bundle.id in filter.bundleIds,
                        onClick = { onFilterChange(filter.toggleBundle(bundle.id)) },
                        label = { Text(bundle.name ?: stringResource(R.string.photo_history_filter_bundle_unnamed)) },
                        leadingIcon = if (bundle.id in filter.bundleIds) { { SelectedChipIcon() } } else null,
                    )
                }
            }
        }
        if (classes.size >= 2 || filter.classNames.isNotEmpty()) {
            FilterGroupLabel(R.string.photo_history_filter_class_group)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                classes.forEach { name ->
                    FilterChip(
                        selected = name in filter.classNames,
                        onClick = { onFilterChange(filter.toggleClass(name)) },
                        label = { Text(name) },
                        leadingIcon = if (name in filter.classNames) { { SelectedChipIcon() } } else null,
                    )
                }
            }
        }
        // 件数の変化を読み上げで伝えるコンテナ. 絞り込んでいないときは中身が空. 文だけを 1 まとまりで読ませる
        Column(modifier = Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
            if (filter.isActive) {
                Text(
                    text = if (shownCount == 0) {
                        stringResource(R.string.photo_history_filter_no_match)
                    } else {
                        stringResource(R.string.photo_history_filter_count, shownCount, history.size)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        if (filter.isActive && shownCount == 0) {
            OutlinedButton(onClick = { onFilterChange(PhotoHistoryFilter()) }) {
                Text(stringResource(R.string.photo_history_filter_clear))
            }
        }
    }
}
