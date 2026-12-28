package com.javier.finanzas.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.javier.finanzas.data.AssetEntity
import com.javier.finanzas.data.BAsset
import com.javier.finanzas.data.BEvent
import com.javier.finanzas.data.Position
import com.javier.finanzas.data.asText
import com.javier.finanzas.domain.Brief
import com.javier.finanzas.domain.Finance
import com.javier.finanzas.ui.components.AnalystCard
import com.javier.finanzas.ui.components.EventRow
import com.javier.finanzas.ui.components.Gap
import com.javier.finanzas.ui.components.HBar
import com.javier.finanzas.ui.components.Pill
import com.javier.finanzas.ui.components.SectionCard
import com.javier.finanzas.ui.components.money
import com.javier.finanzas.ui.components.pct
import com.javier.finanzas.ui.components.pctColor
import com.javier.finanzas.ui.components.toneColor
import com.javier.finanzas.ui.theme.Down
import com.javier.finanzas.ui.theme.Muted
import com.javier.finanzas.ui.theme.Up
import com.javier.finanzas.ui.theme.Warn
import java.time.LocalDate

/** Ficha sencilla de una acción: cómo va, cuánto ganas, qué opinan los analistas y qué viene. */
@Composable
fun SimpleAsset(
    a: AssetEntity, p: Position?, b: BAsset?, brief: Brief?, events: List<BEvent>, threshold: Double, maxLoss: Double,
    deep: Boolean, onDeep: () -> Unit, onBuy: () -> Unit, today: LocalDate = Finance.today(),
) = Column {
    val held = p?.held == true
    val rec = Finance.personal(b?.signal, if (held) p!!.plPct else null, threshold, held, maxLoss)
    SectionCard("En pocas palabras") {
        Pill(rec.title, toneColor(rec.tone), bold = true)
        Gap(8)
        val txt = b?.analysis?.get("resumen_simple")?.asText()?.takeIf { it.isNotBlank() }
        Text(txt ?: brief?.title ?: "El resumen aparecerá cuando el servidor analice este valor.", style = MaterialTheme.typography.bodyLarge)
        if (txt != null && brief != null) { Gap(6); Text("Hoy: ${brief.title}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        if (b?.signal?.deteriorating == true) { Gap(8); Pill("Está empeorando: revísala", Down, bold = true) }
    }
    if (held) PositionCard(p!!, if (a.isFund) null else threshold)
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Button(onBuy, Modifier.weight(1f)) { Text(if (held) "¿Compro más?" else "¿La compro?") }
        OutlinedButton(onDeep, Modifier.weight(1f)) { Text(if (deep) "Ver sencillo" else "Análisis a fondo") }
    }
    if (events.isNotEmpty()) SectionCard("Próximas citas") { events.take(3).forEach { EventRow(it, today) } }
    b?.analysts?.let { AnalystCard(it, b.fundamentals?.currency, b.analysis?.get("opinion_analistas")?.asText()) }
}

/** Tu posición, con números grandes. */
@Composable
fun PositionCard(p: Position, threshold: Double?) = SectionCard("Tu posición") {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Stat("Tienes", money(p.value), MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
        Stat(if (p.pl >= 0) "Ganas" else "Pierdes", money(p.pl, signed = true), pctColor(p.pl), Modifier.weight(1f), pct(p.plPct, 1))
        Stat("Hoy", money(p.dayEur, signed = true), pctColor(p.dayEur), Modifier.weight(1f), pct(p.dayPct))
    }
    threshold?.takeIf { it > 0 }?.let { t ->
        Gap(12)
        HBar((p.plPct / t).toFloat(), if (p.plPct >= t) Up else if (p.plPct < 0) Down else Warn)
        Gap(4)
        Text(if (p.plPct >= t) "Has llegado a tu objetivo de +${"%.0f".format(t)} %" else "Te faltan ${com.javier.finanzas.ui.components.num(t - p.plPct, 1)} puntos para tu objetivo de +${"%.0f".format(t)} %",
            style = MaterialTheme.typography.bodySmall, color = Muted)
    }
}

@Composable
fun Stat(t: String, v: String, c: Color, modifier: Modifier, sub: String? = null) =
    Column(modifier.clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(10.dp)) {
        Text(t, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(v, style = MaterialTheme.typography.titleSmall, color = c, fontWeight = FontWeight.Bold, maxLines = 1)
        Text(sub ?: " ", style = MaterialTheme.typography.labelMedium, color = c)
    }
