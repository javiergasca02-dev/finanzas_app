package com.javier.finanzas.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.javier.finanzas.data.BAnalysts
import com.javier.finanzas.ui.theme.Down
import com.javier.finanzas.ui.theme.Muted
import com.javier.finanzas.ui.theme.Up
import com.javier.finanzas.ui.theme.Warn

/** Qué opinan los analistas y cuánto fiarse. */
@Composable
fun AnalystCard(a: BAnalysts, currency: String?, aiOpinion: String? = null) {
    SectionCard("Qué opinan los analistas") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Gauge(a.score, a.label)
            HGap(14)
            Column(Modifier.weight(1f)) {
                Text("${a.n} analistas", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                a.upsidePct?.let {
                    Text("${pct(it, 0)} hasta el precio que calculan", style = MaterialTheme.typography.bodySmall, color = pctColor(it))
                }
                Gap(4)
                Pill("Fiabilidad ${a.trust}", when (a.trust) { "alta" -> Up; "media" -> Warn; else -> Down })
            }
        }
        a.counts?.let { Gap(12); AnalystBar(it) }
        if (a.targetLow != null && a.targetHigh != null && a.price != null && (a.targetRef ?: a.targetMean) != null) {
            Gap(10); TargetRange(a.targetLow, a.targetRef ?: a.targetMean!!, a.targetHigh, a.price, currency ?: "")
        }
        aiOpinion?.takeIf { it.isNotBlank() }?.let { Gap(10); Text(it, style = MaterialTheme.typography.bodyMedium) }
        Gap(8)
        a.pros.forEach { Point("+", it, Up) }
        a.cons.forEach { Point("−", it, Down) }
        if (a.changes.isNotEmpty()) Expandable("Últimos cambios (${a.changes.size})") {
            a.changes.forEach { c ->
                Column(Modifier.padding(vertical = 4.dp)) {
                    Row {
                        Text(c.firm, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        Text(c.date.split("-").let { if (it.size == 3) "${it[2]}/${it[1]}" else c.date }, style = MaterialTheme.typography.labelSmall, color = Muted)
                    }
                    val col = when (c.action) { "mejora" -> Up; "rebaja" -> Down; else -> MaterialTheme.colorScheme.onSurfaceVariant }
                    val tgt = c.target?.let { t -> " · objetivo " + (c.priorTarget?.takeIf { it != t }?.let { "${num(it, 0)} → " } ?: "") + num(t, 0) } ?: ""
                    Text("${c.action} «${c.grade}»$tgt", style = MaterialTheme.typography.bodySmall, color = col)
                }
            }
        }
        if (a.note.isNotBlank()) Expandable("¿Cómo se calcula esta nota?") { Text(a.note, style = MaterialTheme.typography.bodySmall, color = Muted) }
    }
}

@Composable
fun Point(sign: String, text: String, color: androidx.compose.ui.graphics.Color) = Row(Modifier.padding(vertical = 2.dp)) {
    Text(sign, color = color, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
    HGap(8)
    Text(text, style = MaterialTheme.typography.bodyMedium)
}
