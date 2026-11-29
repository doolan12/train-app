package com.doolan.train.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.doolan.train.training.ChartPoint
import kotlin.math.abs
import kotlin.math.max

/** Lowest and highest value to draw, with a little space above and below. */
private fun range(values: List<Double>, extra: Double? = null, fromZero: Boolean = false): Pair<Double, Double> {
    val all = values + listOfNotNull(extra)
    val lo = if (fromZero) 0.0 else all.min()
    val hi = all.max()
    val pad = ((hi - lo) * 0.1).takeIf { it > 0 } ?: max(abs(hi) * 0.1, 1.0)
    return (if (fromZero) 0.0 else lo - pad) to hi + pad
}

@Composable
private fun EndLabels(points: List<ChartPoint>) {
    Row(Modifier.fillMaxWidth()) {
        Text(points.first().label, style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
        if (points.size > 1) Text(points.last().label, style = MaterialTheme.typography.labelSmall)
    }
}

/** A simple line with dots. Gaps (null values) are skipped. */
@Composable
fun LineChart(points: List<ChartPoint>, format: (Double) -> String, modifier: Modifier = Modifier) {
    val values = points.mapNotNull { it.value }
    if (values.isEmpty()) {
        Text("Nothing logged yet.", style = MaterialTheme.typography.bodySmall)
        return
    }
    val line = MaterialTheme.colorScheme.primary
    val grid = MaterialTheme.colorScheme.outlineVariant
    val (min, maxV) = range(values)
    Column(modifier) {
        Text(
            "High ${format(values.max())} · Low ${format(values.min())} · Latest ${format(values.last())}",
            style = MaterialTheme.typography.bodySmall,
        )
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(160.dp),
        ) {
            val n = points.size
            val stepX = if (n > 1) size.width / (n - 1) else 0f
            fun y(v: Double) = (size.height * (1 - (v - min) / (maxV - min))).toFloat()
            for (i in 0..2) {
                val gy = size.height * i / 2f
                drawLine(grid, Offset(0f, gy), Offset(size.width, gy), strokeWidth = 1f)
            }
            val dots = points.mapIndexedNotNull { i, p ->
                p.value?.let { Offset(if (n > 1) i * stepX else size.width / 2, y(it)) }
            }
            val path = Path()
            dots.forEachIndexed { i, o -> if (i == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y) }
            drawPath(path, line, style = Stroke(width = 3.dp.toPx()))
            dots.forEach { drawCircle(line, radius = 4.dp.toPx(), center = it) }
        }
        EndLabels(points)
    }
}

/** Bars from zero, with an optional dashed target line. Null values leave an empty slot. */
@Composable
fun BarChart(points: List<ChartPoint>, target: Double?, format: (Double) -> String, modifier: Modifier = Modifier) {
    val values = points.mapNotNull { it.value }
    if (values.isEmpty()) {
        Text("Nothing logged yet.", style = MaterialTheme.typography.bodySmall)
        return
    }
    val bar = MaterialTheme.colorScheme.primary
    val targetColour = MaterialTheme.colorScheme.error
    val grid = MaterialTheme.colorScheme.outlineVariant
    val (_, top) = range(values, target, fromZero = true)
    Column(modifier) {
        Text(
            "Highest ${format(values.max())} · Average ${format(values.average())}" +
                (target?.let { " · Target ${format(it)}" } ?: ""),
            style = MaterialTheme.typography.bodySmall,
        )
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(160.dp),
        ) {
            val slot = size.width / points.size
            val barW = slot * 0.6f
            fun y(v: Double) = (size.height * (1 - v / top)).toFloat()
            drawLine(grid, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 1f)
            points.forEachIndexed { i, p ->
                val v = p.value ?: return@forEachIndexed
                val t = y(v)
                drawRect(bar, topLeft = Offset(i * slot + (slot - barW) / 2, t), size = Size(barW, size.height - t))
            }
            target?.let {
                val ty = y(it)
                drawLine(
                    targetColour,
                    Offset(0f, ty),
                    Offset(size.width, ty),
                    strokeWidth = 2.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 10f)),
                )
            }
        }
        EndLabels(points)
    }
}
