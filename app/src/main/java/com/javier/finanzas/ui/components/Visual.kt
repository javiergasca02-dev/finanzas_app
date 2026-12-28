package com.javier.finanzas.ui.components

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.javier.finanzas.data.BAnalystCounts
import com.javier.finanzas.data.BEvent
import com.javier.finanzas.data.BScore
import com.javier.finanzas.data.PricePoint
import com.javier.finanzas.ui.theme.Coral
import com.javier.finanzas.ui.theme.Down
import com.javier.finanzas.ui.theme.Grape
import com.javier.finanzas.ui.theme.Muted
import com.javier.finanzas.ui.theme.Palette
import com.javier.finanzas.ui.theme.Sky
import com.javier.finanzas.ui.theme.Sun
import com.javier.finanzas.ui.theme.Teal
import com.javier.finanzas.ui.theme.Up
import com.javier.finanzas.ui.theme.Warn
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Si está activo, las cantidades en euros se ocultan (botón del ojo en Inicio). */
val LocalHide = compositionLocalOf { false }

@Composable
fun money(v: Double?, cents: Boolean = true, signed: Boolean = false): String = when {
    LocalHide.current -> "•••• €"
    signed -> if (cents) eurSigned(v) else eurSigned0(v)
    else -> if (cents) eur(v) else eur0(v)
}

/** Círculo de color con las iniciales; el color es siempre el mismo para el mismo valor. */
@Composable
fun Avatar(name: String, key: String, size: Dp = 42.dp) {
    val c = Palette[abs(key.hashCode()) % (Palette.size - 1)]
    val words = name.split(" ", "&", "-").filter { it.isNotBlank() && it.first().isLetterOrDigit() }
    val txt = if (words.size >= 2) "${words[0].first()}${words[1].first()}" else name.take(2)
    Box(Modifier.size(size).clip(RoundedCornerShape(size * 0.34f)).background(c.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
        Text(txt.uppercase(), color = c, fontWeight = FontWeight.Bold, fontSize = (size.value * 0.36f).sp)
    }
}

/** Línea pequeña sin ejes. */
@Composable
fun Spark(values: List<Double>, color: Color, modifier: Modifier = Modifier, fill: Boolean = false, width: Float = 4f, baseline: Double? = null) {
    Canvas(modifier) {
        if (values.size < 2) return@Canvas
        val lo = minOf(values.min(), baseline ?: Double.MAX_VALUE)
        val hi = maxOf(values.max(), baseline ?: -Double.MAX_VALUE).let { if (it - lo < 1e-9) lo + 1 else it }
        val pad = width * 1.5f
        fun x(i: Int) = i * (size.width - 2 * pad) / (values.size - 1) + pad
        fun y(v: Double) = (size.height - pad - (v - lo) / (hi - lo) * (size.height - 2 * pad)).toFloat()
        val p = Path().apply { values.forEachIndexed { i, v -> if (i == 0) moveTo(x(0), y(v)) else lineTo(x(i), y(v)) } }
        if (fill) {
            val f = Path().apply { addPath(p); lineTo(x(values.size - 1), size.height); lineTo(x(0), size.height); close() }
            drawPath(f, Brush.verticalGradient(listOf(color.copy(alpha = 0.35f), Color.Transparent)))
        }
        baseline?.let { drawLine(color.copy(alpha = 0.45f), Offset(0f, y(it)), Offset(size.width, y(it)), 2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f))) }
        drawPath(p, color, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawCircle(color, width * 1.4f, Offset(x(values.size - 1), y(values.last())))
    }
}

/** Anillo con texto en el centro y leyenda debajo o al lado. */
@Composable
fun Ring(items: List<Pair<String, Double>>, center: String, sub: String, modifier: Modifier = Modifier, size: Dp = 168.dp) {
    val total = items.sumOf { it.second }
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size)) {
            val w = this.size.minDimension * 0.15f
            var start = -90f
            items.forEachIndexed { i, (_, v) ->
                val sweep = if (total > 0) (v / total * 360).toFloat() else 0f
                drawArc(Palette[i % Palette.size], start + 1f, (sweep - 2f).coerceAtLeast(0.6f), false,
                    topLeft = Offset(w / 2, w / 2), size = Size(this.size.width - w, this.size.height - w), style = Stroke(w))
                start += sweep
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(center, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(sub, style = MaterialTheme.typography.labelSmall, color = Muted, textAlign = TextAlign.Center)
        }
    }
}

/** Fila con nombre, barra de color y porcentaje. */
@Composable
fun ShareRow(name: String, pct: Double, max: Double, color: Color, trailing: String? = null) {
    Column(Modifier.padding(vertical = 5.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(color))
            HGap(8)
            Text(name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            trailing?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Muted); HGap(8) }
            Text("%.1f %%".format(ES, pct), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        }
        Gap(4)
        HBar((pct / max.coerceAtLeast(0.01)).toFloat(), color)
    }
}

/** Medidor semicircular de 0 a 100. */
@Composable
fun Gauge(score: Int, label: String, modifier: Modifier = Modifier) {
    val track = MaterialTheme.colorScheme.surfaceVariant
    val col = scoreColor(score)
    Box(modifier.width(150.dp).height(92.dp), contentAlignment = Alignment.BottomCenter) {
        Canvas(Modifier.width(150.dp).height(150.dp).align(Alignment.TopCenter)) {
            val w = 30f
            val s = Size(size.width - w, (size.width - w))
            drawArc(track, 180f, 180f, false, Offset(w / 2, w / 2), s, style = Stroke(w, cap = StrokeCap.Round))
            drawArc(col, 180f, 180f * score.coerceIn(3, 100) / 100f, false, Offset(w / 2, w / 2), s, style = Stroke(w, cap = StrokeCap.Round))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("$score", style = MaterialTheme.typography.headlineMedium, color = col)
            Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
        }
    }
}

fun scoreColor(s: Int): Color = when { s >= 62 -> Up; s >= 42 -> Warn; else -> Down }

/** Reparto de recomendaciones: de compra fuerte a venta fuerte. */
@Composable
fun AnalystBar(c: BAnalystCounts) {
    val parts = listOf(
        Triple("Comprar", c.strongBuy + c.buy, Up), Triple("Mantener", c.hold, Sun), Triple("Vender", c.sell + c.strongSell, Down),
    )
    Row(Modifier.fillMaxWidth().height(14.dp).clip(RoundedCornerShape(7.dp)), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        parts.filter { it.second > 0 }.forEach { (_, n, col) -> Box(Modifier.weight(n.toFloat()).fillMaxHeight().background(col)) }
    }
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        parts.forEach { (t, n, col) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(col)); HGap(4)
                Text("$t $n", style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

/** Precio actual frente al rango de objetivos de los analistas. */
@Composable
fun TargetRange(low: Double, mid: Double, high: Double, price: Double, ccy: String) {
    val line = MaterialTheme.colorScheme.surfaceVariant
    val ink = MaterialTheme.colorScheme.onSurface
    val lo = minOf(low, price)
    val hi = maxOf(high, price)
    Column {
        Canvas(Modifier.fillMaxWidth().height(64.dp)) {
            val pad = 14f
            fun x(v: Double) = (pad + (v - lo) / (hi - lo).coerceAtLeast(1e-6) * (size.width - 2 * pad)).toFloat()
            val y = size.height / 2
            drawLine(line, Offset(x(lo), y), Offset(x(hi), y), 16f, StrokeCap.Round)
            drawLine(Teal.copy(alpha = 0.45f), Offset(x(low), y), Offset(x(high), y), 16f, StrokeCap.Round)
            fun label(v: Double, t: String, above: Boolean, c: Color) {
                val p = Paint().apply {
                    color = c.toArgb(); textSize = 11.sp.toPx(); isAntiAlias = true; typeface = Typeface.DEFAULT_BOLD
                    textAlign = when { x(v) < size.width * 0.2f -> Paint.Align.LEFT; x(v) > size.width * 0.8f -> Paint.Align.RIGHT; else -> Paint.Align.CENTER }
                }
                drawContext.canvas.nativeCanvas.drawText(t, x(v), if (above) y - 24f else y + 24f + 11.sp.toPx() * 0.8f, p)
            }
            drawCircle(Teal, 13f, Offset(x(mid), y))
            drawCircle(Color.White, 15f, Offset(x(price), y)); drawCircle(Coral, 11f, Offset(x(price), y))
            label(mid, "Objetivo ${num(mid, 0)}", true, Teal)
            label(price, "Ahora ${num(price, 0)}", false, Coral)
        }
        Row(Modifier.fillMaxWidth()) {
            Text("Mín. ${num(low, 0)} $ccy", style = MaterialTheme.typography.labelSmall, color = Muted, modifier = Modifier.weight(1f))
            Text("Máx. ${num(high, 0)} $ccy", style = MaterialTheme.typography.labelSmall, color = ink.copy(alpha = 0.6f))
        }
    }
}

/** Radar con las notas de «antes de comprar». */
@Composable
fun Radar(scores: List<BScore>, modifier: Modifier = Modifier) {
    val grid = MaterialTheme.colorScheme.outlineVariant
    val ink = MaterialTheme.colorScheme.onSurface
    Canvas(modifier) {
        val n = scores.size
        if (n < 3) return@Canvas
        val r = size.minDimension / 2 * 0.70f
        fun pt(i: Int, f: Float): Offset {
            val a = -PI / 2 + 2 * PI * i / n
            return Offset(center.x + (cos(a) * r * f).toFloat(), center.y + (sin(a) * r * f).toFloat())
        }
        fun poly(f: (Int) -> Float) = Path().apply { for (i in 0 until n) pt(i, f(i)).let { if (i == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) }; close() }
        listOf(0.25f, 0.5f, 0.75f, 1f).forEach { f -> drawPath(poly { f }, grid, style = Stroke(2f)) }
        for (i in 0 until n) drawLine(grid, center, pt(i, 1f), 2f)
        val shape = poly { scores[it].score.coerceIn(6, 100) / 100f }
        drawPath(shape, Teal.copy(alpha = 0.28f))
        drawPath(shape, Teal, style = Stroke(5f, join = StrokeJoin.Round))
        val p = Paint().apply { textSize = 12.sp.toPx(); isAntiAlias = true; color = ink.toArgb(); typeface = Typeface.DEFAULT_BOLD }
        for (i in 0 until n) {
            drawCircle(scoreColor(scores[i].score), 9f, pt(i, scores[i].score.coerceIn(6, 100) / 100f))
            val o = pt(i, 1.16f)
            p.textAlign = when { o.x < center.x - 8 -> Paint.Align.RIGHT; o.x > center.x + 8 -> Paint.Align.LEFT; else -> Paint.Align.CENTER }
            val dy = when { o.y < center.y - r * 0.9f -> 0f; o.y > center.y + r * 0.9f -> 12.sp.toPx() * 0.8f; else -> 12.sp.toPx() * 0.35f }
            drawContext.canvas.nativeCanvas.drawText(scores[i].name, o.x, o.y + dy, p)
        }
    }
}

/** Valor de la cartera (área), dinero puesto (línea a trazos) y, opcional, el S&P 500. Puntos en compras y ventas. */
@Composable
fun EvolutionChart(
    value: List<PricePoint>, invested: List<PricePoint>, index: List<PricePoint>,
    buys: List<Long>, sells: List<Long>, modifier: Modifier = Modifier, height: Dp = 220.dp,
) {
    if (value.size < 2) return
    val grid = MaterialTheme.colorScheme.outlineVariant
    val lab = MaterialTheme.colorScheme.onSurfaceVariant.toArgb()
    val hide = LocalHide.current
    val ink = MaterialTheme.colorScheme.onSurface
    Column(modifier) {
        Canvas(Modifier.fillMaxWidth().height(height)) {
            val all = value.map { it.v } + invested.map { it.v } + index.map { it.v }
            var lo = all.min()
            var hi = all.max()
            val pad = ((hi - lo) * 0.08).coerceAtLeast(hi * 0.02 + 0.01)
            lo = (lo - pad).coerceAtLeast(0.0); hi += pad
            val t0 = value.first().t
            val t1 = value.last().t
            fun x(t: Long) = ((t - t0).toDouble() / (t1 - t0).coerceAtLeast(1) * size.width).toFloat()
            fun y(v: Double) = (size.height - (v - lo) / (hi - lo) * size.height).toFloat()
            fun path(ps: List<PricePoint>) = Path().apply { ps.forEachIndexed { i, p -> if (i == 0) moveTo(x(p.t), y(p.v)) else lineTo(x(p.t), y(p.v)) } }
            val tp = Paint().apply { color = lab; textSize = 10.sp.toPx(); isAntiAlias = true }
            for (k in 1..3) {
                val yy = size.height * k / 4
                drawLine(grid, Offset(0f, yy), Offset(size.width, yy), 1.5f)
                if (!hide) drawContext.canvas.nativeCanvas.drawText(eur0(hi - (hi - lo) * k / 4), 2f, yy - 6f, tp)
            }
            val vp = path(value)
            drawPath(Path().apply { addPath(vp); lineTo(x(t1), size.height); lineTo(x(t0), size.height); close() },
                Brush.verticalGradient(listOf(Teal.copy(alpha = 0.35f), Color.Transparent)))
            if (index.size > 1) drawPath(path(index), Grape, style = Stroke(3.5f, join = StrokeJoin.Round))
            drawPath(path(invested), ink.copy(alpha = 0.55f), style = Stroke(3.5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 9f))))
            drawPath(vp, Teal, style = Stroke(6f, join = StrokeJoin.Round, cap = StrokeCap.Round))
            fun dots(ts: List<Long>, c: Color) = ts.filter { it in (t0 - 86400)..(t1 + 86400) }.forEach { t ->
                val v = value.minBy { abs(it.t - t) }
                drawCircle(Color.White, 11f, Offset(x(v.t), y(v.v))); drawCircle(c, 8f, Offset(x(v.t), y(v.v)))
            }
            dots(buys, Sky); dots(sells, Coral)
        }
        val f = DateTimeFormatter.ofPattern("MMM yy", ES)
        fun d(t: Long) = Instant.ofEpochSecond(t).atZone(ZoneId.of("Europe/Madrid")).format(f)
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(d(value.first().t), style = MaterialTheme.typography.labelSmall, color = Muted)
            Text(d(value.last().t), style = MaterialTheme.typography.labelSmall, color = Muted)
        }
    }
}

@Composable
fun LegendDot(color: Color, text: String) = Row(verticalAlignment = Alignment.CenterVertically) {
    Box(Modifier.size(9.dp).clip(CircleShape).background(color)); HGap(5)
    Text(text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

// ------------------------------------------------------------------ agenda
fun eventStyle(type: String): Pair<Color, String> = when (type) {
    "resultados" -> Sky to "Resultados"
    "dividendo" -> Up to "Dividendo"
    "banco_central" -> Grape to "Tipos de interés"
    "festivo" -> Muted to "Festivo"
    else -> Warn to "Economía"
}

private val dayFmt = DateTimeFormatter.ofPattern("EEE", ES)

/** Cita con su bloque de fecha a la izquierda. */
@Composable
fun EventRow(e: BEvent, today: LocalDate, compact: Boolean = false, showDate: Boolean = true) {
    val d = runCatching { LocalDate.parse(e.date) }.getOrNull() ?: return
    val (col, label) = eventStyle(e.type)
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        if (showDate) {
            Column(Modifier.width(46.dp).clip(RoundedCornerShape(14.dp)).background(col.copy(alpha = 0.15f)).padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Text(if (d == today) "HOY" else d.format(dayFmt).uppercase().take(3), fontSize = 10.sp, fontWeight = FontWeight.Bold, color = col)
                Text("${d.dayOfMonth}", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = col, lineHeight = 20.sp)
            }
        } else Box(Modifier.width(5.dp).height(40.dp).clip(CircleShape).background(col))
        HGap(12)
        Column(Modifier.weight(1f)) {
            Text(e.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            Text(listOfNotNull(label, e.time?.let { "$it h" }, if (e.estimate) "fecha estimada" else null,
                when (e.role) { "cartera" -> "la tienes"; "favorito" -> "favorita"; "fondo" -> "en tu fondo"; else -> null }).joinToString(" · "),
                style = MaterialTheme.typography.labelMedium, color = col)
            if (!compact && e.detail.isNotBlank()) Text(e.detail, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

@Composable
fun SectionTitle(t: String, action: String? = null, onAction: () -> Unit = {}) =
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 14.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(t, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
        action?.let { androidx.compose.material3.TextButton(onAction) { Text(it) } }
    }
