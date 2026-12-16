package io.github.victor_von_pooh.mlmobile.tile

import io.github.victor_von_pooh.mlmobile.data.ScreenNames
import android.content.Context
import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.ui.common.formatWithNote
import io.github.victor_von_pooh.mlmobile.ui.common.joinSentences
import io.github.victor_von_pooh.mlmobile.ui.common.resolve
import io.github.victor_von_pooh.mlmobile.widget.WidgetSnapshot
import kotlinx.coroutines.Deferred

/**
 * タイルに実際に表示する文字列. [tileTextOf] で決めた文を, Context で文字列にしたもの.
 *
 * TileService は, システムがバインドするまで `qsTile` が null で, テストで動かせない.
 * そこで, タイルに表示する値はここまでで作り, [TrainingTileService] は受け取った値をタイルに反映するだけにする.
 * 問題名はどこにも入らない (ロック画面からも見えるため).
 *
 * @property label 見出し
 * @property subtitle 2 行目の文 (API の名前は subtitle). 前の状態を表示しているときは「(古い)」が付く
 * @property spoken 読み上げの状態. 失敗の 1 文があれば続く
 * @property active タイルを明るく表示するか
 */
data class TileDisplay(
    val label: String,
    val subtitle: String,
    val spoken: String,
    val active: Boolean,
) {
    /** Android 10 は stateDescription が無いので, 見出しと状態を 1 つの文にまとめたもの. */
    val combinedDescription: String get() = joinSentences(listOf(label, spoken))
}

/** 保存してある状態 [snapshot] から, タイルに表示する文字列を作る. 名前は ML-Studio から受け取った表 [names] から出す. */
fun tileDisplayOf(context: Context, snapshot: WidgetSnapshot?, names: ScreenNames): TileDisplay {
    val text = tileTextOf(snapshot, names)
    val status = text.status.resolve(context)
    val statusSpoken = text.statusSpoken.resolve(context)
    // 読み上げは状態に, 失敗の 1 文を続ける
    val spoken = joinSentences(listOfNotNull(statusSpoken, text.notice?.resolve(context)))
    return TileDisplay(
        label = context.getString(R.string.tile_label),
        // 前の状態を表示しているときは, 見た目でも分かるよう「(古い)」を添える (ウィジェットの小さい表示と同じ)
        subtitle = if (text.notice != null) context.formatWithNote(R.string.widget_compact_stale, status) else status,
        spoken = spoken,
        active = text.active,
    )
}

/**
 * タイルを開いたときの流れ. 保存してある状態をすぐ表示し, 再取得が必要なときだけ再取得して表示を更新する.
 *
 * @param readRemembered 保存してある状態を読む
 * @param reload 再取得する. 実行中の再取得があれば使い回す
 * @param nowMillis 今の時刻 (エポックミリ秒)
 * @param render タイルに表示する
 */
suspend fun refreshTile(
    readRemembered: suspend () -> WidgetSnapshot?,
    reload: () -> Deferred<WidgetSnapshot?>,
    nowMillis: () -> Long,
    render: (WidgetSnapshot?) -> Unit,
) {
    // まず保存してある状態をすぐ表示する (開いた瞬間に古い文や空のタイルを見せないため)
    val remembered = readRemembered()
    render(remembered)
    // 保存してある状態が無い, 5 分より古い, 未接続, のどれかのときだけ 1 回再取得する ([needsTileReload])
    if (needsTileReload(remembered, nowMillis())) render(reload().await())
}
