package io.github.victor_von_pooh.mlmobile.ui.photo

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.data.PhotoPrediction
import io.github.victor_von_pooh.mlmobile.data.needsConnect
import androidx.compose.material3.CircularProgressIndicator
import io.github.victor_von_pooh.mlmobile.ui.common.Message
import io.github.victor_von_pooh.mlmobile.ui.common.joinSentences
import io.github.victor_von_pooh.mlmobile.ui.share.ShareButton
import io.github.victor_von_pooh.mlmobile.ui.share.photoShareText
import io.github.victor_von_pooh.mlmobile.ui.share.shareProblemName
import io.github.victor_von_pooh.mlmobile.ui.share.words
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// ギャラリーで複数枚を選んでまとめて推論したときの画面のコンポーネント. 送る流れは PhotoViewModel.submitBatch.

/** まとめて送る状態を伝える 1 行の文. 読み上げで伝える領域 (liveRegion) の中に置くので, 1 枚ごとに変わる短い文だけにする. */
@Composable
internal fun BatchSummary(batch: PhotoBatch) {
    val stopped = batch.stoppedBy
    val head = when {
        batch.running && batch.waitingRetry -> stringResource(R.string.photo_batch_retrying, batch.total, batch.currentNumber)
        batch.running -> stringResource(R.string.photo_batch_progress, batch.total, batch.currentNumber)
        // 止めた理由も読み上げで伝える (画面の色や一覧は読み上げられないため)
        stopped != null -> stringResource(
            R.string.photo_batch_stopped, messageText(batchStopReason(stopped)), batch.total, batch.doneCount,
        )
        batch.cancelled -> stringResource(R.string.photo_batch_cancelled, batch.total, batch.doneCount)
        else -> stringResource(R.string.photo_batch_finished, batch.total, batch.doneCount)
    }
    val failed = batch.failedCount
    val text = if (!batch.running && failed > 0) joinSentences(listOf(head, stringResource(R.string.photo_batch_failed_count, failed))) else head
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (batch.running) {
            CircularProgressIndicator(modifier = Modifier.size(24.dp))
        }
        Text(text)
    }
}

/**
 * まとめて送った写真ごとの結果の一覧と, やめる操作, 止めた理由. タップできる行は結果が出た写真で, タップすると 1 枚の結果の詳細を開く.
 *
 * @param problemName 選んだ問題の名前 (共有の文に入れる)
 * @param problemId 選んだ問題の識別子 (共有の文に識別子を入れないための比べ用)
 */
@Composable
internal fun BatchResults(
    batch: PhotoBatch,
    problemName: String,
    problemId: String?,
    onCancel: () -> Unit,
    onOpenConnect: () -> Unit,
) {
    // 開いている詳細の写真の番号. 画面の回転で閉じないよう rememberSaveable に置く
    var openedNumber by rememberSaveable { mutableStateOf<Int?>(null) }

    if (batch.running) {
        OutlinedButton(onClick = onCancel, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text(stringResource(R.string.photo_batch_cancel))
        }
    }
    // 止めた理由の文は進捗の 1 行と, 止めた写真の行に表示される. 接続の見直しが必要なときだけ, 接続の画面を開くボタンを追加する
    // (理由の文をもう一度表示しないため, カードでなくボタンだけ)
    if (batch.stoppedBy?.needsConnect == true) {
        TextButton(onClick = onOpenConnect, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text(stringResource(R.string.common_open_connect))
        }
    }
    if (!batch.running && batch.remaining > 0) {
        Text(
            text = stringResource(R.string.photo_batch_remaining, batch.items.size + 1),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (batch.items.isNotEmpty() || (!batch.running && batch.remaining > 0)) {
        Text(
            text = stringResource(R.string.photo_batch_results_heading),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() },
        )
        batch.items.forEach { item ->
            BatchRow(item, onClick = { openedNumber = item.number })
        }
        // 送っていない写真も番号つきで並べる (選び直すときの手がかりにするため)
        if (!batch.running) {
            for (number in batch.items.size + 1..batch.total) UnsentRow(number)
        }
    }

    val opened = batch.items.firstOrNull { it.number == openedNumber }
    val outcome = opened?.outcome
    if (opened != null && outcome is BatchOutcome.Done) {
        BatchDetailDialog(opened, outcome, problemName, problemId, onClose = { openedNumber = null })
    }
}

/** 送っていない写真の行. */
@Composable
private fun UnsentRow(number: Int) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(vertical = 4.dp).semantics(mergeDescendants = true) {},
    ) {
        Text(
            text = stringResource(R.string.photo_batch_row_unsent, number),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** 縮小画像の中身 [bytes] を画像にする. 読み込み中と読めなかったときは null. 復号は重いのでメインスレッドから外す. */
@Composable
private fun rememberThumbnail(bytes: ByteArray?): ImageBitmap? {
    val image by produceState<ImageBitmap?>(null, bytes) {
        value = bytes?.let {
            withContext(Dispatchers.Default) { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }
        }
    }
    return image
}

/** 結果が出た写真の行の題. 「1 枚目: 丸 87.3%」. 種類が無ければ結果なしの文. */
@Composable
private fun doneTitle(number: Int, prediction: PhotoPrediction): String {
    // 赤の判定のときは種類が無いので, 「結論はまだ出していません」を題にする
    val top = prediction.classes.firstOrNull()?.let { "${it.name} ${percentText(it.probability)}" }
        ?: if (prediction.heldVerdict != null) stringResource(R.string.results_held_title) else stringResource(R.string.photo_history_no_result)
    return stringResource(R.string.photo_batch_row_title, number, top)
}

@Composable
private fun messageText(message: Message): String = stringResource(message.id, *message.args.toTypedArray())

/**
 * 写真 1 枚の行. 結果が出た写真は行の全体をタップでき (高さ 56dp 以上), 縮小画像, 最も確からしい種類と百分率, 結論を表示する.
 * 失敗した写真はタップできず, 理由の文を表示する. 読み上げは行の文を 1 つにまとめて読み, 縮小画像は読ませない.
 */
@Composable
private fun BatchRow(item: BatchItem, onClick: () -> Unit) {
    val outcome = item.outcome
    val title: String
    val sub: String?
    when (outcome) {
        is BatchOutcome.Done -> {
            title = doneTitle(item.number, outcome.prediction)
            sub = outcome.prediction.heldVerdict?.reason ?: outcome.prediction.conclusion?.takeUnless { it.isBlank() }
        }
        is BatchOutcome.Rejected -> {
            title = stringResource(R.string.photo_batch_row_failed, item.number)
            sub = messageText(prepareFailureMessage(outcome.failure))
        }
        is BatchOutcome.Failed -> {
            title = stringResource(R.string.photo_batch_row_failed, item.number)
            sub = messageText(batchProblemMessage(outcome.problem))
        }
    }
    val clickable = outcome is BatchOutcome.Done
    val base = Modifier.fillMaxWidth()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = (
            if (clickable) {
                base.clickable(onClickLabel = stringResource(R.string.photo_batch_open, item.number), role = Role.Button, onClick = onClick)
            } else {
                // 失敗の行も, 題と理由を 1 つにまとめて読む
                base.semantics(mergeDescendants = true) {}
            }
            ).heightIn(min = 56.dp).padding(vertical = 4.dp),
    ) {
        BatchThumb(item.thumbnail, description = null, size = 56)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                color = if (outcome is BatchOutcome.Done) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
            )
            if (sub != null) {
                Text(
                    text = sub,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    // 失敗の理由は文が長いので切らずに全て表示する
                    maxLines = if (outcome is BatchOutcome.Done) 2 else Int.MAX_VALUE,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * 縮小画像. [size] dp の正方形に切り抜いて表示する. [description] が null なら読み上げない装飾にする.
 * 読み込み中と作れなかった写真は「-」の枠を表示する (枠は読み上げない).
 */
@Composable
private fun BatchThumb(bytes: ByteArray?, description: String?, size: Int, detail: Boolean = false) {
    val image = rememberThumbnail(bytes)
    if (image != null) {
        Image(
            bitmap = image,
            contentDescription = description,
            contentScale = if (detail) ContentScale.Fit else ContentScale.Crop,
            modifier = if (detail) Modifier.fillMaxWidth().heightIn(max = 256.dp) else Modifier.size(size.dp),
        )
    } else {
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = (if (detail) Modifier.fillMaxWidth().heightIn(min = 96.dp) else Modifier.size(size.dp)).clearAndSetSemantics {},
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.photo_history_image_missing), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** 結果が出た写真 1 枚の詳細. 縮小画像 (読み上げは結果の要約), 確からしさの高い種類, 結論, 共有を表示する. */
@Composable
private fun BatchDetailDialog(
    item: BatchItem,
    outcome: BatchOutcome.Done,
    problemName: String,
    problemId: String?,
    onClose: () -> Unit,
) {
    val prediction = outcome.prediction
    val top = prediction.classes.firstOrNull()?.let { "${it.name} ${percentText(it.probability)}" }
    val description = if (top != null) {
        stringResource(R.string.photo_history_image_description, top)
    } else {
        stringResource(R.string.photo_history_image_description_plain)
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = {
            Text(
                text = stringResource(R.string.photo_batch_detail_title, item.number),
                modifier = Modifier.semantics { heading() },
            )
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                BatchThumb(item.thumbnail, description = description, size = 256, detail = true)
                outcome.finishedAtMillis?.let { millis ->
                    val time = millisTimeText(millis)
                    val spokenTime = stringResource(R.string.photo_history_time, if (time == "-") stringResource(R.string.value_none_spoken) else time)
                    Text(
                        text = stringResource(R.string.photo_history_time, time),
                        modifier = Modifier.semantics { contentDescription = spokenTime },
                    )
                }
                val held = prediction.heldVerdict
                if (held != null) {
                    HeldVerdictLines(held)
                } else {
                    if (prediction.classes.isNotEmpty()) {
                        Text(
                            text = stringResource(R.string.photo_result_classes),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        prediction.classes.forEach { ClassRow(it) }
                    }
                    prediction.conclusion?.takeUnless { it.isBlank() }?.let { ConclusionLines(it) }
                }
                val context = LocalContext.current
                ShareButton(
                    bundleName = prediction.bundle,
                    textProvider = {
                        photoShareText(
                            words = context.words(),
                            bundleName = prediction.bundle,
                            problemName = shareProblemName(problemName, problemId),
                            time = outcome.finishedAtMillis?.let { millisTimeText(it) },
                            classes = prediction.classes,
                            conclusion = prediction.conclusion,
                            heldVerdict = held,
                        )
                    },
                )
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.photo_history_close)) } },
    )
}
