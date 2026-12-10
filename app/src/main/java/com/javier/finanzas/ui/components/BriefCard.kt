package com.javier.finanzas.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.javier.finanzas.data.BNews
import com.javier.finanzas.domain.Brief
import com.javier.finanzas.ui.theme.Muted
import kotlin.math.abs

/** Tarjeta "qué ha pasado hoy" de un fondo o acción. Tocar para ver el porqué, consecuencias y noticias clave. */
@Composable
fun BriefCard(
    b: Brief,
    nameFor: (String) -> String = { it },
    initiallyOpen: Boolean = false,
    showHeader: Boolean = true,
    onOpenDetail: (() -> Unit)? = null,
) {
    var open by rememberSaveable(b.key) { mutableStateOf(initiallyOpen) }
    SectionCard(modifier = Modifier.clickable { open = !open }) {
        if (showHeader) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Pill((if ((b.changePct ?: 0.0) >= 0) "▲ " else "▼ ") + pct(b.changePct), pctColor(b.changePct), bold = true)
                Spacer(Modifier.width(8.dp))
                Text(b.name, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.weight(1f))
                if (b.weightPct > 0) Text("%.0f%% de tu dinero".format(b.weightPct), style = MaterialTheme.typography.labelSmall, color = Muted)
            }
            Gap(6)
        }
        Text((if (b.hasWarning) "⚠️ " else "") + b.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
        if (!open) {
            Text(
                if (b.news.isEmpty()) "Sin noticias relevantes · toca para detalles" else "${b.news.size} noticias · toca para ver por qué y qué puede implicar",
                style = MaterialTheme.typography.labelSmall, color = Muted, modifier = Modifier.padding(top = 4.dp),
            )
        }
        AnimatedVisibility(open) {
            Column {
                b.why?.let { Gap(8); Label("Por qué"); Text(it, style = MaterialTheme.typography.bodyMedium) }
                if (b.drivers.isNotEmpty()) {
                    Gap(8); Label("Empresas que más lo mueven hoy")
                    b.drivers.forEach { d ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                            Text(d.name, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f), maxLines = 1)
                            Text("${pct(d.returnPct)} → ${"%+.2f".format(d.contributionPts ?: 0.0)} pts",
                                style = MaterialTheme.typography.bodySmall, color = pctColor(d.contributionPts))
                        }
                    }
                }
                b.consequences?.let { Gap(8); Label("Posibles consecuencias"); Text(it, style = MaterialTheme.typography.bodyMedium) }
                if (b.watch.isNotEmpty()) {
                    Gap(8); Label("Qué vigilar")
                    b.watch.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
                }
                // Si el movimiento es pequeño, solo las noticias realmente relevantes
                val small = abs(b.changePct ?: 0.0) < 1.0
                val shown: List<BNews> = b.keyNews.filter { !small || it.score >= 1.0 }.take(if (small) 2 else 3)
                if (shown.isNotEmpty()) {
                    Gap(8); Label("Noticias clave (de más a menos importante)")
                }
                shown.forEach { n -> NewsCard(n, nameFor) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    b.generatedBy?.let { Text("Redactado por $it", style = MaterialTheme.typography.labelSmall, color = Muted, modifier = Modifier.weight(1f)) }
                        ?: Spacer(Modifier.weight(1f))
                    onOpenDetail?.let { TextButton(it) { Text(if (b.news.size > shown.size) "Ver todo (${b.news.size}) →" else "Ver ficha →") } }
                }
            }
        }
    }
}

@Composable
private fun Label(t: String) = Text(t, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
