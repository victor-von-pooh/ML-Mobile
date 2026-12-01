package io.github.victor_von_pooh.mlmobile.ui.training

import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import io.github.victor_von_pooh.mlmobile.data.CurvePoint
import io.github.victor_von_pooh.mlmobile.data.CurveSeries
import kotlin.math.abs

/**
 * 曲線の見え方 (拡大の範囲, 隠す系列, 値を読んでいるエポック). 画面の描き方とは切り離した値の入れ物で,
 * 計算は全て下の関数に置く (端末が無くても単体テストで確かめられるように).
 *
 * @property hidden 隠している系列の名前
 * @property window 拡大しているエポックの範囲. null は全体を見ている
 * @property follow 拡大の範囲が右端 (最新のエポック) に付いているか. 付いていれば, エポックが増えても右端に付いていく
 * @property selected 値を読んでいるエポック. null は何も読んでいない
 */
data class CurveView(
    val hidden: Set<String> = emptySet(),
    val window: Pair<Double, Double>? = null,
    val follow: Boolean = false,
    val selected: Double? = null,
) {
    companion object {
        /**
         * 画面の回転で見え方を保つための入れ物の変換.
         * Compose の `rememberSaveable` は Bundle に入る形 (数と文字の並び) でしか覚えられないため, 並びに直して覚える.
         */
        val Saver: Saver<CurveView, Any> =
            listSaver(
                save = { view ->
                    listOf(
                        ArrayList(view.hidden.sorted()),
                        view.window?.first,
                        view.window?.second,
                        view.follow,
                        view.selected,
                    )
                },
                restore = { saved ->
                    @Suppress("UNCHECKED_CAST")
                    val hidden = (saved[0] as List<String>).toSet()
                    val from = saved[1] as Double?
                    val to = saved[2] as Double?
                    CurveView(
                        hidden = hidden,
                        window = if (from != null && to != null) from to to else null,
                        follow = saved[3] as Boolean,
                        selected = saved[4] as Double?,
                    )
                },
            )
    }
}

/** 拡大の最大の倍率 (全体の幅をこの数で割った幅より狭くはしない). */
internal const val MAX_ZOOM = 16.0

/** 拡大の範囲の最小の幅の下限. エポックは整数なので, 2 エポックより狭いと点が 1 つしか見えなくなる. */
private const val MIN_SPAN = 2.0

/** 右端に付いているかを決めるときの誤差. */
private const val EDGE_EPS = 1e-9

/**
 * 系列 [name] の表示と非表示を切り替える. 表示している系列が 1 つだけのときにそれを隠す操作は無視する
 * (全部を消すと, 何を見ているのか分からない空の絵になるため).
 *
 * @param all 点のある全ての系列の名前
 */
internal fun CurveView.toggled(name: String, all: List<String>): CurveView {
    if (name !in all) return this
    return if (name in hidden) {
        copy(hidden = hidden - name)
    } else {
        val remaining = all.filter { it !in hidden && it != name }
        if (remaining.isEmpty()) this else copy(hidden = hidden + name)
    }
}

/** 表示している系列だけを, 元の並びのまま取り出す. 全てが隠れていれば (保存した値が古いときなど) 全てを出す. */
internal fun visibleSeries(series: List<CurveSeries>, hidden: Set<String>): List<CurveSeries> {
    val shown = series.filter { it.name !in hidden }
    return shown.ifEmpty { series }
}

/** 系列の全ての点を通した横の範囲 (最初のエポックと最後のエポック). 範囲が 1 点に潰れるときは [widen] で広げる. */
internal fun fullEpochRange(series: List<CurveSeries>): Pair<Double, Double> {
    val epochs = series.flatMap { it.pairs }.map { it.epoch }
    return widen(epochs.min(), epochs.max())
}

/**
 * 見る範囲を返す. 拡大していなければ [full] そのもの.
 * 右端に付いていれば, [full] の右端 (エポックが増えた後の最新) に幅を保ったまま寄せる. そうでなければ [full] の中に収める.
 */
internal fun CurveView.effectiveWindow(full: Pair<Double, Double>): Pair<Double, Double> {
    val current = window ?: return full
    val span = (current.second - current.first).coerceIn(0.0, full.second - full.first)
    val to = if (follow) full.second else current.second
    return clampWindow(to - span, to, full)
}

/** 範囲 [from]〜[to] を, 幅を変えずに [full] の中へずらして収める. */
private fun clampWindow(from: Double, to: Double, full: Pair<Double, Double>): Pair<Double, Double> {
    val span = to - from
    val start = from.coerceIn(full.first, (full.second - span).coerceAtLeast(full.first))
    return start to start + span
}

/** 範囲 [range] が全体 [full] とほぼ同じ (拡大していない) か. */
private fun covers(range: Pair<Double, Double>, full: Pair<Double, Double>): Boolean =
    range.first <= full.first + EDGE_EPS && range.second >= full.second - EDGE_EPS

/**
 * 拡大の範囲を [range] に変えた見え方を返す. 全体を覆う範囲は「拡大していない」に戻し, 右端に付いたかを決め直す.
 */
private fun CurveView.withWindow(range: Pair<Double, Double>, full: Pair<Double, Double>): CurveView =
    if (covers(range, full)) {
        copy(window = null, follow = false)
    } else {
        copy(window = range, follow = range.second >= full.second - EDGE_EPS)
    }

/**
 * [focus] のエポックを画面の同じ位置に保ったまま, 幅を [factor] 分の 1 にする (1 より大きいと拡大, 小さいと縮小).
 * 幅は全体の [MAX_ZOOM] 分の 1 (ただし 2 エポック) より狭くせず, 全体より広くもしない.
 */
internal fun CurveView.zoomed(factor: Double, focus: Double, full: Pair<Double, Double>): CurveView {
    if (!factor.isFinite() || factor <= 0.0) return this
    val current = effectiveWindow(full)
    val fullSpan = full.second - full.first
    val minSpan = minOf(fullSpan, maxOf(MIN_SPAN, fullSpan / MAX_ZOOM))
    val span = ((current.second - current.first) / factor).coerceIn(minSpan, fullSpan)
    // focus が範囲の中で占める割合を保つ
    val ratio = ((focus - current.first) / (current.second - current.first)).coerceIn(0.0, 1.0)
    val from = focus - ratio * span
    return withWindow(clampWindow(from, from + span, full), full)
}

/** 拡大の範囲を [delta] エポックだけずらす (正で右, 負で左). 拡大していなければ何もしない. */
internal fun CurveView.panned(delta: Double, full: Pair<Double, Double>): CurveView {
    if (window == null || !delta.isFinite()) return this
    val current = effectiveWindow(full)
    return withWindow(clampWindow(current.first + delta, current.second + delta, full), full)
}

/** 拡大を全体に戻す. 値を読んでいるエポックも閉じる. */
internal fun CurveView.reset(): CurveView = copy(window = null, follow = false, selected = null)

/** 拡大できるか (もう最大の倍率ではないか). */
internal fun CurveView.canZoomIn(full: Pair<Double, Double>): Boolean {
    val fullSpan = full.second - full.first
    val minSpan = minOf(fullSpan, maxOf(MIN_SPAN, fullSpan / MAX_ZOOM))
    val current = effectiveWindow(full)
    return current.second - current.first > minSpan + EDGE_EPS
}

/**
 * 範囲 [range] の中の値が見えるための縦の範囲. 範囲の中の点と, 範囲の両端での線の高さ (点と点の間の線は直線で結ぶ) を使い,
 * 全て同じ値なら [widen] で広げる. 範囲の中に値が 1 つも取れなければ全ての点を使う.
 */
internal fun valueRange(series: List<CurveSeries>, range: Pair<Double, Double>): Pair<Double, Double> {
    val values = mutableListOf<Double>()
    series.forEach { line ->
        val points = line.pairs
        values += points.filter { it.epoch in range.first..range.second }.map { it.value }
        valueAt(points, range.first)?.let { values += it }
        valueAt(points, range.second)?.let { values += it }
    }
    if (values.isEmpty()) values += series.flatMap { it.pairs }.map { it.value }
    return widen(values.min(), values.max())
}

/** 点の並び [points] (エポックの小さい順) を直線で結んだ線の, [epoch] での高さ. 点の範囲の外なら null. */
internal fun valueAt(points: List<CurvePoint>, epoch: Double): Double? {
    if (points.isEmpty() || epoch < points.first().epoch || epoch > points.last().epoch) return null
    val after = points.indexOfFirst { it.epoch >= epoch }
    val next = points[after]
    if (next.epoch == epoch || after == 0) return next.value
    val prev = points[after - 1]
    return prev.value + (next.value - prev.value) * (epoch - prev.epoch) / (next.epoch - prev.epoch)
}

/**
 * [epoch] に一番近い点のエポック. 表示している系列の全ての点から選び, 同じ近さなら小さい方. 点が 1 つも無ければ null.
 * 指で置いた位置は点の上に載らないので, 一番近い点に寄せて値を読む.
 */
internal fun nearestEpoch(series: List<CurveSeries>, epoch: Double): Double? =
    series.flatMap { it.pairs }.map { it.epoch }.distinct().minWithOrNull(
        compareBy<Double> { abs(it - epoch) }.thenBy { it },
    )

/** エポック [epoch] での, 系列ごとの値 (名前と値の組). その系列にそのエポックの点が無ければ飛ばす. */
internal fun valuesAt(series: List<CurveSeries>, epoch: Double): List<Pair<String, Double>> =
    series.mapNotNull { line ->
        line.pairs.firstOrNull { it.epoch == epoch }?.let { line.name to it.value }
    }
