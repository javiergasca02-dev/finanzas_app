package com.javier.finanzas.ui.components

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.javier.finanzas.data.BNews
import com.javier.finanzas.domain.Finance
import com.javier.finanzas.ui.theme.Down
import com.javier.finanzas.ui.theme.Info
import com.javier.finanzas.ui.theme.Muted
import com.javier.finanzas.ui.theme.Up
import com.javier.finanzas.ui.theme.Warn
import java.text.NumberFormat
import java.time.Duration
import java.time.OffsetDateTime
import java.util.Locale
import kotlin.math.abs

val ES: Locale = Locale("es", "ES")
private val eurFmt = NumberFormat.getCurrencyInstance(ES)

fun eur(v: Double?): String = v?.let { eurFmt.format(it) } ?: "—"
/** Euros sin céntimos, para textos y tarjetas pequeñas. */
fun eur0(v: Double?): String = v?.let { "%,.0f €".format(ES, it) } ?: "—"
fun eurSigned0(v: Double?): String = v?.let { (if (it >= 0) "+" else "") + eur0(it) } ?: "—"
fun eurSigned(v: Double?): String = v?.let { (if (it >= 0) "+" else "") + eurFmt.format(it) } ?: "—"
fun pct(v: Double?, dec: Int = 2): String = v?.let { "%+.${dec}f\u00a0%%".format(ES, it) } ?: "—"
fun num(v: Double?, dec: Int = 2): String = v?.let { "%,.${dec}f".format(ES, it) } ?: "—"
fun pctColor(v: Double?): Color = when { v == null -> Muted; v >= 0 -> Up; else -> Down }

fun ago(iso: String?): String {
    if (iso.isNullOrBlank()) return ""
    return try {
        val t = OffsetDateTime.parse(iso)
        val d = Duration.between(t, OffsetDateTime.now())
        when {
            d.toMinutes() < 1 -> "ahora"
            d.toMinutes() < 60 -> "hace ${d.toMinutes()} min"
            d.toHours() < 24 -> "hace ${d.toHours()} h"
            else -> "hace ${d.toDays()} d"
        }
    } catch (_: Exception) {
        iso.take(16).replace('T', ' ')
    }
}

@Composable
fun SectionCard(
    title: String? = null,
    modifier: Modifier = Modifier,
    trailing: @Composable (RowScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp).clip(RoundedCornerShape(22.dp)).then(modifier).fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        shape = RoundedCornerShape(22.dp),
    ) {
        Column(Modifier.padding(16.dp)) {
            if (title != null || trailing != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (title != null) Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    trailing?.invoke(this)
                }
                Spacer(Modifier.height(8.dp))
            }
            content()
        }
    }
}

@Composable
fun Expandable(title: String, initiallyOpen: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    var open by rememberSaveable(title) { mutableStateOf(initiallyOpen) }
    Column {
        Row(Modifier.fillMaxWidth().clickable { open = !open }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            Icon(if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null)
        }
        AnimatedVisibility(open) { Column { content() } }
    }
}

@Composable
fun KV(k: String, v: String, color: Color = Color.Unspecified, hint: String? = null) {
    Column(Modifier.padding(vertical = 3.dp)) {
        Row {
            Text(k, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Text(v, color = color, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        }
        hint?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Muted) }
    }
}

@Composable
fun Pill(text: String, color: Color, modifier: Modifier = Modifier, bold: Boolean = false) {
    Box(modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.16f)).padding(horizontal = 8.dp, vertical = 3.dp)) {
        Text(text, color = color, fontSize = 11.sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
    }
}

fun verificationInfo(v: String): Triple<String, String, Color> = when (v) {
    "oficial" -> Triple("🏛", "Oficial", Up)
    "confirmado" -> Triple("✅", "Confirmado", Up)
    "rumor" -> Triple("⚠️", "Rumor / sin confirmar", Warn)
    else -> Triple("❔", "Una sola fuente", Info)
}

fun toneColor(t: Finance.Tone): Color = when (t) {
    Finance.Tone.POSITIVE -> Up
    Finance.Tone.NEGATIVE -> Down
    Finance.Tone.CAUTION -> Warn
    Finance.Tone.NEUTRAL -> Info
}

fun actionColor(a: String?): Color = when (a) { "comprar" -> Up; "vender" -> Down; else -> Info }

val CATEGORY_ES = mapOf(
    "resultados" to "Resultados", "analistas" to "Analistas", "regulacion" to "Regulación",
    "figura_publica" to "Figura pública", "cadena_suministro" to "Cadena de suministro", "competencia" to "Competencia",
    "macro" to "Macro", "producto" to "Producto", "tecnico" to "Técnico", "operaciones_corporativas" to "Operación corporativa",
    "legal" to "Legal", "otro" to "Otros",
)

@Composable
fun NewsCard(n: BNews, nameFor: (String) -> String = { it }) {
    val ctx = LocalContext.current
    var open by rememberSaveable(n.id) { mutableStateOf(false) }
    val (icon, label, col) = verificationInfo(n.verification)
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Pill("$icon $label", col)
            n.impact?.let {
                val s = n.sentiment ?: 0.0
                val impCol = when { it != "alto" -> Muted; s > 0.15 -> Up; s < -0.15 -> Down; else -> Warn }
                Pill("Impacto $it", impCol, bold = it == "alto")
            }
            n.category?.let { Pill(CATEGORY_ES[it] ?: it, Info) }
        }
        Spacer(Modifier.height(6.dp))
        Text(n.summary ?: n.title, style = MaterialTheme.typography.bodyLarge, fontWeight = if (n.impact == "alto") FontWeight.SemiBold else FontWeight.Normal,
            modifier = Modifier.clickable { open = !open })
        n.warning?.let {
            Spacer(Modifier.height(6.dp))
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Warn.copy(alpha = 0.15f)).padding(8.dp)) {
                Text(it, color = Warn, style = MaterialTheme.typography.bodySmall)
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            val tick = n.tickers.joinToString { nameFor(it) }
            Text(listOfNotNull(tick.ifBlank { null }, n.relation?.let { "relación $it" }, ago(n.published)).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = Muted, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            n.sentiment?.let { s -> Text(if (s > 0.15) "▲ positiva" else if (s < -0.15) "▼ negativa" else "• neutra", color = pctColor(if (abs(s) < 0.15) null else s), fontSize = 11.sp) }
        }
        AnimatedVisibility(open) {
            Column {
                Spacer(Modifier.height(6.dp))
                if (n.summary != null && n.summary != n.title) Text("Titular original: ${n.title}", style = MaterialTheme.typography.bodySmall, color = Muted)
                n.why?.takeIf { it.isNotBlank() }?.let {
                    Spacer(Modifier.height(4.dp)); Text("Por qué importa: $it", style = MaterialTheme.typography.bodyMedium)
                }
                if (n.figures.isNotEmpty()) Text("Figuras: ${n.figures.joinToString()}", style = MaterialTheme.typography.bodySmall)
                n.verificationText?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = col) }
                Spacer(Modifier.height(4.dp))
                Text("Fuentes (${n.sources.size}):", style = MaterialTheme.typography.labelMedium)
                n.sources.forEach { s ->
                    Text("• ${s.name} (${tierEs(s.tier)}) ↗", color = Info, style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(vertical = 2.dp).clickable {
                            if (s.url.startsWith("https://") || s.url.startsWith("http://")) runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(s.url))) }
                        })
                }
                n.classifiedBy?.let { Text("Clasificado por: $it", style = MaterialTheme.typography.labelSmall, color = Muted) }
            }
        }
        if (!open) Text("Toca para ver fuentes y explicación", style = MaterialTheme.typography.labelSmall, color = Muted)
    }
}

fun tierEs(t: String) = when (t) {
    "oficial" -> "oficial"; "alta" -> "fiabilidad alta"; "media" -> "fiabilidad media"; "red_social" -> "red social"; else -> "fiabilidad baja"
}

@Composable
fun ChipsRow(options: List<String>, selected: String, onSelect: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { o -> FilterChip(selected = o == selected, onClick = { onSelect(o) }, label = { Text(o) }) }
    }
}

@Composable
fun Disclaimer() {
    Text(
        "Información orientativa generada automáticamente a partir de datos públicos. No es asesoramiento financiero: " +
            "comprueba las fuentes y decide tú.",
        style = MaterialTheme.typography.labelSmall, color = Muted, modifier = Modifier.padding(16.dp),
    )
}

@Composable
fun HBar(fraction: Float, color: Color, modifier: Modifier = Modifier) {
    Box(modifier.height(8.dp).fillMaxWidth().clip(RoundedCornerShape(4.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(8.dp).clip(RoundedCornerShape(4.dp)).background(color))
    }
}

@Composable
fun Gap(h: Int = 8) = Spacer(Modifier.height(h.dp))

@Composable
fun HGap(w: Int = 8) = Spacer(Modifier.width(w.dp))
