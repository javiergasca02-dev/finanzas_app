package com.javier.finanzas.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.javier.finanzas.data.BackendOutput
import com.javier.finanzas.data.Evolution
import com.javier.finanzas.data.LotEntity
import com.javier.finanzas.data.LotType
import com.javier.finanzas.data.Position
import com.javier.finanzas.data.Summary
import com.javier.finanzas.domain.AssetResult
import com.javier.finanzas.domain.Insights
import com.javier.finanzas.domain.Operation
import com.javier.finanzas.ui.AppViewModel
import com.javier.finanzas.ui.components.Avatar
import com.javier.finanzas.ui.components.ES
import com.javier.finanzas.ui.components.EvolutionChart
import com.javier.finanzas.ui.components.Gap
import com.javier.finanzas.ui.components.HBar
import com.javier.finanzas.ui.components.HGap
import com.javier.finanzas.ui.components.LegendDot
import com.javier.finanzas.ui.components.LocalHide
import com.javier.finanzas.ui.components.Point
import com.javier.finanzas.ui.components.Ring
import com.javier.finanzas.ui.components.SectionCard
import com.javier.finanzas.ui.components.ShareRow
import com.javier.finanzas.ui.components.money
import com.javier.finanzas.ui.components.num
import com.javier.finanzas.ui.components.pct
import com.javier.finanzas.ui.components.pctColor
import com.javier.finanzas.ui.theme.Coral
import com.javier.finanzas.ui.theme.Grape
import com.javier.finanzas.ui.theme.Muted
import com.javier.finanzas.ui.theme.Palette
import com.javier.finanzas.ui.theme.Sky
import com.javier.finanzas.ui.theme.Teal
import com.javier.finanzas.ui.theme.Warn
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.abs

private val TABS = listOf("Reparto", "Evolución", "Historial")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PortfolioScreen(vm: AppViewModel, initialTab: Int, onOpen: (Long) -> Unit) {
    val positions by vm.positions.collectAsState()
    val backend by vm.backend.collectAsState()
    val loading by vm.loading.collectAsState()
    val settings by vm.settings.state.collectAsState()
    var tab by rememberSaveable { mutableIntStateOf(initialTab) }
    var months by rememberSaveable { mutableStateOf<Int?>(null) }
    var evo by remember { mutableStateOf<Evolution?>(null) }
    val key = positions.sumOf { it.lots.size } to positions.size
    LaunchedEffect(key, months, tab) {
        if (tab == 1) { evo = null; evo = runCatching { vm.evolution(months) }.getOrDefault(Evolution()) }
    }
    var editing by remember { mutableStateOf<LotEntity?>(null) }
    editing?.let { l -> TradeSheet(vm, l.assetId, l) { editing = null } }
    PullToRefreshBox(loading, { vm.refresh(force = true, backend = true) }) {
        CompositionLocalProvider(LocalHide provides settings.hideAmounts) {
            PortfolioContent(positions, backend, tab, { tab = it }, evo, months, { months = it }, onOpen, { editing = it })
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PortfolioContent(
    positions: List<Position>, backend: BackendOutput?, tab: Int, onTab: (Int) -> Unit,
    evo: Evolution?, months: Int?, onMonths: (Int?) -> Unit, onOpen: (Long) -> Unit, onEdit: (LotEntity) -> Unit = {},
) {
    var by by rememberSaveable { mutableStateOf("Sectores") }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Text("Mi cartera", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(start = 20.dp, top = 16.dp, bottom = 10.dp))
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                TABS.forEachIndexed { i, t ->
                    SegmentedButton(tab == i, { onTab(i) }, SegmentedButtonDefaults.itemShape(i, TABS.size), icon = {}) { Text(t) }
                }
            }
        }
        if (positions.none { it.lots.isNotEmpty() }) {
            item { SectionCard { Text("Cuando añadas tus compras verás aquí el reparto, la evolución y el historial.", color = Muted) } }
            return@LazyColumn
        }
        when (tab) {
            0 -> reparto(positions, backend, by, { by = it }, onOpen)
            1 -> evolucion(positions, evo, months, onMonths)
            else -> historial(positions, onOpen, onEdit)
        }
        item { Gap(80) }
    }
}

// ------------------------------------------------------------------ reparto
private fun LazyListScope.reparto(positions: List<Position>, b: BackendOutput?, by: String, onBy: (String) -> Unit, onOpen: (Long) -> Unit) {
    val s = Summary("ALL", positions)
    item {
        val slices: List<Triple<String, Double, Double>> = when (by) {
            "Posiciones" -> s.held.sortedByDescending { it.value }.map { Triple(it.asset.name, it.value, s.weight(it)) }
            "Países" -> Insights.countries(positions, b).map { Triple(it.name, it.eur, it.pct) }
            else -> Insights.sectors(positions, b).map { Triple(it.name, it.eur, it.pct) }
        }
        SectionCard {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Sectores", "Posiciones", "Países").forEach { t -> FilterChip(by == t, { onBy(t) }, { Text(t) }) }
            }
            Gap(6)
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Ring(slices.map { it.first to it.second }, money(s.value, cents = false), "${slices.size} ${by.lowercase()}", size = 190.dp)
            }
            Gap(10)
            val max = slices.maxOfOrNull { it.third } ?: 1.0
            slices.forEachIndexed { i, (n, v, p) -> ShareRow(n, p, max, Palette[i % Palette.size], money(v, cents = false)) }
            if (by == "Sectores") Text("Incluye lo que hay dentro de tus fondos.", style = MaterialTheme.typography.labelSmall, color = Muted, modifier = Modifier.padding(top = 6.dp))
        }
    }
    val warn = Insights.diversification(positions, b)
    if (warn.isNotEmpty()) item { SectionCard("Ojo con esto") { warn.forEach { Point("!", it, Warn) } } }
    val real = Insights.realExposure(positions, b).filter { it.viaFunds > 0 && it.direct > 0 }.ifEmpty { Insights.realExposure(positions, b) }.take(5)
    if (real.any { it.viaFunds > 0 }) item {
        SectionCard("Dónde está de verdad tu dinero") {
            Text("Empresas que tienes directamente y también dentro de tu fondo.", style = MaterialTheme.typography.bodySmall, color = Muted)
            Gap(4)
            real.forEach { r ->
                Row(Modifier.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(r.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${money(r.direct, cents = false)} directo + ${money(r.viaFunds, cents = false)} en el fondo", style = MaterialTheme.typography.bodySmall, color = Muted)
                    }
                    Text("%.1f %%".format(ES, r.pct), style = MaterialTheme.typography.titleSmall)
                }
            }
        }
    }
    item { WinnersCard(s.held, onOpen) }
}

@Composable
private fun WinnersCard(held: List<Position>, onOpen: (Long) -> Unit) = SectionCard("Quién gana y quién pierde") {
    val max = held.maxOfOrNull { abs(it.pl) }?.coerceAtLeast(0.01) ?: 1.0
    held.sortedByDescending { it.pl }.forEach { p ->
        Column(Modifier.clickable { onOpen(p.asset.id) }.padding(vertical = 5.dp)) {
            Row {
                Text(p.asset.name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${money(p.pl, cents = false, signed = true)}  ${pct(p.plPct, 1)}", color = pctColor(p.pl), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            }
            Gap(3)
            HBar((abs(p.pl) / max).toFloat(), pctColor(p.pl))
        }
    }
}

// ------------------------------------------------------------------ evolución
private fun LazyListScope.evolucion(positions: List<Position>, evo: Evolution?, months: Int?, onMonths: (Int?) -> Unit) {
    item {
        val lots = positions.flatMap { it.lots }
        SectionCard("Cómo ha crecido tu dinero") {
            when {
                evo == null -> Text("Calculando…", color = Muted, modifier = Modifier.padding(vertical = 60.dp))
                evo.value.size < 2 -> Text("Aún no hay datos suficientes: vuelve cuando lleves unos días.", color = Muted)
                else -> {
                    val v = evo.value.last().v
                    val inv = evo.invested.last().v
                    Text(money(v), style = MaterialTheme.typography.headlineMedium)
                    Text("${money(v - inv, signed = true)} sobre ${money(inv, cents = false)} invertidos", color = pctColor(v - inv), style = MaterialTheme.typography.bodyMedium)
                    Gap(12)
                    EvolutionChart(evo.value, evo.invested, evo.index,
                        lots.filter { it.type == LotType.BUY }.map { it.epochDay * 86400 + 50_000 },
                        lots.filter { it.type == LotType.SELL }.map { it.epochDay * 86400 + 50_000 })
                    Gap(8)
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) { LegendDot(Teal, "Valor"); LegendDot(Muted, "Invertido"); if (evo.index.isNotEmpty()) LegendDot(Grape, "Si fuera S&P 500") }
                    Gap(4)
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) { LegendDot(Sky, "Compra"); LegendDot(Coral, "Venta") }
                }
            }
            Gap(8)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(3 to "3 meses", 12 to "1 año", null to "Todo").forEach { (m, t) -> FilterChip(months == m, { onMonths(m) }, { Text(t) }) }
            }
        }
    }
    val idx = evo?.index?.lastOrNull()?.v
    val v = evo?.value?.lastOrNull()?.v
    if (idx != null && v != null) item {
        val diff = v - idx
        SectionCard(if (diff >= 0) "Vas mejor que el S&P 500" else "El S&P 500 te gana") {
            Text("Si hubieras metido el mismo dinero, los mismos días, en un fondo del S&P 500 tendrías ${money(idx, cents = false)}: " +
                "${money(abs(diff), cents = false)} ${if (diff >= 0) "menos" else "más"} que ahora.", style = MaterialTheme.typography.bodyMedium)
        }
    }
}

// ------------------------------------------------------------------ historial
private val monthFmt = DateTimeFormatter.ofPattern("MMMM yyyy", ES)
private val dFmt = DateTimeFormatter.ofPattern("d MMM", ES)

private fun LazyListScope.historial(positions: List<Position>, onOpen: (Long) -> Unit, onEdit: (LotEntity) -> Unit) {
    val res = Insights.results(positions)
    item {
        val bought = res.sumOf { it.bought }
        val total = res.sumOf { it.total }
        SectionCard("Balance total") {
            Text(money(total, signed = true), style = MaterialTheme.typography.headlineMedium, color = pctColor(total))
            Text("${pct(if (bought > 0) total / bought * 100 else 0.0, 1)} sobre todo lo que has comprado", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Gap(12)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Mini("Ya cobrado", money(res.sumOf { it.realized }, cents = false, signed = true), pctColor(res.sumOf { it.realized }), Modifier.weight(1f))
                Mini("Sin vender", money(res.sumOf { it.open }, cents = false, signed = true), pctColor(res.sumOf { it.open }), Modifier.weight(1f))
                Mini("Comprado", money(bought, cents = false), MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
            }
        }
    }
    item { SectionCard("Ganado en cada uno") { res.forEach { ResultRow(it, onOpen) } } }
    val ops = Insights.operations(positions)
    item {
        SectionCard("Compras y ventas") {
            Text("Toca una para corregirla o borrarla.", style = MaterialTheme.typography.bodySmall, color = Muted)
            ops.groupBy { LocalDate.ofEpochDay(it.lot.epochDay).withDayOfMonth(1) }.forEach { (m, list) ->
                Text(m.format(monthFmt).replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 10.dp, bottom = 2.dp))
                list.forEach { OperationRow(it, onEdit) }
            }
        }
    }
}

@Composable
private fun Mini(t: String, v: String, c: Color, modifier: Modifier) =
    Column(modifier.clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(10.dp)) {
        Text(t, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(v, style = MaterialTheme.typography.titleSmall, color = c, maxLines = 1)
    }

@Composable
private fun ResultRow(r: AssetResult, onOpen: (Long) -> Unit) {
    val p = r.position
    Row(Modifier.fillMaxWidth().clickable { onOpen(p.asset.id) }.padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Avatar(p.asset.name, p.asset.backendSymbol, 36.dp)
        HGap(10)
        Column(Modifier.weight(1f)) {
            Text(p.asset.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(listOfNotNull("comprado ${money(r.bought, cents = false)}", if (r.sold > 0) "vendido ${money(r.sold, cents = false)}" else null,
                if (!p.held) "cerrada" else null).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = Muted)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(money(r.total, signed = true), color = pctColor(r.total), style = MaterialTheme.typography.titleSmall)
            Text(pct(r.pct, 1), color = pctColor(r.total), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun OperationRow(o: Operation, onEdit: (LotEntity) -> Unit) {
    val buy = o.lot.type == LotType.BUY
    Row(Modifier.fillMaxWidth().clickable { onEdit(o.lot) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.clip(RoundedCornerShape(10.dp)).background((if (buy) Sky else Coral).copy(alpha = 0.16f)).padding(horizontal = 8.dp, vertical = 6.dp)) {
            Text(if (buy) "Compra" else "Venta", color = if (buy) Sky else Coral, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
        }
        HGap(10)
        Column(Modifier.weight(1f)) {
            Text(o.position.asset.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${LocalDate.ofEpochDay(o.lot.epochDay).format(dFmt)} · ${num(o.lot.quantity, 3).trimEnd('0').trimEnd(',')} a ${num(o.lot.priceEur)} €", style = MaterialTheme.typography.bodySmall, color = Muted)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(money(o.amount), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            o.sale?.let { Text("${money(it.gain, signed = true)} (${pct(it.pct, 1)})", color = pctColor(it.gain), style = MaterialTheme.typography.bodySmall) }
        }
    }
}

@Composable
fun MarketStrip(b: BackendOutput?) {
    val items = b?.market.orEmpty()
    if (items.isEmpty()) return
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items.forEach { m ->
            Box(Modifier.clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(horizontal = 10.dp, vertical = 6.dp)) {
                Column {
                    Text(m.name, style = MaterialTheme.typography.labelSmall, color = Muted)
                    Text(pct(m.changePct), color = pctColor(m.changePct), style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}
