package io.github.victor_von_pooh.mlmobile.ui.training

import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import io.github.victor_von_pooh.mlmobile.data.Curve
import io.github.victor_von_pooh.mlmobile.data.CurvePoint
import io.github.victor_von_pooh.mlmobile.data.CurveSeries
import kotlin.math.abs

/**
 * 曲線の見え方を入れる値. 持っているのは, 隠した系列, 拡大している範囲, 値を表示しているエポックの 3 つ.
 * 画面の描き方とは切り離し, 計算は全て下の関数に置く (端末が無くても単体テストで確認できるように).
 *
 * @property hidden 隠している系列の名前
 * @property window 拡大しているエポックの範囲. null は全体を見ている
 * @property follow 拡大した範囲が右端 (最新のエポック) に付いているか. 付いていれば, エポックが増えても右端に付いていく
 * @property selected 値を表示しているエポック. null は何も表示していない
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
         * Compose の `rememberSaveable` は Bundle に入る形 (数と文字の並び) でしか保存できないため, 並びに直して保存する.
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

/** 拡大の上限. 見える幅を, 全体の幅をこの数で割った幅より狭くはしない. */
internal const val MAX_ZOOM = 16.0

/** 拡大したときの幅の下限. エポックは整数なので, 2 エポックより狭いと点が 1 つしか見えなくなる. */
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

/** 表示している系列だけを, 元の並びのまま取り出す. 全てが隠れていれば (保存した値が古いときなど) 全てを返す. */
internal fun visibleSeries(series: List<CurveSeries>, hidden: Set<String>): List<CurveSeries> {
    val shown = series.filter { it.name !in hidden }
    return shown.ifEmpty { series }
}

/** 全ての系列を通した横の範囲 (最初のエポックから最後のエポックまで). 1 点に潰れるときは [widen] で広げる. */
internal fun fullEpochRange(series: List<CurveSeries>): Pair<Double, Double> {
    val epochs = series.flatMap { it.pairs }.map { it.epoch }
    return widen(epochs.min(), epochs.max())
}

/**
 * 今見ている範囲を返す. 拡大していなければ [full] そのもの.
 * 右端に付いていれば, 幅を保ったまま [full] の右端 (エポックが増えた後の最新) に寄せる. そうでなければ [full] の中に収める.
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

/** 範囲 [range] が全体 [full] を覆っている (拡大していない) か. */
private fun covers(range: Pair<Double, Double>, full: Pair<Double, Double>): Boolean =
    range.first <= full.first + EDGE_EPS && range.second >= full.second - EDGE_EPS

/**
 * 拡大している範囲を [range] に変えた見え方を返す. 全体を覆う範囲は「拡大していない」に戻し, 右端に付いたかを決め直す.
 */
private fun CurveView.withWindow(range: Pair<Double, Double>, full: Pair<Double, Double>): CurveView =
    if (covers(range, full)) {
        copy(window = null, follow = false)
    } else {
        copy(window = range, follow = range.second >= full.second - EDGE_EPS)
    }

/**
 * [focus] のエポックを画面の同じ位置に保ったまま, 幅を [factor] 分の 1 にする (1 より大きいと拡大, 小さいと縮小).
 * 幅は, 全体の [MAX_ZOOM] 分の 1 と 2 エポックのうち大きい方より狭くせず, 全体より広くもしない.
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

/** 拡大している範囲を [delta] エポックだけずらす (正で右, 負で左). 拡大していなければ何もしない. */
internal fun CurveView.panned(delta: Double, full: Pair<Double, Double>): CurveView {
    if (window == null || !delta.isFinite()) return this
    val current = effectiveWindow(full)
    return withWindow(clampWindow(current.first + delta, current.second + delta, full), full)
}

/** 拡大を全体に戻す. 値の表示も閉じる. */
internal fun CurveView.reset(): CurveView = copy(window = null, follow = false, selected = null)

/** 今の範囲から, さらに拡大できるか. */
internal fun CurveView.canZoomIn(full: Pair<Double, Double>): Boolean {
    val fullSpan = full.second - full.first
    val minSpan = minOf(fullSpan, maxOf(MIN_SPAN, fullSpan / MAX_ZOOM))
    val current = effectiveWindow(full)
    return current.second - current.first > minSpan + EDGE_EPS
}

/**
 * 範囲 [range] の値が全て見える縦の範囲. 範囲の中の点と, 範囲の両端での線の高さ (点と点の間は直線で結ぶ) から決める.
 * 全て同じ値なら [widen] で広げる. 範囲の中から値が 1 つも取れないときは, 全ての点から決める.
 * 値が NaN や無限大の点は [CurveSeries.pairs] が除くので, ここには入らない.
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
 * [epoch] に一番近い点のエポック. 範囲 [window] の中にある, 表示している系列の点から選び, 同じ近さなら小さい方.
 * 範囲の中に点が 1 つも無ければ null. 指を置いた位置は点の上に載らないので, 一番近い点に寄せる.
 * 範囲の外の点は見えていないので選ばない (選ぶと値の表示がすぐに閉じて, 何も表示されないように見えるため).
 */
internal fun nearestEpoch(series: List<CurveSeries>, epoch: Double, window: Pair<Double, Double>): Double? =
    series.flatMap { it.pairs }.map { it.epoch }.filter { it in window.first..window.second }.distinct().minWithOrNull(
        compareBy<Double> { abs(it - epoch) }.thenBy { it },
    )

/** エポック [epoch] での, 系列ごとの値 (名前と値の組). その系列にそのエポックの点が無ければ値は null. */
internal fun valuesAt(series: List<CurveSeries>, epoch: Double, labels: Map<String, String> = emptyMap()): List<Pair<String, Double?>> =
    series.map { line -> (labels[line.name] ?: line.name) to line.pairs.firstOrNull { it.epoch == epoch }?.value }

/**
 * 名前の並び [names] の全てを隠しているとき (再読み込みで系列が入れ替わった後など) は, 何も隠していない見え方にする.
 * 絵 ([visibleSeries]) が全てを描くのに, 系列のボタンだけが隠した状態で残らないようにするため.
 */
internal fun CurveView.normalized(names: List<String>): CurveView =
    if (names.isNotEmpty() && names.all { it in hidden }) copy(hidden = emptySet()) else this

/** 値の表示のエポックが, 今見ている範囲 [window] の中にあればそれを返す. 範囲の外に出ていれば null (表示を閉じる). */
internal fun CurveView.selectedIn(window: Pair<Double, Double>): Double? =
    selected?.takeIf { it in window.first..window.second }

/** 拡大できる曲線か. 全体を見ている状態からでも拡大できなければ (エポックが 3 つ未満など) false. */
internal fun canZoom(full: Pair<Double, Double>): Boolean = CurveView().canZoomIn(full)

/**
 * 範囲 [window] の中で, [current] の前 ([step] が負) か後 ([step] が正) のエポック. 表示している系列の全ての点から選ぶ.
 * [current] が null なら, 後は範囲の最初, 前は範囲の最後のエポック. 端を越えるときは端のまま.
 * 画面を指で触れない人が, 前後のエポックの値を順に読めるようにするために使う.
 */
internal fun adjacentEpoch(series: List<CurveSeries>, window: Pair<Double, Double>, current: Double?, step: Int): Double? {
    val epochs = series.flatMap { it.pairs }.map { it.epoch }.filter { it in window.first..window.second }.distinct().sorted()
    if (epochs.isEmpty()) return null
    if (current == null) return if (step > 0) epochs.first() else epochs.last()
    return if (step > 0) epochs.firstOrNull { it > current } ?: epochs.last() else epochs.lastOrNull { it < current } ?: epochs.first()
}

/**
 * 前後のエポックを読む操作で, 端に着いて動けないかを返す. [current] が範囲 [window] の端のエポックで,
 * [step] の向きにもう点が無いとき true. 動けないときに「最初のエポックです」のように伝えるために使う.
 */
internal fun isAtEdge(series: List<CurveSeries>, window: Pair<Double, Double>, current: Double?, step: Int): Boolean =
    current != null && adjacentEpoch(series, window, current, step) == current

/**
 * 点の並び [points] (エポックの小さい順) のうち, 描くのに必要な点だけ. 範囲 [window] の中の点に, 線が範囲の外へ続くための
 * 前後 1 点ずつを加える. 拡大して見えない点まで描かないようにして, 点が多い曲線の描き直しを軽くする.
 */
internal fun <T> sliceForWindow(points: List<T>, window: Pair<Double, Double>, epochOf: (T) -> Double): List<T> {
    if (points.isEmpty()) return points
    val firstIn = points.indexOfFirst { epochOf(it) >= window.first }
    val lastIn = points.indexOfLast { epochOf(it) <= window.second }
    // 範囲の中に点が無いときは, 範囲をまたぐ 2 点だけ残す
    val from = if (firstIn == -1) points.size - 1 else (firstIn - 1).coerceAtLeast(0)
    val to = if (lastIn == -1) 0 else (lastIn + 1).coerceAtMost(points.size - 1)
    return if (from <= to) points.subList(from, to + 1) else points.subList(minOf(from, to), maxOf(from, to) + 1)
}

/**
 * 重ねて比べる別のジョブの曲線.
 *
 * @property label 選んだジョブの名前 (凡例, 値の表示, 読み上げに使う)
 * @property otherLabel 比べる相手のジョブの名前
 * @property other 比べる相手の曲線
 */
data class CurveCompare(val label: String, val otherLabel: String, val other: Curve)

/** 線の見た目の番号. [color] は色の番号, [dash] は線の形の番号 (0 は実線, 1 は破線, 2 は点線). */
data class LineStyle(val color: Int, val dash: Int)

/** 図に描く系列 1 本. [other] は比べる相手のジョブの系列か. [label] は画面に表示する名前 (系列を区別する [series] の名前とは別). */
internal data class CurveLine(val series: CurveSeries, val color: Int, val dash: Int, val other: Boolean, val label: String = series.name)

/**
 * 選んだジョブの曲線 [curve] と, 比べる相手 [compare] の系列を 1 つの並びにする. 点の無い系列は除く.
 *
 * - 比べないときは, 系列の番号で色と線の形を決める (系列ごとに見分ける)
 * - 比べるときは, 同じ名前の系列に同じ色を付け, ジョブごとに線の形を変える (選んだジョブは実線, 相手は破線).
 *   系列の名前は [named] で「ジョブの名前 + 系列の名前」にする. 凡例と値の表示で, どのジョブの線か分かるようにするため
 */
internal fun overlayLines(
    curve: Curve,
    compare: CurveCompare?,
    named: (job: String, name: String) -> String,
    label: (String) -> String = { it },
): List<CurveLine> {
    val own = curve.series.filter { it.pairs.isNotEmpty() }
    if (compare == null) {
        return own.mapIndexed { index, series -> CurveLine(series, index, index, other = false, label = label(series.name)) }
    }
    val names = own.map { it.name }
    val mine = own.mapIndexed { index, series -> CurveLine(series.copy(name = named(compare.label, series.name)), index, 0, other = false, label = named(compare.label, label(series.name))) }
    var extra = 0
    val theirs = compare.other.series.filter { it.pairs.isNotEmpty() }.map { series ->
        val known = names.indexOf(series.name)
        // 選んだジョブに無い系列には, 続きの色を付ける
        val color = if (known >= 0) known else names.size + extra++
        CurveLine(series.copy(name = named(compare.otherLabel, series.name)), color, 1, other = true, label = named(compare.otherLabel, label(series.name)))
    }
    return mine + theirs
}

/**
 * 比べる相手の曲線を読んだ状態から, 重ねる相手を作る. 相手を読めていなければ null (元の曲線だけを描く).
 */
internal fun compareOf(label: String, otherLabel: String, other: Curve?): CurveCompare? =
    other?.let { CurveCompare(label, otherLabel, it) }
