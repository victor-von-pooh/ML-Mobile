package io.github.victor_von_pooh.mlmobile.ui.photo

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.data.PhotoHistoryEntry
import io.github.victor_von_pooh.mlmobile.ui.common.formatTime
import java.time.Instant

// 写真の推論の履歴の画面の部品. 保存と上限は data/PhotoHistory.kt, 呼ぶ流れは PhotoViewModel.

/** 履歴 [entry] を残した時刻の文字 (端末の時刻帯の「12/1 09:30」). 読めなければ「-」. */
fun historyTimeText(entry: PhotoHistoryEntry): String =
    formatTime(Instant.ofEpochMilli(entry.savedAtMillis).toString()) ?: "-"

/** 履歴 [entry] で確からしさが最も高い種類を「丸 87.3%」の形にした文字. 種類が無ければ null. */
fun historyTopClassText(entry: PhotoHistoryEntry): String? =
    entry.classes.firstOrNull()?.let { "${it.name} ${percentText(it.probability)}" }

/**
 * 写真の画面の下に出す履歴の区画. 今の問題の履歴を新しい順に並べ, 押すと詳細を開く. 全てを消す操作もここに置く.
 *
 * @param history 今の問題の履歴 (新しい順)
 * @param limit 問題ごとに残す件数の上限 (注意書きに出す)
 * @param loadThumbnail 履歴の縮小画像を読む. 無ければ null
 * @param onDelete 履歴を 1 件消すとき (識別子)
 * @param onClear 今の問題の履歴を全て消すとき
 */
@Composable
fun ColumnScope.PhotoHistorySection(
    history: List<PhotoHistoryEntry>,
    limit: Int,
    loadThumbnail: suspend (String) -> ImageBitmap?,
    onDelete: (String) -> Unit,
    onClear: () -> Unit,
) {
    // 開いている詳細の履歴の識別子. 画面の回転で閉じないよう rememberSaveable に置く
    var openedId by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmingClear by rememberSaveable { mutableStateOf(false) }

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
    if (history.isEmpty()) {
        Text(stringResource(R.string.photo_history_empty))
    } else {
        history.forEach { entry ->
            HistoryRow(entry, loadThumbnail, onClick = { openedId = entry.id })
        }
        TextButton(onClick = { confirmingClear = true }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.photo_history_clear))
        }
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
            text = { Text(stringResource(R.string.photo_history_clear_message, history.size)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmingClear = false
                    onClear()
                }) { Text(stringResource(R.string.photo_history_clear_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmingClear = false }) {
                    Text(stringResource(R.string.photo_history_clear_cancel))
                }
            },
        )
    }
}

/**
 * 履歴 1 件の行. 行の全体が押せ (高さ 48dp 以上), 縮小画像と, 最も高い種類と, 時刻と一式の名前を出す.
 * 読み上げは行の文を 1 つにまとめて読む. 縮小画像は隣の文と同じ内容なので, 一覧では読ませない.
 */
@Composable
private fun HistoryRow(
    entry: PhotoHistoryEntry,
    loadThumbnail: suspend (String) -> ImageBitmap?,
    onClick: () -> Unit,
) {
    val top = historyTopClassText(entry) ?: stringResource(R.string.photo_history_no_result)
    val sub = stringResource(
        R.string.photo_history_row_sub,
        historyTimeText(entry),
        entry.bundleName?.takeUnless { it.isBlank() } ?: "-",
    )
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
            Text(text = top, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                text = sub,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 縮小画像. 読み込み中と読めなかったときは同じ大きさの枠に「-」を出す. [description] が null なら読み上げない飾りにする. */
@Composable
private fun HistoryImage(
    entry: PhotoHistoryEntry,
    loadThumbnail: suspend (String) -> ImageBitmap?,
    description: String?,
    size: Int,
) {
    val image by produceState<ImageBitmap?>(null, entry.id) { value = loadThumbnail(entry.id) }
    val shown = image
    if (shown != null) {
        Image(
            bitmap = shown,
            contentDescription = description,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(size.dp),
        )
    } else {
        Surface(color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.size(size.dp)) {
            Box(contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.photo_history_image_missing), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** 履歴 1 件の詳細. 縮小画像 (読み上げは結果の要約), 時刻, 一式, 確からしさの高い種類, 結論を出し, 閉じる操作と消す操作を置く. */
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
                HistoryImage(entry, loadThumbnail, description = description, size = 256)
                Text(stringResource(R.string.photo_history_time, historyTimeText(entry)))
                Text(stringResource(R.string.photo_history_bundle, entry.bundleName?.takeUnless { it.isBlank() } ?: "-"))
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
        },
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.photo_history_close)) } },
        dismissButton = { TextButton(onClick = onDelete) { Text(stringResource(R.string.photo_history_delete)) } },
    )
}
