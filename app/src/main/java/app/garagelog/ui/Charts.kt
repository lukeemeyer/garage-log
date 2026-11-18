package app.garagelog.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * A simple line chart. [xs] spaces the points (dates, say); the line runs oldest to newest.
 */
@Composable
fun LineChart(xs: List<Double>, ys: List<Double>, color: Color, height: Dp = 140.dp) {
    if (ys.size < 2 || xs.size != ys.size) return
    val axisColor = MaterialTheme.colorScheme.outlineVariant
    val minX = xs.min()
    val maxX = xs.max()
    val minY = ys.min()
    val maxY = ys.max()
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(height)
            .padding(top = 8.dp, bottom = 4.dp)
    ) {
        val pad = 8f
        val spanX = if (maxX - minX > 0.0) maxX - minX else 1.0
        val spanY = if (maxY - minY > 0.0) maxY - minY else 1.0
        val w = size.width - pad * 2
        val h = size.height - pad * 2
        fun px(x: Double) = pad + ((x - minX) / spanX * w).toFloat()
        fun py(y: Double) = pad + (h - (y - minY) / spanY * h).toFloat()

        drawLine(axisColor, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 2f)
        val order = xs.indices.sortedBy { xs[it] }
        val path = Path()
        order.forEachIndexed { n, i ->
            if (n == 0) path.moveTo(px(xs[i]), py(ys[i])) else path.lineTo(px(xs[i]), py(ys[i]))
        }
        drawPath(path, color, style = Stroke(width = 5f))
        if (order.size <= 60) order.forEach { i -> drawCircle(color, radius = 6f, center = Offset(px(xs[i]), py(ys[i]))) }
    }
}

/** One bar made of stacked parts, bottom to top. */
data class Bar(val parts: List<Pair<Double, Color>>, val label: String) {
    val total: Double get() = parts.sumOf { it.first.coerceAtLeast(0.0) }
}

@Composable
fun BarChart(bars: List<Bar>, height: Dp = 160.dp) {
    if (bars.isEmpty()) return
    val axisColor = MaterialTheme.colorScheme.outlineVariant
    val maxV = bars.maxOf { it.total }.takeIf { it > 0.0 } ?: 1.0
    Column(Modifier.fillMaxWidth()) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(height)
                .padding(top = 8.dp)
        ) {
            val slot = size.width / bars.size
            val barW = (slot * 0.65f).coerceAtMost(48f)
            bars.forEachIndexed { i, bar ->
                var top = size.height
                val x = i * slot + (slot - barW) / 2
                bar.parts.forEach { (v, c) ->
                    if (v <= 0.0) return@forEach
                    val h = (v / maxV * size.height).toFloat()
                    drawRoundRect(c, topLeft = Offset(x, top - h), size = Size(barW, h), cornerRadius = CornerRadius(4f, 4f))
                    top -= h
                }
            }
            drawLine(axisColor, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 2f)
        }
        // Labels, thinned out so they don't run together.
        val every = when {
            bars.size <= 12 -> 1
            bars.size <= 24 -> 2
            else -> (bars.size + 11) / 12
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            bars.forEachIndexed { i, bar ->
                Text(
                    if (i % every == 0) bar.label else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
fun Legend(items: List<Pair<String, Color>>) {
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        items.forEach { (label, color) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(color)
                )
                Spacer(Modifier.width(6.dp))
                Text(label, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}
