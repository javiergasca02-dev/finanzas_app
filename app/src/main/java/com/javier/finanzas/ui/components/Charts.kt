package com.javier.finanzas.ui.components

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.javier.finanzas.data.PricePoint
import com.javier.finanzas.ui.theme.Down
import com.javier.finanzas.ui.theme.Muted
import com.javier.finanzas.ui.theme.Palette
import com.javier.finanzas.ui.theme.Up
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Línea horizontal (soporte, resistencia, precio medio de compra...). */
data class HLine(val value: Double, val color: Color, val label: String, val dashed: Boolean = true, val band: Pair<Double, Double>? = null)

/** Segmento entre dos instantes (línea de tendencia). Se prolonga hasta el final si extend = true. */
data class Seg(val t1: Long, val v1: Double, val t2: Long, val v2: Double, val color: Color, val label: String, val extend: Boolean = true)

/** Serie adicional (medias móviles). */
data class Overlay(val points: List<PricePoint>, val color: Color, val label: String)

/** Compra o venta tuya, dibujada sobre la línea. */
data class Marker(val index: Int, val buy: Boolean, val label: String)

private val zone = ZoneId.of("Europe/Madrid")
private val MarkBuy = Color(0xFF1F6FC4)
private val MarkSell = Color(0xFFC8482A)
private val fmtDay = DateTimeFormatter.ofPattern("dd MMM HH:mm")
private val fmtDate = DateTimeFormatter.ofPattern("dd MMM yyyy")

@Composable
fun PriceChart(
    points: List<PricePoint>,
    modifier: Modifier = Modifier,
    baseline: Double? = null,
    hLines: List<HLine> = emptyList(),
    segments: List<Seg> = emptyList(),
    overlays: List<Overlay> = emptyList(),
    markers: List<Marker> = emptyList(),
    height: Dp = 220.dp,
    intraday: Boolean = true,
    valueFmt: (Double) -> String = { eur(it) },
) {
    var sel by remember(points) { mutableStateOf<Int?>(null) }
    if (points.size < 2) {
        Box(modifier.fillMaxWidth().height(height), contentAlignment = Alignment.Center) {
            Text("Sin datos para este periodo", color = Muted)
        }
        return
    }
    val first = baseline ?: points.first().v
    val up = points.last().v >= first
    val lineCol = if (up) Up else Down
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant.toArgb()
    val gridColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)

    // rango vertical: la serie + líneas cercanas (±10%)
    var lo = points.minOf { it.v }
    var hi = points.maxOf { it.v }
    baseline?.let { lo = minOf(lo, it); hi = maxOf(hi, it) }
    val span0 = hi - lo
    hLines.forEach { l ->
        if (l.value > lo - span0 * 0.6 && l.value < hi + span0 * 0.6) { lo = minOf(lo, l.value); hi = maxOf(hi, l.value) }
    }
    if (hi - lo < 1e-9) { hi += 1; lo -= 1 }
    val pad = (hi - lo) * 0.06
    lo -= pad; hi += pad

    val times = points.map { it.t }
    fun idxOf(t: Long): Float {
        if (t <= times.first()) return 0f - (times.first() - t).toFloat() / ((times[1] - times[0]).coerceAtLeast(1)).toFloat()
        if (t >= times.last()) return (times.size - 1).toFloat()
        var a = 0
        var b = times.size - 1
        while (b - a > 1) { val m = (a + b) / 2; if (times[m] <= t) a = m else b = m }
        val f = (t - times[a]).toFloat() / (times[b] - times[a]).coerceAtLeast(1).toFloat()
        return a + f
    }

    Column(modifier) {
        // cabecera con el punto seleccionado
        val shown = sel?.let { points[it] } ?: points.last()
        val ch = (shown.v / first - 1) * 100
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(valueFmt(shown.v), fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.width(6.dp))
            Text(pct(ch), color = pctColor(ch), style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.weight(1f))
            val near = (points.size / 40).coerceAtLeast(1)
            val mark = sel?.let { i -> markers.filter { kotlin.math.abs(it.index - i) <= near }.minByOrNull { kotlin.math.abs(it.index - i) } }
            val dt = Instant.ofEpochSecond(shown.t).atZone(zone)
            Text(mark?.label ?: if (intraday) dt.format(fmtDay) else dt.format(fmtDate), color = mark?.let { if (it.buy) MarkBuy else MarkSell } ?: Muted, style = MaterialTheme.typography.bodySmall)
        }
        Canvas(
            Modifier.fillMaxWidth().height(height)
                .pointerInput(points) {
                    detectTapGestures(onPress = { o ->
                        sel = ((o.x / size.width) * (points.size - 1)).toInt().coerceIn(0, points.size - 1)
                        tryAwaitRelease(); sel = null
                    })
                }
                .pointerInput(points) {
                    detectDragGestures(
                        onDragStart = { o -> sel = ((o.x / size.width) * (points.size - 1)).toInt().coerceIn(0, points.size - 1) },
                        onDragEnd = { sel = null }, onDragCancel = { sel = null },
                    ) { change, _ -> sel = ((change.position.x / size.width) * (points.size - 1)).toInt().coerceIn(0, points.size - 1) }
                }
        ) {
            val w = size.width
            val h = size.height
            val rightPad = 4f
            fun x(i: Float) = i / (points.size - 1) * (w - rightPad)
            fun y(v: Double) = (h - ((v - lo) / (hi - lo)) * h).toFloat()
            val txt = Paint().apply { color = labelColor; textSize = 26f; isAntiAlias = true }

            // rejilla
            for (k in 1..3) {
                val yy = h * k / 4
                drawLine(gridColor, Offset(0f, yy), Offset(w, yy), 1f)
                drawContext.canvas.nativeCanvas.drawText(valueFmt(hi - (hi - lo) * k / 4), 4f, yy - 4f, txt)
            }
            val dash = PathEffect.dashPathEffect(floatArrayOf(10f, 10f))
            baseline?.let { drawLine(Muted, Offset(0f, y(it)), Offset(w, y(it)), 2f, pathEffect = dash) }

            // líneas horizontales y bandas
            hLines.forEach { l ->
                if (l.value < lo || l.value > hi) return@forEach
                l.band?.let { (a, b) ->
                    val ya = y(maxOf(a, b)); val yb = y(minOf(a, b))
                    drawRect(l.color.copy(alpha = 0.08f), Offset(0f, ya), androidx.compose.ui.geometry.Size(w, (yb - ya).coerceAtLeast(2f)))
                }
                drawLine(l.color.copy(alpha = 0.85f), Offset(0f, y(l.value)), Offset(w, y(l.value)), 2f, pathEffect = if (l.dashed) dash else null)
                val tp = Paint().apply { color = l.color.toArgb(); textSize = 24f; isAntiAlias = true; textAlign = Paint.Align.RIGHT }
                drawContext.canvas.nativeCanvas.drawText(l.label, w - 6f, y(l.value) - 6f, tp)
            }

            // líneas de tendencia
            segments.forEach { s ->
                val i1 = idxOf(s.t1); val i2 = idxOf(s.t2)
                if (i2 - i1 < 0.01f) return@forEach
                val slope = (s.v2 - s.v1) / (i2 - i1)
                val startI = maxOf(0f, i1)
                val endI = if (s.extend) (points.size - 1).toFloat() else minOf(i2, (points.size - 1).toFloat())
                val v0 = s.v1 + slope * (startI - i1)
                val v1 = s.v1 + slope * (endI - i1)
                drawLine(s.color, Offset(x(startI), y(v0)), Offset(x(endI), y(v1)), 3f, cap = StrokeCap.Round)
            }

            // medias móviles
            overlays.forEachIndexed { oi, o ->
                if (o.points.size < 2) return@forEachIndexed
                val p = Path()
                var started = false
                o.points.forEach { pt ->
                    if (pt.v < lo || pt.v > hi) return@forEach
                    val xx = x(idxOf(pt.t)); val yy = y(pt.v)
                    if (!started) { p.moveTo(xx, yy); started = true } else p.lineTo(xx, yy)
                }
                drawPath(p, o.color, style = Stroke(2f))
            }

            // serie principal
            val path = Path()
            points.forEachIndexed { i, p -> if (i == 0) path.moveTo(x(0f), y(p.v)) else path.lineTo(x(i.toFloat()), y(p.v)) }
            val fill = Path().apply { addPath(path); lineTo(x((points.size - 1).toFloat()), h); lineTo(0f, h); close() }
            drawPath(fill, Brush.verticalGradient(listOf(lineCol.copy(alpha = 0.28f), Color.Transparent)))
            drawPath(path, lineCol, style = Stroke(4f, join = StrokeJoin.Round))

            // tus compras y ventas
            markers.forEach { m ->
                val pt = points.getOrNull(m.index) ?: return@forEach
                val r = 8.dp.toPx()
                val c = Offset(x(m.index.toFloat()).coerceIn(r, w - r), y(pt.v).coerceIn(r, h - r))
                drawCircle(Color.White, r + 1.5.dp.toPx(), c)
                drawCircle(if (m.buy) MarkBuy else MarkSell, r, c)
                val mp = Paint().apply { color = android.graphics.Color.WHITE; textSize = 10.dp.toPx(); isAntiAlias = true; isFakeBoldText = true; textAlign = Paint.Align.CENTER }
                drawContext.canvas.nativeCanvas.drawText(if (m.buy) "C" else "V", c.x, c.y + 3.6.dp.toPx(), mp)
            }

            sel?.let { i ->
                val xx = x(i.toFloat())
                drawLine(Muted, Offset(xx, 0f), Offset(xx, h), 1.5f)
                drawCircle(lineCol, 9f, Offset(xx, y(points[i].v)))
            }
        }
        // leyenda
        val legend = hLines.map { it.color to it.label.substringBefore(" ") } + segments.map { it.color to it.label } + overlays.map { it.color to it.label } +
            markers.map { (if (it.buy) MarkBuy else MarkSell) to (if (it.buy) "Compra" else "Venta") }
        if (legend.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                legend.distinctBy { it.second }.take(6).forEach { (c, l) ->
                    Box(Modifier.size(8.dp).clip(CircleShape).background(c).align(Alignment.CenterVertically))
                    Spacer(Modifier.width(3.dp))
                    Text(l, style = MaterialTheme.typography.labelSmall, color = Muted)
                    Spacer(Modifier.width(8.dp))
                }
            }
        }
    }
}

/** Gráfico de anillo con la composición. */
@Composable
fun Donut(items: List<Pair<String, Double>>, modifier: Modifier = Modifier, size: Dp = 130.dp) {
    val total = items.sumOf { it.second }.takeIf { it > 0 } ?: return
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(size)) {
            var start = -90f
            items.forEachIndexed { i, (_, v) ->
                val sweep = (v / total * 360).toFloat()
                drawArc(Palette[i % Palette.size], start, sweep - 1.5f, false, style = Stroke(width = this.size.minDimension * 0.18f))
                start += sweep
            }
        }
        Spacer(Modifier.width(14.dp))
        Column {
            items.take(8).forEachIndexed { i, (name, v) ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(Palette[i % Palette.size]))
                    Spacer(Modifier.width(6.dp))
                    Text(name, style = MaterialTheme.typography.bodySmall, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
                    Spacer(Modifier.width(6.dp))
                    Text("%.1f%%".format(v / total * 100), style = MaterialTheme.typography.bodySmall, color = Muted)
                }
            }
        }
    }
}

/** Media móvil simple de una serie. */
fun sma(points: List<PricePoint>, n: Int): List<PricePoint> {
    if (points.size < n) return emptyList()
    val out = ArrayList<PricePoint>(points.size - n + 1)
    var sum = 0.0
    for (i in points.indices) {
        sum += points[i].v
        if (i >= n) sum -= points[i - n].v
        if (i >= n - 1) out.add(PricePoint(points[i].t, sum / n))
    }
    return out
}

fun dateToEpoch(d: String): Long = try {
    java.time.LocalDate.parse(d.take(10)).atStartOfDay(ZoneId.of("America/New_York")).toEpochSecond() + 16 * 3600
} catch (_: Exception) { 0L }
