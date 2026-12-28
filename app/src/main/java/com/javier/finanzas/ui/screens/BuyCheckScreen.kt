package com.javier.finanzas.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.javier.finanzas.data.BackendOutput
import com.javier.finanzas.data.Position
import com.javier.finanzas.data.asText
import com.javier.finanzas.domain.Finance
import com.javier.finanzas.domain.Insights
import com.javier.finanzas.ui.AppViewModel
import com.javier.finanzas.ui.components.AnalystCard
import com.javier.finanzas.ui.components.Disclaimer
import com.javier.finanzas.ui.components.Expandable
import com.javier.finanzas.ui.components.Gap
import com.javier.finanzas.ui.components.HBar
import com.javier.finanzas.ui.components.HGap
import com.javier.finanzas.ui.components.KV
import com.javier.finanzas.ui.components.Pill
import com.javier.finanzas.ui.components.Point
import com.javier.finanzas.ui.components.Radar
import com.javier.finanzas.ui.components.SectionCard
import com.javier.finanzas.ui.components.eur
import com.javier.finanzas.ui.components.num
import com.javier.finanzas.ui.components.pct
import com.javier.finanzas.ui.components.pctColor
import com.javier.finanzas.ui.components.scoreColor
import com.javier.finanzas.ui.theme.Info
import com.javier.finanzas.ui.theme.Muted
import com.javier.finanzas.ui.theme.Up
import com.javier.finanzas.ui.theme.Warn
import java.time.LocalDate
import java.time.temporal.ChronoUnit

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BuyCheckScreen(vm: AppViewModel, id: Long, onBack: () -> Unit, onDetail: () -> Unit) {
    val positions by vm.positions.collectAsState()
    val backend by vm.backend.collectAsState()
    val analyzing by vm.analyzing.collectAsState()
    val p = positions.firstOrNull { it.asset.id == id }
    Scaffold(topBar = {
        TopAppBar(
            title = { Text("Antes de comprar") },
            navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Atrás") } },
            actions = { TextButton(onDetail) { Text("Ficha") } },
        )
    }) { pad ->
        if (p == null) Text("Cargando…", Modifier.padding(pad).padding(24.dp)) else Box(Modifier.padding(pad)) { BuyCheckContent(p, positions, backend, analyzing = p.asset.backendSymbol in analyzing,
            onKeep = { vm.saveAsset(p.asset.copy(role = com.javier.finanzas.data.Role.FAVORITE)); vm.toast("Guardada en favoritas") },
            onRemove = { onBack(); vm.deleteAsset(p.asset) }, onRetry = { vm.lookup(p.asset.symbol, p.asset.name, p.asset.exchange) {} }) }
    }
}

@Composable
fun BuyCheckContent(p: Position, positions: List<Position>, backend: BackendOutput?, today: LocalDate = Finance.today(),
    analyzing: Boolean = false, onKeep: () -> Unit = {}, onRemove: () -> Unit = {}, onRetry: () -> Unit = {}) {
    val b = backend?.assets?.get(p.asset.backendSymbol)
    var amount by rememberSaveable { mutableStateOf("500") }
    val eurAmount = amount.replace(',', '.').toDoubleOrNull() ?: 0.0
    val scores = b?.scorecard.orEmpty()
    val (verdict, avg) = Insights.verdict(scores)
    val impact = Insights.buyImpact(p, positions, backend, eurAmount)
    val f = b?.fundamentals
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            SectionCard {
                Text(p.asset.name, style = MaterialTheme.typography.headlineSmall)
                Text("${eur(p.quote?.priceEur)}  ${pct(p.quote?.totalPct)} hoy", color = pctColor(p.quote?.totalPct), style = MaterialTheme.typography.bodyLarge)
                Gap(10)
                if (scores.size >= 3) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Pill(verdict.title, scoreColor(avg), bold = true); HGap(8)
                        Text("nota media $avg/100", style = MaterialTheme.typography.bodySmall, color = Muted)
                    }
                    Radar(scores, Modifier.fillMaxWidth().height(250.dp))
                    scores.sortedByDescending { it.score }.forEach { s ->
                        Column(Modifier.padding(vertical = 5.dp)) {
                            Row {
                                Text(s.name, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                Text("${s.score}", fontWeight = FontWeight.Bold, color = scoreColor(s.score))
                            }
                            HBar(s.score / 100f, scoreColor(s.score))
                            Text(s.text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 3.dp))
                        }
                    }
                } else if (analyzing) {
                    Text("Analizando…", style = MaterialTheme.typography.titleMedium)
                    Gap(8)
                    androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth())
                    Gap(8)
                    Text("Reúno precios, cuentas, analistas y noticias. Suele tardar unos minutos; puedes salir y te aviso cuando esté.", color = Muted, style = MaterialTheme.typography.bodyMedium)
                } else {
                    Text(if (b != null) "No hay datos suficientes para puntuarla (pasa con empresas muy pequeñas o ETF)." else "Todavía no está analizada.", color = Muted)
                    if (b == null) { Gap(8); androidx.compose.material3.Button(onRetry) { Text("Analizar ahora") } }
                }
                if (p.asset.isLookup) {
                    Gap(12)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.FilledTonalButton(onKeep) { Text("Guardar en favoritas") }
                        TextButton(onRemove) { Text("Quitar") }
                    }
                    Text("Es una consulta: ${lookupLeft(p.asset.lookupMsLeft)}.", style = MaterialTheme.typography.labelMedium, color = Muted)
                }
            }
        }
        b?.analysis?.get("resumen_simple")?.asText()?.takeIf { it.isNotBlank() }?.let { t ->
            item {
                SectionCard("En pocas palabras") {
                    Text(t, style = MaterialTheme.typography.bodyLarge)
                    b.analysis["riesgos"]?.asText()?.takeIf { it.isNotBlank() }?.let { Gap(8); Text("Riesgos: $it", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
        }
        val alerts = warnings(p, positions, backend, impact, today)
        if (alerts.isNotEmpty()) item { SectionCard("Ten en cuenta") { alerts.forEach { (ok, t) -> Point(if (ok) "+" else "!", t, if (ok) Up else Warn) } } }
        item {
            SectionCard("¿Cuánto comprarías?") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("100", "250", "500", "1000").forEach { v -> FilterChip(amount == v, { amount = v }, { Text("$v €") }) }
                }
                OutlinedTextField(amount, { amount = it }, Modifier.fillMaxWidth(), label = { Text("Otra cantidad (€)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                impact?.takeIf { eurAmount > 0 }?.let { i ->
                    Gap(8)
                    KV("Participaciones", num(i.units, 3))
                    KV("Pesaría en tu cartera", "${num(i.weightBefore, 1)} % → ${num(i.weightAfter, 1)} %", if (i.weightAfter > 20) Warn else Info)
                    i.sector?.let { KV(it, "${num(i.sectorBefore, 1)} % → ${num(i.sectorAfter, 1)} %", if (i.sectorAfter > 40) Warn else Info) }
                    KV("Tu precio medio", (i.avgBefore?.let { "${eur(it)} → " } ?: "") + eur(i.avgAfter))
                }
            }
        }
        b?.analysts?.let { an -> item { AnalystCard(an, f?.currency, b.analysis?.get("opinion_analistas")?.asText()) } }
        if (f != null) item {
            SectionCard {
                Expandable("Más valores") {
                    b.dataSymbol?.takeIf { it != p.asset.backendSymbol }?.let { KV("Cuentas y analistas de", it, hint = "Cotización principal de la empresa") }
                    KV("PER", num(f.pe, 1), hint = "Años de beneficio que pagas")
                    KV("PER futuro", num(f.forwardPe, 1), hint = "Con los beneficios que se esperan")
                    KV("PEG", num(f.peg), hint = "Menos de 1, barato para lo que crece; más de 2, caro")
                    KV("Precio / valor contable", num(f.priceToBook, 1))
                    f.profitMargin?.let { KV("Margen de beneficio", "${num(it * 100, 1)} %") }
                    f.revenueGrowth?.let { KV("Crecimiento de ventas", pct(it * 100, 0), pctColor(it)) }
                    f.earningsGrowth?.let { KV("Crecimiento del beneficio", pct(it * 100, 0), pctColor(it)) }
                    f.debtToEquity?.let { KV("Deuda / patrimonio", "${num(it, 0)} %") }
                    f.dividendYield?.let { KV("Dividendo", "${num(it)} %") }
                    f.beta?.let { KV("Beta", num(it), hint = "1 = se mueve como el mercado") }
                    KV("Rango de 52 semanas", "${num(f.low52)} – ${num(f.high52)} ${f.currency ?: ""}")
                    b.technical?.levels?.filter { it.kind == "soporte" }?.maxByOrNull { it.price }?.let { KV("Soporte más cercano", "${num(it.price)} ${p.quote?.currency ?: ""}", hint = "Zona donde ya frenó antes (${it.touches} veces)") }
                    b.technical?.levels?.filter { it.kind == "resistencia" }?.minByOrNull { it.price }?.let { KV("Resistencia más cercana", "${num(it.price)} ${p.quote?.currency ?: ""}", hint = "Zona que ya le costó superar (${it.touches} veces)") }
                }
            }
        }
        item { Disclaimer() }
    }
}

/** (true = a favor, false = aviso) a texto. */
private fun warnings(p: Position, positions: List<Position>, backend: BackendOutput?, i: Insights.BuyImpact?, today: LocalDate): List<Pair<Boolean, String>> {
    val out = mutableListOf<Pair<Boolean, String>>()
    val b = backend?.assets?.get(p.asset.backendSymbol)
    backend?.agenda?.firstOrNull { it.type == "resultados" && it.ticker == p.asset.backendSymbol }?.let { e ->
        val days = runCatching { ChronoUnit.DAYS.between(today, LocalDate.parse(e.date)) }.getOrDefault(99)
        if (days in 0..10) out += false to "Presenta resultados ${if (days == 0L) "hoy" else "en $days día${if (days == 1L) "" else "s"}"}: puede dar un salto en cualquier dirección."
    }
    if (i != null && i.weightAfter > 20) out += false to "Pasaría a ser el ${num(i.weightAfter, 0)} % de tu cartera: mucho en una sola empresa."
    if (i != null && i.sector != null && i.sectorAfter > 40) out += false to "Ya tienes mucho en ${i.sector}: quedaría en el ${num(i.sectorAfter, 0)} %."
    Insights.realExposure(positions, backend).firstOrNull { it.name == p.asset.name && it.viaFunds > 0 }?.let {
        out += false to "Tu fondo ya tiene ${eur(it.viaFunds)} en esta empresa."
    }
    val f = b?.fundamentals
    val price = b?.analysts?.price ?: b?.technical?.price
    if (f?.high52 != null && f.low52 != null && price != null && f.high52 > f.low52) {
        val pos = (price - f.low52) / (f.high52 - f.low52) * 100
        if (pos > 90) out += false to "Está cerca de su máximo del año."
        if (pos < 25) out += true to "Está un ${num((1 - price / f.high52) * 100, 0)} % por debajo de su máximo del año. Mira por qué antes de verlo como una rebaja."
    }
    if (b?.signal?.deteriorating == true) out += false to "El negocio o la tendencia están empeorando."
    if (p.held && p.plPct < -10) out += false to "Vas perdiendo un ${num(-p.plPct, 0)} %: comprar más solo tiene sentido si sigues creyendo en la empresa."
    return out
}
