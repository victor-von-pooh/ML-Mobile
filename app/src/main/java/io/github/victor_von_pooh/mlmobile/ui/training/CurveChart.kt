package io.github.victor_von_pooh.mlmobile.ui.training

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.github.victor_von_pooh.mlmobile.R
import io.github.victor_von_pooh.mlmobile.data.Curve
import io.github.victor_von_pooh.mlmobile.data.CurveSeries
import io.github.victor_von_pooh.mlmobile.ui.theme.MLMobileTheme

/**
 * 損失の曲線のグラフ. Compose の `Canvas` で自分で描く (ライブラリを足さない理由は docs/DESIGN.md).
 *
 * 系列ごとに色と線の形 (実線, 破線, 点線) を変え, 下に凡例を並べる (色だけに頼らず, 色の見分けにくい人にも読めるように).
 * 絵は読み上げでは見えないので, 系列ごとの最新と最初の値を文にして絵の説明 (`contentDescription`) に入れる.
 *
 * 点が 1 つも無い系列は描かない. 全ての系列に点が無ければ「曲線がまだありません」を出す.
 *
 * @param curve ML-Studio から読んだ曲線
 * @param totalEpochs 学習全体のエポックの数 (読み上げで「エポック 12 / 20」と伝えるため). 分からなければ null
 */
@Composable
fun CurveChart(curve: Curve, modifier: Modifier = Modifier, totalEpochs: Double? = null) {
    val drawn = curve.series.filter { it.pairs.isNotEmpty() }
    if (drawn.isEmpty()) {
        Text(stringResource(R.string.curve_empty), modifier = modifier)
        return
    }

    // 系列ごとの色. テーマの色を使うので, 暗い表示にも合う
    val colors = listOf(
        MaterialTheme.colorScheme.primary,
        MaterialTheme.colorScheme.tertiary,
        MaterialTheme.colorScheme.secondary,
    )
    val description = buildString {
        append(stringResource(R.string.curve_description))
        drawn.forEach { series ->
            val message = curveSeriesMessage(series, totalEpochs) ?: return@forEach
            append(". ")
            append(stringResource(message.id, *message.args.toTypedArray()))
        }
    }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        LineChart(
            series = drawn,
            colors = colors,
            modifier = Modifier
                .fillMaxWidth()
                .height(220.dp)
                // semantics で絵に読み上げの説明を付ける
                .semantics { contentDescription = description },
        )
        // 凡例. 系列の名前は文字で読めるので, 絵の説明とは別に並べる
        drawn.forEachIndexed { index, series ->
            LegendRow(series.name, colors[index % colors.size], index)
        }
    }
}

/** 凡例の 1 行. 線の見本 (グラフと同じ色と線の形) と系列の名前. */
@Composable
private fun LegendRow(name: String, color: Color, index: Int) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Canvas(modifier = Modifier.size(width = 32.dp, height = 12.dp)) {
            val y = size.height / 2
            drawLine(
                color = color,
                start = Offset(0f, y),
                end = Offset(size.width, y),
                strokeWidth = 3.dp.toPx(),
                cap = StrokeCap.Round,
                pathEffect = dashFor(index),
            )
        }
        Text(name, style = MaterialTheme.typography.bodyMedium)
    }
}

/**
 * 系列の番号 [index] に当たる線の形. 0 番は実線, 1 番は破線, 2 番は点線, 3 番からは繰り返す.
 * `PathEffect` は線の描き方 (切れ目の入れ方) を決める物で, null は実線.
 */
private fun DrawScope.dashFor(index: Int): PathEffect? =
    when (index % 3) {
        1 -> PathEffect.dashPathEffect(floatArrayOf(10.dp.toPx(), 6.dp.toPx()))
        2 -> PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 6.dp.toPx()))
        else -> null
    }

/**
 * 折れ線のグラフの絵. 縦と横の目盛りの文字, 薄い横線, 系列ごとの折れ線と点を描く.
 *
 * 縦の範囲は全ての系列の最小から最大まで, 横の範囲は最初のエポックから最後のエポックまで.
 * 範囲が 1 点に潰れる (点が 1 つ, 値が全て同じ) ときは, 絵の中央に置くために範囲を少し広げる.
 */
@Composable
private fun LineChart(series: List<CurveSeries>, colors: List<Color>, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    // 点の並びは描き直すたびに作り直さない. 系列が替わったときだけ作り直す
    val all = remember(series) { series.flatMap { it.pairs } }
    val xRange = remember(all) { widen(all.minOf { it.epoch }, all.maxOf { it.epoch }) }
    val yRange = remember(all) { widen(all.minOf { it.value }, all.maxOf { it.value }) }

    Canvas(modifier = modifier) {
        // 絵の中の, 線を描く長方形. 左は縦の目盛りの文字, 下は横の目盛りの文字の分を空ける
        val left = 52.dp.toPx()
        val bottom = 24.dp.toPx()
        val top = 8.dp.toPx()
        val right = 8.dp.toPx()
        val plotWidth = size.width - left - right
        val plotHeight = size.height - top - bottom
        if (plotWidth <= 0f || plotHeight <= 0f) return@Canvas

        fun x(epoch: Double) = left + ((epoch - xRange.first) / (xRange.second - xRange.first)).toFloat() * plotWidth
        fun y(value: Double) = top + (1f - ((value - yRange.first) / (yRange.second - yRange.first)).toFloat()) * plotHeight

        // 横線 3 本 (最小, 真ん中, 最大) と縦の目盛りの文字
        for (step in 0..2) {
            val value = yRange.first + (yRange.second - yRange.first) * step / 2
            val lineY = y(value)
            drawLine(gridColor, Offset(left, lineY), Offset(left + plotWidth, lineY), strokeWidth = 1.dp.toPx())
            drawLabel(measurer, formatValue(value), labelStyle, right = left - 4.dp.toPx(), centerY = lineY)
        }
        // 横の目盛りの文字 (最初と最後のエポック)
        drawLabel(measurer, formatEpoch(xRange.first), labelStyle, left = left, top = top + plotHeight + 4.dp.toPx())
        drawLabel(
            measurer, formatEpoch(xRange.second), labelStyle,
            right = left + plotWidth, top = top + plotHeight + 4.dp.toPx(),
        )

        series.forEachIndexed { index, line ->
            val color = colors[index % colors.size]
            val points = line.pairs.map { Offset(x(it.epoch), y(it.value)) }
            for (i in 1 until points.size) {
                drawLine(
                    color = color,
                    start = points[i - 1],
                    end = points[i],
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round,
                    pathEffect = dashFor(index),
                )
            }
            // 点が少ないときは点も描く (点が 1 つだけの系列は線が引けないので, 点が唯一の目印になる)
            if (points.size <= MAX_MARKERS) {
                points.forEach { drawCircle(color, radius = 3.dp.toPx(), center = it) }
            }
        }
    }
}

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

/** 点に丸い印を描く上限. これを超えるほど点が多い曲線は線だけにする (印で線が潰れないように). */
private const val MAX_MARKERS = 30

/** Android Studio で見た目を確かめるための下書き. アプリには出ない. */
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
