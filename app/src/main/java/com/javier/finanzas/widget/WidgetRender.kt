package com.javier.finanzas.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader

/** Dibuja gráficos como imagen para los widgets (los widgets no pueden dibujar gráficos nativos). */
object WidgetRender {
    const val UP = 0xFF2EBD85.toInt()
    const val DOWN = 0xFFF6465D.toInt()
    const val MUTED = 0xFF9AA4B2.toInt()
    val PALETTE = intArrayOf(
        0xFF4C8DFF.toInt(), 0xFF2EBD85.toInt(), 0xFFF5A524.toInt(), 0xFFB46CFF.toInt(),
        0xFF22C3E6.toInt(), 0xFFF6465D.toInt(), 0xFFE7E36B.toInt(), 0xFF8D99AE.toInt(),
    )

    fun line(
        values: List<Double>, w: Int, h: Int, baseline: Double? = null,
        supports: List<Double> = emptyList(), resistances: List<Double> = emptyList(),
    ): Bitmap {
        val bmp = Bitmap.createBitmap(w.coerceAtLeast(50), h.coerceAtLeast(30), Bitmap.Config.ARGB_8888)
        if (values.size < 2) return bmp
        val c = Canvas(bmp)
        val all = values + listOfNotNull(baseline)
        var lo = all.min()
        var hi = all.max()
        // incluir niveles cercanos (±8%)
        (supports + resistances).forEach { lv -> if (lv > lo * 0.92 && lv < hi * 1.08) { lo = minOf(lo, lv); hi = maxOf(hi, lv) } }
        if (hi - lo < 1e-9) { hi += 1; lo -= 1 }
        val pad = (hi - lo) * 0.08
        lo -= pad; hi += pad
        val W = bmp.width.toFloat()
        val H = bmp.height.toFloat()
        fun x(i: Int) = i * W / (values.size - 1)
        fun y(v: Double) = (H - (v - lo) / (hi - lo) * H).toFloat()
        val up = values.last() >= (baseline ?: values.first())
        val col = if (up) UP else DOWN
        val dash = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 2f; pathEffect = DashPathEffect(floatArrayOf(8f, 8f), 0f)
        }
        baseline?.let { dash.color = MUTED; c.drawLine(0f, y(it), W, y(it), dash) }
        supports.filter { it in lo..hi }.forEach { dash.color = (UP and 0x00FFFFFF) or 0x99000000.toInt(); c.drawLine(0f, y(it), W, y(it), dash) }
        resistances.filter { it in lo..hi }.forEach { dash.color = (DOWN and 0x00FFFFFF) or 0x99000000.toInt(); c.drawLine(0f, y(it), W, y(it), dash) }
        val path = Path()
        values.forEachIndexed { i, v -> if (i == 0) path.moveTo(x(i), y(v)) else path.lineTo(x(i), y(v)) }
        val fill = Path(path).apply { lineTo(W, H); lineTo(0f, H); close() }
        c.drawPath(fill, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, 0f, H, (col and 0x00FFFFFF) or 0x55000000, Color.TRANSPARENT, Shader.TileMode.CLAMP)
        })
        c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 4f; color = col; strokeJoin = Paint.Join.ROUND
        })
        c.drawCircle(x(values.size - 1), y(values.last()), 6f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = col })
        return bmp
    }

    /** Barra apilada con la composición de la cartera. */
    fun composition(weights: List<Double>, w: Int, h: Int): Bitmap {
        val bmp = Bitmap.createBitmap(w.coerceAtLeast(50), h.coerceAtLeast(6), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val total = weights.sum().takeIf { it > 0 } ?: return bmp
        var x = 0f
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        weights.forEachIndexed { i, wt ->
            val ww = (wt / total * bmp.width).toFloat()
            p.color = PALETTE[i % PALETTE.size]
            c.drawRect(x, 0f, x + ww - 2f, bmp.height.toFloat(), p)
            x += ww
        }
        return bmp
    }
}
