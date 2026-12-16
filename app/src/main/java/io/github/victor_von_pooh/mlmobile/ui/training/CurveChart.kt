package io.github.victor_von_pooh.mlmobile.ui.training

import io.github.victor_von_pooh.mlmobile.ui.common.LocalScreenNames
import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.data.Curve
import io.github.victor_von_pooh.mlmobile.data.CurveSeries
import io.github.victor_von_pooh.mlmobile.ui.common.LocalOnceHints
import io.github.victor_von_pooh.mlmobile.ui.common.OnceHints
import io.github.victor_von_pooh.mlmobile.ui.common.SelectedChipIcon
import io.github.victor_von_pooh.mlmobile.ui.common.joinSentences
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme
import java.io.IOException
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch

/**
 * loss の曲線のグラフ. Compose の `Canvas` で自分で描く (ライブラリを追加しない理由は docs/DESIGN.md).
 *
 * 見え方 ([CurveView]) は呼ぶ側が持つ. 画面を回して曲線の置き場所が変わっても見え方が消えないようにするため.
 *
 * - 系列ごとに色と線の形 (実線, 破線, 点線) を変える. 系列のボタン (`FilterChip`) が凡例を兼ね, タップすると表示と非表示を切り替える.
 *   ボタンは曲線の上に置く. 最後の 1 つは隠せない. 表示中のボタンは塗りとチェックの印, 隠したボタンは枠だけにする (色だけに頼らないため)
 * - ピンチ操作で横 (エポック) を拡大・縮小し, 横にドラッグすると動かし, ダブルタップで全体に戻る. 縦は見えている範囲の値に合わせる.
 *   同じ操作をボタンでもできる (TalkBack の操作をジェスチャーだけにしないため)
 * - 指を置くか長押しすると, 一番近いエポックの値を表示する. TalkBack では曲線の操作から前後のエポックの値を読める
 * - 絵は読み上げでは見えないので, 表示中の系列ごとの最新の値と最初の値を文にして絵の説明 (`contentDescription`) に入れる
 * - 操作の説明は, 初めてのときだけ曲線の下に出す ([LocalOnceHints]. 渡されていなければ毎回出す)
 *
 * 点が 1 つも無い系列は描かない. 全ての系列に点が無ければ「曲線はまだありません」を表示する.
 *
 * @param curve ML-Studio から読んだ曲線
 * @param view 曲線の見え方
 * @param onViewChange 見え方を変えるとき. 今の見え方を受け取って新しい見え方を返す関数を渡す (操作が続けて来ても, 後の操作が前の結果を上書きしないため)
 * @param totalEpochs 学習全体のエポックの数 (読み上げで「エポック 12 / 20」と伝えるため). 分からなければ null
 * @param compare 重ねて比べる別のジョブの曲線. 比べる曲線が無ければ [curve] だけを描く
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CurveChart(
    curve: Curve,
    view: CurveView,
    onViewChange: ((CurveView) -> CurveView) -> Unit,
    modifier: Modifier = Modifier,
    totalEpochs: Double? = null,
    compare: CurveCompare? = null,
) {
    val resources = LocalContext.current.resources
    val screenNames = LocalScreenNames.current
    // 比べているときは, 系列の名前にジョブの名前を付けて 2 つのジョブの系列を 1 つの並びにする
    val styled = remember(curve, compare, resources, screenNames) {
        overlayLines(
            curve,
            compare,
            named = { job, name -> resources.getString(R.string.curve_compare_series, job, name) },
            label = { curveSeriesLabel(screenNames, it) },
        )
    }
    val drawn = remember(styled) { styled.map { it.series } }
    // 画面に表示する名前. 系列を区別する名前 (隠す状態を保存する名前) とは別に持つ
    val labels = remember(styled) { styled.associate { it.series.name to it.label } }
    val styles = remember(styled) { styled.associate { it.series.name to LineStyle(it.color, it.dash) } }
    val otherNames = remember(styled) { styled.filter { it.other }.map { it.series.name }.toSet() }
    if (drawn.isEmpty()) {
        Text(stringResource(R.string.curve_empty), modifier = modifier)
        return
    }

    val names = remember(drawn) { drawn.map { it.name } }
    // 再読み込みで全ての系列が隠れた状態になったときは, 絵と同じく全てを表示する
    val current = view.normalized(names)
    val shown = remember(drawn, current.hidden) { visibleSeries(drawn, current.hidden) }
    val full = remember(drawn) { fullEpochRange(drawn) }
    val window = current.effectiveWindow(full)
    val selected = current.selectedIn(window)
    val zoomedIn = current.window != null
    val zoomable = remember(full) { canZoom(full) }
    // 色と線の形は全体の中の番号で決める (隠しても他の系列の見た目が変わらないように)
    val colors = listOf(
        MaterialTheme.colorScheme.primary,
        MaterialTheme.colorScheme.tertiary,
        MaterialTheme.colorScheme.secondary,
    )
    val windowText = stringResource(R.string.curve_window, formatEpoch(window.first), formatEpoch(window.second))
    // 系列の要約は点が変わったときだけ作り直す (描き直しのたびに文を作らないため)
    val summary = remember(shown, totalEpochs, resources, labels) {
        shown.mapNotNull { series ->
            // 学習全体のエポックの数が分かるのは選んだジョブだけ. 比べる相手の系列には付けない
            curveSeriesMessage(series, totalEpochs.takeIf { series.name !in otherNames }, labels.getValue(series.name))?.let { resources.getString(it.id, *it.args.toTypedArray()) }
        }
    }
    val intro = stringResource(R.string.curve_description)
    // 比べているときは, どちらが選んだ学習でどちらが比べる学習かを伝える
    val compareIntro = compare?.let { stringResource(R.string.curve_compare_description, it.label, it.otherLabel) }
    val description = remember(intro, compareIntro, windowText, zoomedIn, summary) {
        joinSentences(listOfNotNull(intro, compareIntro, windowText.takeIf { zoomedIn }) + summary)
    }
    val previousLabel = stringResource(R.string.curve_read_previous)
    val nextLabel = stringResource(R.string.curve_read_next)
    val firstNotice = stringResource(R.string.curve_first_epoch)
    val lastNotice = stringResource(R.string.curve_last_epoch)
    val exclusionLimitPx = with(LocalDensity.current) { GESTURE_EXCLUSION_MAX_HEIGHT.toPx() }
    var edge by remember { mutableStateOf<EdgeEvent?>(null) }
    var edgeNotice by remember { mutableStateOf("") }
    val hint = rememberCurveHint()
    // 変える見え方は, 呼ぶ時点の最新の値から計算する. 再読み込みで系列が替わったときのため, 先に normalized を適用する.
    // 見え方を変えるのはユーザーの操作だけなので, 操作の説明を見たことも記録する
    fun update(change: (CurveView) -> CurveView) {
        hint.operated()
        onViewChange { change(it.normalized(names)) }
    }
    fun moveSelection(step: Int) {
        // 端かどうかは, 動かす時点の最新の見え方で決める (読み上げるアナウンスが実際の動きとずれないように).
        // 親は変更の関数を操作 1 回につき 1 度だけ呼ぶので, アナウンスもその中で 1 度だけ表示される
        update {
            val now = it.selectedIn(window)
            if (isAtEdge(shown, window, now, step)) {
                edge = EdgeEvent(now, if (step < 0) firstNotice else lastNotice)
            }
            it.copy(selected = adjacentEpoch(shown, window, now, step))
        }
    }
    // 端のアナウンスは, 曲線とは別の見えない liveRegion のノードに入れる.
    // 同じ文が続けて入ると, 変化として読まれないことがある.
    // そのため出来事が来るたびに, いったん空にして EDGE_NOTICE_GAP_MS だけ待ってから入れる.
    // 待つのは, Compose が意味の変化を約 100ms ごとにまとめて比べ, 短い間の「文, 空, 文」を変化なしと見なすため.
    // 選んだエポックが替わったとき (端から離れたとき) は空にする.
    // 端から動けるようになったとき (isAtEdge が false になったとき) も空にするため, isAtEdge を key に含める.
    val atEdge = isAtEdge(shown, window, selected, -1) || isAtEdge(shown, window, selected, 1)
    LaunchedEffect(edge, selected, atEdge) {
        edgeNotice = ""
        val event = edge
        if (event != null && event.epoch == selected && atEdge) {
            delay(EDGE_NOTICE_GAP_MS)
            edgeNotice = event.text
        } else {
            // 離れた後に同じエポックへ戻っても, 古い出来事を再読み込みしない
            edge = null
        }
    }

    val readoutBelow = labelScale() > READOUT_OVERLAY_MAX_FONT_SCALE
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // 系列のボタン. 凡例 (線の見本と名前) を兼ね, タップすると表示と非表示を切り替える.
        // 曲線の上に置く. どの線が何かを, 曲線を見る前に読めるようにするため
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            val shownCount = names.count { it !in current.hidden }
            drawn.forEach { series ->
                val style = styles.getValue(series.name)
                val isShown = series.name !in current.hidden
                SeriesButton(
                    name = labels.getValue(series.name),
                    color = colors[style.color % colors.size],
                    index = style.dash,
                    shown = isShown,
                    // 最後の 1 つはタップできない (何も無い絵では何を見ているのか分からないため)
                    last = isShown && shownCount == 1,
                    onClick = { update { it.toggled(series.name, names) } },
                )
            }
        }
        Box {
            LineChart(
                series = shown,
                styles = styles,
                colors = colors,
                window = window,
                selected = selected,
                onZoom = { factor, focus -> update { it.zoomed(factor, focus, full) } },
                onPan = { delta -> update { it.panned(delta, full) } },
                onReset = { update { it.reset() } },
                onSelect = { epoch ->
                    // 同じエポックをもう一度置くと閉じる. 比べるのは最新の見え方の値
                    update {
                        val nearest = nearestEpoch(shown, epoch, window)
                        it.copy(selected = if (nearest == it.selectedIn(window)) null else nearest)
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(chartHeightFor(labelScale()))
                    // 横向きの右の列では, 右の縁から始めた横のドラッグが「戻る」の操作と取り違えられないようにする.
                    // システムが除外できるのは 1 つの縁につき縦 200dp までなので, 高さの真ん中の 200dp だけにする
                    .systemGestureExclusion { coordinates ->
                        val limit = exclusionLimitPx
                        val height = minOf(coordinates.size.height.toFloat(), limit)
                        val top = (coordinates.size.height - height) / 2f
                        Rect(0f, top, coordinates.size.width.toFloat(), top + height)
                    }
                    // semantics で絵に読み上げの説明と, TalkBack のための操作を付ける
                    .semantics {
                        contentDescription = description
                        customActions = listOf(
                            CustomAccessibilityAction(previousLabel) {
                                moveSelection(-1)
                                true
                            },
                            CustomAccessibilityAction(nextLabel) {
                                moveSelection(1)
                                true
                            },
                        )
                    },
            )
            Spacer(
                Modifier.size(1.dp).testTag(EDGE_NOTICE_TAG).semantics {
                    liveRegion = LiveRegionMode.Polite
                    // 空のときは contentDescription を付けない (何も読まないフォーカス位置にならないように)
                    if (edgeNotice.isNotEmpty()) contentDescription = edgeNotice
                },
            )
            // 文字が大きいときは曲線に重ねず, 曲線の下に表示する (曲線の高さに収まらず切れるため)
            if (!readoutBelow) {
                selected?.let { epoch ->
                    ValueReadout(
                        epoch = epoch,
                        values = valuesAt(shown, epoch, labels),
                        onClose = { update { it.copy(selected = null) } },
                        modifier = Modifier.align(Alignment.TopEnd).padding(top = 8.dp, end = 8.dp),
                    )
                }
            }
        }
        if (readoutBelow) {
            selected?.let { epoch ->
                ValueReadout(
                    epoch = epoch,
                    values = valuesAt(shown, epoch, labels),
                    onClose = { update { it.copy(selected = null) } },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        if (zoomable) {
            // 見ている範囲の文. 全体を見ているときも表示し, ボタンの位置が動かないようにする
            Text(
                text = windowText,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
            ZoomButtons(
                zoomedIn = zoomedIn,
                canZoomIn = current.canZoomIn(full),
                onZoomIn = { update { it.zoomed(2.0, (window.first + window.second) / 2, full) } },
                onZoomOut = { update { it.zoomed(0.5, (window.first + window.second) / 2, full) } },
                onReset = { update { it.reset() } },
                onPanLeft = { update { it.panned(-(window.second - window.first) / 2, full) } },
                onPanRight = { update { it.panned((window.second - window.first) / 2, full) } },
            )
            if (hint.shown) {
                Text(
                    text = stringResource(if (hint.talkback) R.string.curve_hint_talkback else R.string.curve_hint_touch),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * 端でそれ以上動けなかった出来事. データクラスにせず参照で比べるので, 同じ端に続けて着いても別の出来事になり,
 * `LaunchedEffect` が毎回やり直される. データクラスにすると, 値が同じ出来事が変化なしと見なされて読み上げられなくなる.
 */
private class EdgeEvent(val epoch: Double?, val text: String)

/** 端のアナウンスを入れる見えない liveRegion のノードの testTag. */
internal const val EDGE_NOTICE_TAG = "curve_edge_notice"

/** 端のアナウンスを空にしてから入れ直すまでの待ち (ミリ秒). Compose が意味の変化をまとめて比べる間隔 (約 100ms) より長くする. */
internal const val EDGE_NOTICE_GAP_MS = 150L

/** 見え方を自分で保持するオーバーロード. 呼ぶ側で見え方を持たなくてよいとき (画面のテストなど) に使う. 回転では残る. */
@Composable
fun CurveChart(curve: Curve, modifier: Modifier = Modifier, totalEpochs: Double? = null, compare: CurveCompare? = null) {
    var view by rememberSaveable(stateSaver = CurveView.Saver) { mutableStateOf(CurveView()) }
    CurveChart(curve, view = view, onViewChange = { change -> view = change(view) }, modifier = modifier, totalEpochs = totalEpochs, compare = compare)
}

/**
 * 曲線の操作の説明を出すかと, 見たことの記録.
 *
 * @property talkback TalkBack のように触れた所を読み上げる補助機能が使われているか (説明の文を替える)
 * @property shown 説明を出すか
 * @property operated ユーザーが曲線を操作したときに呼ぶ. 出している説明を見たことにする
 */
private class CurveHint(val talkback: Boolean, val shown: Boolean, val operated: () -> Unit)

/**
 * 曲線の操作の説明を, 初めてのときだけ出す. [LocalOnceHints] が無ければ毎回出す.
 *
 * 出すかは, 記録を読めた最初の値で決め, 曲線を開いている間は変えない (操作した途端に説明が消えて, 下の部品が動かないようにするため).
 * 記録を読めるまでは出さない (一瞬だけ出て消えないように).
 */
@Composable
private fun rememberCurveHint(): CurveHint {
    val talkback = rememberTouchExploration()
    val hints = LocalOnceHints.current
    val key = if (talkback) OnceHints.CURVE_TALKBACK else OnceHints.CURVE_TOUCH
    // collectAsState は Flow の値を Compose の状態にする. 読めるまでは null
    val seen by remember(hints) { hints?.seen ?: emptyFlow() }.collectAsState(initial = null)
    val loaded = seen != null
    val shown = remember(key, loaded) { hints == null || seen?.let { key !in it } == true }
    val scope = rememberCoroutineScope()
    // 同じ曲線を開いている間に何度操作しても, 記録は 1 回だけ書く
    var marked by remember(key) { mutableStateOf(false) }
    return CurveHint(talkback, shown) {
        if (hints != null && shown && !marked) {
            marked = true
            scope.launch {
                // 書けなくても曲線の操作は続けられるので, 落とさずに次の回も説明を出す
                try {
                    hints.markSeen(key)
                } catch (_: IOException) {
                }
            }
        }
    }
}

/** TalkBack のように, 触れた所を読み上げる補助機能が使われているか. 使われているときは操作の案内を替える. */
@Composable
private fun rememberTouchExploration(): Boolean {
    val manager = LocalContext.current.getSystemService(AccessibilityManager::class.java)
    var enabled by remember { mutableStateOf(manager?.isTouchExplorationEnabled == true) }
    DisposableEffect(manager) {
        val listener = AccessibilityManager.TouchExplorationStateChangeListener { enabled = it }
        manager?.addTouchExplorationStateChangeListener(listener)
        onDispose { manager?.removeTouchExplorationStateChangeListener(listener) }
    }
    return enabled
}

/**
 * 系列のボタン 1 つ. 表示中は塗りと先頭のチェックの印, 隠したものは枠だけにする (Material 3 の `FilterChip` の選んだ状態と同じ見た目).
 * 末尾に線の見本 (グラフと同じ色と線の形) を置き, 凡例を兼ねる. 隠した系列の見本は薄くする.
 * [last] のときはタップできず, 読み上げで理由を伝える.
 */
@Composable
private fun SeriesButton(name: String, color: Color, index: Int, shown: Boolean, last: Boolean, onClick: () -> Unit) {
    val state = stringResource(
        when {
            last -> R.string.curve_series_last
            shown -> R.string.curve_series_shown
            else -> R.string.curve_series_hidden
        },
    )
    FilterChip(
        selected = shown,
        onClick = onClick,
        enabled = !last,
        label = { Text(name) },
        leadingIcon = if (shown) { { SelectedChipIcon() } } else null,
        trailingIcon = {
            Canvas(modifier = Modifier.size(width = 28.dp, height = 12.dp)) {
                val y = size.height / 2
                drawLine(
                    color = if (shown) color else color.copy(alpha = 0.38f),
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = 3.dp.toPx(),
                    cap = StrokeCap.Round,
                    pathEffect = dashFor(index),
                )
            }
        },
        // 最後の 1 つは押せないが, 表示中であることは変わらないので, 押せないときも表示中の色で描く
        // (標準の押せない色は薄い灰で, 隠したボタンより弱く見えるため)
        colors = FilterChipDefaults.filterChipColors(
            disabledSelectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
            disabledLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
            disabledLeadingIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
        ),
        // 高さは 32dp でも, タップできる範囲は 48dp になる (Material 3 の最小のタップできる大きさ)
        modifier = Modifier.semantics { stateDescription = state },
    )
}

/** 拡大の操作のボタン. タップできる範囲は 48dp 以上. 動かすボタンと「全体を見る」は拡大しているときだけ表示する. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ZoomButtons(
    zoomedIn: Boolean,
    canZoomIn: Boolean,
    onZoomIn: () -> Unit,
    onZoomOut: () -> Unit,
    onReset: () -> Unit,
    onPanLeft: () -> Unit,
    onPanRight: () -> Unit,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val tall = Modifier.heightIn(min = 48.dp)
        OutlinedButton(onClick = onZoomIn, enabled = canZoomIn, modifier = tall) {
            Text(stringResource(R.string.curve_zoom_in))
        }
        OutlinedButton(onClick = onZoomOut, enabled = zoomedIn, modifier = tall) {
            Text(stringResource(R.string.curve_zoom_out))
        }
        if (zoomedIn) {
            OutlinedButton(onClick = onPanLeft, modifier = tall) { Text(stringResource(R.string.curve_pan_left)) }
            OutlinedButton(onClick = onPanRight, modifier = tall) { Text(stringResource(R.string.curve_pan_right)) }
            OutlinedButton(onClick = onReset, modifier = tall) { Text(stringResource(R.string.curve_zoom_reset)) }
        }
    }
}

/**
 * 値の表示. 値を見ているエポックと, 表示中の系列ごとの値を並べる.
 * そのエポックに点が無い系列は「点なし」と表示する. TalkBack では 1 まとまりで読ませる. 閉じるボタンのタップできる範囲は 48dp 以上.
 */
@Composable
private fun ValueReadout(
    epoch: Double,
    values: List<Pair<String, Double?>>,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 2.dp,
        modifier = modifier,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 8.dp)) {
            // 文の部分だけを 1 まとまりにして読ませる (閉じるボタンは別に操作できるように)
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            ) {
                Text(
                    stringResource(R.string.curve_readout_epoch, formatEpoch(epoch)),
                    style = MaterialTheme.typography.labelLarge,
                )
                values.forEach { (name, value) ->
                    Text(
                        stringResource(
                            R.string.curve_readout_value,
                            name,
                            value?.let { formatValue(it) } ?: stringResource(R.string.curve_readout_none),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            TextButton(onClick = onClose, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.curve_readout_close))
            }
        }
    }
}

/**
 * 系列の番号 [index] に当たる線の形. 0 番は実線, 1 番は破線, 2 番は点線, 3 番からは繰り返す.
 * `PathEffect` は線の描き方 (切れ目の入れ方) を決めるもので, null は実線.
 */
private fun DrawScope.dashFor(index: Int, startX: Float = 0f, anchorX: Float = 0f): PathEffect? {
    val intervals = when (index % 3) {
        1 -> floatArrayOf(10.dp.toPx(), 6.dp.toPx())
        2 -> floatArrayOf(2.dp.toPx(), 6.dp.toPx())
        else -> return null
    }
    // 線の始点は間引いた最初の点で, 動かすたびに変わる. 切れ目の位置が揺れないよう,
    // 見ている範囲の左端 [anchorX] から数えた位置に揃える (横の距離で近似する)
    return PathEffect.dashPathEffect(intervals, dashPhase(startX - anchorX, intervals.sum()))
}

// 絵の中で線を描く長方形の余白. 左は縦の目盛りの文字, 下は横の目盛りの文字の分を空ける.
// 文字を大きくしたときは目盛りの文字も大きくなるので, 左と下の余白を文字の倍率に合わせて広げる (1 倍未満では縮小しない)
private val PLOT_LEFT = 56.dp
private val PLOT_BOTTOM = 24.dp
private val PLOT_TOP = 8.dp
internal val PLOT_RIGHT = 8.dp

/** 目盛りの文字と, 横線の左端や線を描く長方形の下端との隙間. */
internal val TICK_LABEL_GAP = 4.dp

/** 目盛りの文字の倍率. 端末の文字の大きさに合わせ, 1 倍より小さくはしない. */
@Composable
private fun labelScale(): Float = LocalDensity.current.fontScale.coerceAtLeast(1f)

/** 倍率 [fontScale] のときの, 絵の左の余白 (縦の目盛りの文字の幅). */
internal fun plotLeftFor(fontScale: Float): Dp = PLOT_LEFT * fontScale.coerceAtLeast(1f)

/** 倍率 [fontScale] のときの, 絵の下の余白 (横の目盛りの文字の高さ). */
internal fun plotBottomFor(fontScale: Float): Dp = PLOT_BOTTOM * fontScale.coerceAtLeast(1f)

/** 倍率 [fontScale] のときの絵の高さ. 下の余白が増えた分だけ加え, 線を描く高さが小さくならないようにする. */
internal fun chartHeightFor(fontScale: Float): Dp = BASE_CHART_HEIGHT + PLOT_BOTTOM * (fontScale.coerceAtLeast(1f) - 1f)

/** 倍率 [fontScale] のときの線を描く高さ (絵の高さから上と下の余白を引いた値). 倍率によらず同じになる. */
internal fun plotHeightFor(fontScale: Float): Dp = chartHeightFor(fontScale) - PLOT_TOP - plotBottomFor(fontScale)

private val BASE_CHART_HEIGHT = 220.dp

/** 値の表示を曲線に重ねられる, 文字の倍率の上限. これより大きいときは曲線の下に表示する. */
internal const val READOUT_OVERLAY_MAX_FONT_SCALE = 1.3f

/**
 * 折れ線のグラフの絵. 縦と横の目盛りの文字, 薄い横線, 系列ごとの折れ線と点を描く.
 *
 * 横の範囲は [window], 縦の範囲はその範囲で見える値 ([valueRange]). 範囲の外にはみ出す線は描く長方形で切る.
 * 指の操作もここで受ける. 受け取るのは横の動き (二本の指の開閉と横のドラッグ) だけで, 縦の動きは親の縦スクロールに任せる.
 *
 * @param series 描く (表示中の) 系列
 * @param styles 系列の名前ごとの色と線の形の番号 (隠した系列があっても他の系列の見た目が変わらないように, 全体の中で決めたもの)
 * @param window 見せるエポックの範囲
 * @param selected 値を表示しているエポック. null なら表示しない
 * @param onZoom 拡大の操作. 幅を 1 / 倍率にし, 指定したエポックを画面の同じ位置に保つ
 * @param onPan 横に動かす操作. ずらすエポックの数
 * @param onReset 全体に戻す操作 (ダブルタップ)
 * @param onSelect 指を置いた位置のエポックの値を表示する操作
 */
@Composable
private fun LineChart(
    series: List<CurveSeries>,
    styles: Map<String, LineStyle>,
    colors: List<Color>,
    window: Pair<Double, Double>,
    selected: Double?,
    onZoom: (factor: Double, focus: Double) -> Unit,
    onPan: (delta: Double) -> Unit,
    onReset: () -> Unit,
    onSelect: (epoch: Double) -> Unit,
    modifier: Modifier = Modifier,
) {
    val measurer = rememberTextMeasurer()
    val scale = labelScale()
    val plotLeft = plotLeftFor(scale)
    val plotBottom = plotBottomFor(scale)
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val markerColor = MaterialTheme.colorScheme.outline
    // 点の並びは系列が替わったときだけ作る (`pairs` は呼ぶたびに並べ替えるため)
    val lines = remember(series, styles) {
        series.map { line -> Triple(line.pairs, styles[line.name] ?: LineStyle(0, 0), line.name) }
    }
    // 縦の範囲は見えている範囲の値に合わせる
    val yRange = remember(series, window) { valueRange(series, window) }
    // 指の操作の中では, 描き直しのたびに変わる値を最新のもので読む (操作の途中で作り直さないため)
    val currentWindow by rememberUpdatedState(window)
    val currentZoom by rememberUpdatedState(onZoom)
    val currentPan by rememberUpdatedState(onPan)
    val currentSelect by rememberUpdatedState(onSelect)
    val currentReset by rememberUpdatedState(onReset)

    Canvas(
        modifier = modifier
            .pointerInput(plotLeft) {
                // タップ: 指を置くか長押しで値を表示し, ダブルタップで全体に戻す.
                // 絵の幅は回転などで変わるので, 位置はタップのたびに今の幅で計算する
                fun epochAt(x: Float): Double {
                    val left = plotLeft.toPx()
                    val plotWidth = size.width - left - PLOT_RIGHT.toPx()
                    val w = currentWindow
                    val ratio = if (plotWidth > 0f) ((x - left) / plotWidth).coerceIn(0f, 1f) else 0f
                    return w.first + ratio * (w.second - w.first)
                }
                detectTapGestures(
                    onDoubleTap = { currentReset() },
                    onLongPress = { currentSelect(epochAt(it.x)) },
                    onTap = { currentSelect(epochAt(it.x)) },
                )
            }
            .pointerInput(plotLeft) {
                // 横の動きだけを受け取る. 縦に動き出した指は消費しないので, 縦スクロールが動く
                detectHorizontalTransform { centerX, factor, panPx ->
                    val left = plotLeft.toPx()
                    val plotWidth = size.width - left - PLOT_RIGHT.toPx()
                    if (plotWidth <= 0f) return@detectHorizontalTransform
                    val w = currentWindow
                    val span = w.second - w.first
                    if (factor != 1f) {
                        val ratio = ((centerX - left) / plotWidth).coerceIn(0f, 1f)
                        currentZoom(factor.toDouble(), w.first + ratio * span)
                    }
                    if (panPx != 0f) currentPan(-(panPx / plotWidth).toDouble() * (currentWindow.second - currentWindow.first))
                }
            },
    ) {
        val left = plotLeft.toPx()
        val bottom = plotBottom.toPx()
        val top = PLOT_TOP.toPx()
        val right = PLOT_RIGHT.toPx()
        val plotWidth = size.width - left - right
        val plotHeight = size.height - top - bottom
        if (plotWidth <= 0f || plotHeight <= 0f) return@Canvas

        fun x(epoch: Double) = left + ((epoch - window.first) / (window.second - window.first)).toFloat() * plotWidth
        fun y(value: Double) = top + (1f - ((value - yRange.first) / (yRange.second - yRange.first)).toFloat()) * plotHeight

        // 横線 3 本 (最小, 真ん中, 最大) と縦の目盛りの文字. 目盛りの文字は桁をそろえる
        val ticks = (0..2).map { step -> yRange.first + (yRange.second - yRange.first) * step / 2 }
        ticks.zip(formatTicks(ticks)).forEach { (value, text) ->
            val lineY = y(value)
            drawLine(gridColor, Offset(left, lineY), Offset(left + plotWidth, lineY), strokeWidth = 1.dp.toPx())
            drawLabel(measurer, text, labelStyle, right = left - TICK_LABEL_GAP.toPx(), centerY = lineY)
        }
        // 横の目盛りの文字 (見えている範囲の最初と最後のエポック)
        drawLabel(measurer, formatEpoch(window.first), labelStyle, left = left, top = top + plotHeight + TICK_LABEL_GAP.toPx())
        drawLabel(
            measurer, formatEpoch(window.second), labelStyle,
            right = left + plotWidth, top = top + plotHeight + TICK_LABEL_GAP.toPx(),
        )

        // 線と点は描く長方形で切る (拡大ではみ出した分を目盛りの文字に重ねないため)
        clipRect(left = left, top = top, right = left + plotWidth, bottom = top + plotHeight) {
            // 値を表示しているエポックの縦線
            selected?.let { epoch ->
                if (epoch in window.first..window.second) {
                    drawLine(markerColor, Offset(x(epoch), top), Offset(x(epoch), top + plotHeight), strokeWidth = 1.dp.toPx())
                }
            }
            lines.forEach { (points, style, _) ->
                val color = colors[style.color % colors.size]
                // 範囲の外の点は, 線が続く前後 1 点ずつだけ使う
                val near = sliceForWindow(points, window) { it.epoch }
                if (near.size > 1) {
                    // 1 系列を 1 本の Path で描く (線分ごとに描くより軽い)
                    val path = Path()
                    near.forEachIndexed { i, p ->
                        if (i == 0) path.moveTo(x(p.epoch), y(p.value)) else path.lineTo(x(p.epoch), y(p.value))
                    }
                    drawPath(
                        path,
                        color = color,
                        style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = dashFor(style.dash, x(near[0].epoch), left)),
                    )
                }
                // 点が少ないときは点も描く (点が 1 つだけの系列は線が引けないので, 点が唯一の目印になる).
                // 拡大して見える点が少なくなったときも描く
                val inside = near.filter { it.epoch in window.first..window.second }
                if (points.size <= MAX_MARKERS || inside.size <= MAX_MARKERS) {
                    inside.forEach { drawCircle(color, radius = 3.dp.toPx(), center = Offset(x(it.epoch), y(it.value))) }
                }
                // 値を表示している点を大きな丸で囲む
                selected?.let { epoch ->
                    inside.firstOrNull { it.epoch == epoch }?.let {
                        drawCircle(color, radius = 6.dp.toPx(), center = Offset(x(it.epoch), y(it.value)), style = Stroke(2.dp.toPx()))
                    }
                }
            }
        }
    }
}

/**
 * 横の動きだけを受け取る指の操作の検出. 二本の指の横の間隔が変わると拡大とみなし, 横に動くとその分の動きとみなして
 * [onChange] に渡す (拡大の中心の x, 倍率, 動かした px).
 *
 * 一本の指は, 縦より横に [ViewConfiguration.touchSlop] 以上動いたときに初めて受け取り (消費し), 縦に先に動いたときは
 * その指を受け取らない. 受け取らなかった縦の動きは親の縦スクロールが使う. 標準の `detectTransformGestures` は
 * 縦の動きも消費して縦スクロールを止めてしまうので使わない.
 */
private suspend fun PointerInputScope.detectHorizontalTransform(
    onChange: (centerX: Float, factor: Float, panPx: Float) -> Unit,
) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false)
        var movedX = 0f
        var movedY = 0f
        var claimed = false
        do {
            val event = awaitPointerEvent()
            if (event.changes.any { it.isConsumed && !claimed }) return@awaitEachGesture
            val pressed = event.changes.filter { it.pressed }
            if (pressed.size >= 2) {
                // 二本の指: 横の間隔の変化で拡大し, 二本の中心の横の動きで動かす
                val a = pressed[0]
                val b = pressed[1]
                val before = abs(a.previousPosition.x - b.previousPosition.x)
                val now = abs(a.position.x - b.position.x)
                val centerX = (a.position.x + b.position.x) / 2
                val panPx = centerX - (a.previousPosition.x + b.previousPosition.x) / 2
                val factor = if (before > MIN_PINCH_PX && now > MIN_PINCH_PX) now / before else 1f
                claimed = true
                if (factor != 1f || panPx != 0f) onChange(centerX, factor, panPx)
                event.changes.forEach { it.consume() }
            } else if (pressed.size == 1) {
                val change = pressed[0]
                val delta = change.position - change.previousPosition
                if (!claimed) {
                    movedX += delta.x
                    movedY += delta.y
                    if (abs(movedY) > viewConfiguration.touchSlop && abs(movedY) > abs(movedX)) {
                        return@awaitEachGesture
                    }
                    if (abs(movedX) > viewConfiguration.touchSlop && abs(movedX) > abs(movedY)) {
                        claimed = true
                        // 動き出しの分も渡す (指に遅れずに付いてくるように)
                        onChange(change.position.x, 1f, movedX)
                        change.consume()
                    }
                } else {
                    if (delta.x != 0f) onChange(change.position.x, 1f, delta.x)
                    change.consume()
                }
            }
        } while (event.changes.any { it.pressed })
    }
}

/** 二本の指の横の間隔がこれより狭いときは, 倍率を計算しない (割り算の値が大きく振れるため). */
private const val MIN_PINCH_PX = 8f

/**
 * 範囲 [low] から [high] が 1 点に潰れているとき, 前後に少し広げた範囲を返す. 潰れていなければそのまま返す
 * (割り算で 0 で割らないため. 絵の中央に点を置くためでもある).
 */
internal fun widen(low: Double, high: Double): Pair<Double, Double> =
    if (high > low) {
        low to high
    } else {
        val margin = if (low == 0.0) 1.0 else kotlin.math.abs(low) * 0.1
        (low - margin) to (high + margin)
    }

/**
 * 目盛りの文字 [text] を描く. [left] か [right] で横の位置 (文字の左端か右端) を決め,
 * [top] か [centerY] で縦の位置 (文字の上端か中心) を決める. 絵の外にはみ出さないよう, 左端は 0 で止める.
 */
private fun DrawScope.drawLabel(
    measurer: TextMeasurer,
    text: String,
    style: androidx.compose.ui.text.TextStyle,
    left: Float? = null,
    right: Float? = null,
    top: Float? = null,
    centerY: Float? = null,
) {
    val layout = measurer.measure(text, style)
    val x = left ?: ((right ?: 0f) - layout.size.width)
    val y = top ?: ((centerY ?: 0f) - layout.size.height / 2f)
    drawText(layout, topLeft = Offset(x.coerceAtLeast(0f), y))
}

/** システムの戻る操作の除外に使える, 1 つの縁あたりの縦の長さの上限. */
private val GESTURE_EXCLUSION_MAX_HEIGHT = 200.dp

/**
 * 破線の位相 (`PathEffect.dashPathEffect` に渡す, 線の始点での切れ目の並びの進み具合) を返す.
 * 線の始点が基準の位置から [offset] だけ離れているとき, 基準の位置で切れ目の並びが 0 から始まる値になる.
 * [period] は切れ目の並びの 1 周の長さ.
 */
internal fun dashPhase(offset: Float, period: Float): Float {
    if (period <= 0f) return 0f
    val rest = offset % period
    return if (rest < 0f) rest + period else rest
}

/** 点に丸いマークを描く上限. これを超えるほど点が多い曲線は線だけにする (マークで線が潰れないように). */
private const val MAX_MARKERS = 30

/** Android Studio で見た目を確認するためのプレビュー. アプリには表示されない. */
@Preview(showBackground = true)
@Composable
private fun CurveChartPreview() {
    val curve = Curve(
        x = "epoch",
        monitor = "valid/loss",
        series = listOf(
            CurveSeries("train/loss", listOf(listOf(1.0, 0.9), listOf(2.0, 0.6), listOf(3.0, 0.45), listOf(4.0, 0.4))),
            CurveSeries("valid/loss", listOf(listOf(1.0, 0.8), listOf(2.0, 0.65), listOf(3.0, 0.55), listOf(4.0, 0.56))),
        ),
    )
    MLMobileTheme { CurveChart(curve) }
}
