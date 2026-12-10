package com.javier.finanzas.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.javier.finanzas.data.AssetKind
import com.javier.finanzas.data.BackendOutput
import com.javier.finanzas.data.ChartRange
import com.javier.finanzas.data.PortfolioSeries
import com.javier.finanzas.data.Position
import com.javier.finanzas.data.Summary
import com.javier.finanzas.domain.Finance
import com.javier.finanzas.ui.AppViewModel
import com.javier.finanzas.ui.components.ChipsRow
import com.javier.finanzas.ui.components.Disclaimer
import com.javier.finanzas.ui.components.Donut
import com.javier.finanzas.ui.components.Gap
import com.javier.finanzas.ui.components.HLine
import com.javier.finanzas.ui.components.Pill
import com.javier.finanzas.ui.components.PriceChart
import com.javier.finanzas.ui.components.SectionCard
import com.javier.finanzas.ui.components.eur
import com.javier.finanzas.ui.components.eurSigned
import com.javier.finanzas.ui.components.pct
import com.javier.finanzas.ui.components.pctColor
import com.javier.finanzas.ui.components.toneColor
import com.javier.finanzas.ui.theme.Muted
import com.javier.finanzas.ui.theme.Warn
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PortfolioScreen(vm: AppViewModel, initialTab: Int, onOpen: (Long) -> Unit, onAdd: (String) -> Unit) {
    var tab by rememberSaveable { mutableStateOf(initialTab) }
    val positions by vm.positions.collectAsState()
    val loading by vm.loading.collectAsState()
    val backend by vm.backend.collectAsState()
    val settings by vm.settings.state.collectAsState()
    val last by vm.lastUpdate.collectAsState()
    val kinds = listOf(AssetKind.STOCK, AssetKind.FUND, null)
    val kind = kinds[tab]
    val list = positions.filter { (kind == null || it.asset.kind == kind) && (it.held || it.asset.role != "favorito") }
    val summary = Summary(kind ?: "ALL", list)

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Mi cartera", fontWeight = FontWeight.SemiBold)
                        if (last > 0) Text("Actualizado ${SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(last))}",
                            style = MaterialTheme.typography.labelSmall, color = Muted)
                    }
                },
                actions = { IconButton({ vm.refresh(force = true, backend = true) }) { Icon(Icons.Default.Refresh, "Actualizar") } },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = { onAdd(if (tab == 1) AssetKind.FUND else AssetKind.STOCK) },
                icon = { Icon(Icons.Default.Add, null) }, text = { Text(if (tab == 1) "Fondo" else "Acción") })
        },
    ) { pad ->
        PullToRefreshBox(isRefreshing = loading, onRefresh = { vm.refresh(force = true, backend = true) }, modifier = Modifier.padding(pad)) {
            LazyColumn(Modifier.fillMaxSize()) {
                item {
                    SecondaryTabRow(selectedTabIndex = tab) {
                        listOf("Acciones", "Fondos", "Total").forEachIndexed { i, t -> Tab(tab == i, { tab = i }, text = { Text(t) }) }
                    }
                }
                item { MarketStrip(backend) }
                item { SummaryCard(vm, summary, kind) }
                if (summary.held.size > 1) {
                    item {
                        SectionCard("Composición") {
                            Donut(summary.held.sortedByDescending { it.value }.map { it.asset.name to it.value })
                        }
                    }
                }
                if (list.isEmpty()) {
                    item {
                        SectionCard {
                            Text(if (tab == 1) "Añade tus fondos de MyInvestor con el botón +. Busca por nombre o ISIN."
                            else "Añade tus acciones de Trade Republic con el botón +, indicando cuántas compraste y a qué precio.")
                        }
                    }
                }
                items(list.sortedByDescending { it.value }, key = { it.asset.id }) { p ->
                    PositionRow(p, summary.weight(p), backend, settings.sharpMovePct, settings.defaultThresholdPct) { onOpen(p.asset.id) }
                }
                item { Disclaimer() }
                item { Spacer(Modifier.padding(40.dp)) }
            }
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

@Composable
private fun SummaryCard(vm: AppViewModel, s: Summary, kind: String?) {
    var range by rememberSaveable { mutableStateOf(ChartRange.D1) }
    var series by remember { mutableStateOf<PortfolioSeries?>(null) }
    val key = s.held.joinToString { "${it.asset.id}:${it.qty}" }
    LaunchedEffect(key, range) {
        series = null
        series = runCatching { vm.series(s.held, range) }.getOrNull()
    }
    SectionCard {
        Text(when (kind) { AssetKind.STOCK -> "Acciones"; AssetKind.FUND -> "Fondos"; else -> "Total" },
            color = Muted, style = MaterialTheme.typography.labelLarge)
        Text(eur(s.value), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${eurSigned(s.dayEur)} (${pct(s.dayPct)}) hoy", color = pctColor(s.dayEur), fontWeight = FontWeight.Medium)
            if (series?.estimated == true) { Spacer(Modifier.width(6.dp)); Pill("estimado", Warn) }
        }
        Text("Total: ${eurSigned(s.pl)} (${pct(s.plPct)}) · invertido ${eur(s.cost)}", color = pctColor(s.pl), style = MaterialTheme.typography.bodySmall)
        Gap()
        val sr = series
        if (sr == null) Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) { Text("Cargando…", color = Muted) }
        else PriceChart(sr.points, baseline = sr.baseline, intraday = range.ordinal <= 2,
            hLines = if (range != ChartRange.D1 && s.cost > 0 && range != ChartRange.Y5) listOf(HLine(s.cost, Muted, "Invertido")) else emptyList())
        Gap(4)
        ChipsRow(ChartRange.entries.map { it.label }, range.label) { l -> range = ChartRange.entries.first { it.label == l } }
        if (range == ChartRange.D1) Text("Incluye pre-market y after-hours de EE. UU. cuando hay datos.",
            style = MaterialTheme.typography.labelSmall, color = Muted, modifier = Modifier.padding(top = 4.dp))
    }
}

@Composable
fun PositionRow(p: Position, weight: Double, backend: BackendOutput?, sharpPct: Double, defThreshold: Double, onClick: () -> Unit) {
    val q = p.quote
    val sharp = q?.totalPct?.let { abs(it) >= sharpPct } == true
    val b = backend?.assets?.get(p.asset.backendSymbol)
    val rec = if (!p.asset.isFund) Finance.personal(b?.signal, if (p.held) p.plPct else null, p.asset.thresholdPct ?: defThreshold, p.held) else null
    SectionCard(modifier = Modifier.clickable(onClick = onClick)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (sharp) Text("⚡ ", color = pctColor(q?.totalPct))
                    Text(p.asset.name, fontWeight = if (sharp) FontWeight.ExtraBold else FontWeight.SemiBold, maxLines = 1)
                    if (p.asset.important) Text(" ⭐")
                }
                Text(listOfNotNull(p.asset.symbol, p.asset.broker, if (p.held) "%.1f%% cartera".format(weight) else "favorito").joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = Muted, maxLines = 1)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(if (p.held) eur(p.value) else eur(q?.priceEur), fontWeight = FontWeight.SemiBold)
                Text(pct(q?.totalPct), color = pctColor(q?.totalPct), fontWeight = if (sharp) FontWeight.ExtraBold else FontWeight.Medium,
                    modifier = if (sharp) Modifier.clip(RoundedCornerShape(6.dp)).background(pctColor(q?.totalPct).copy(alpha = 0.18f)).padding(horizontal = 4.dp) else Modifier)
            }
        }
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (p.held) Pill("${eurSigned(p.pl)} (${pct(p.plPct, 1)})", pctColor(p.pl))
            q?.extPct?.let { Pill("🌙 ${pct(it)} fuera de horario", pctColor(it)) }
            if (q?.isNavOnly == true) Pill("VL ${eur(q.priceEur)}", Muted)
            rec?.let { Pill(it.title, toneColor(it.tone)) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FavoritesScreen(vm: AppViewModel, onOpen: (Long) -> Unit, onAdd: () -> Unit) {
    val positions by vm.positions.collectAsState()
    val backend by vm.backend.collectAsState()
    val settings by vm.settings.state.collectAsState()
    val loading by vm.loading.collectAsState()
    val favs = positions.filter { it.asset.role == "favorito" && !it.held }
    Scaffold(
        topBar = { TopAppBar(title = { Text("Favoritos") }) },
        floatingActionButton = { ExtendedFloatingActionButton(onClick = onAdd, icon = { Icon(Icons.Default.Add, null) }, text = { Text("Favorito") }) },
    ) { pad ->
        PullToRefreshBox(isRefreshing = loading, onRefresh = { vm.refresh(force = true, backend = true) }, modifier = Modifier.padding(pad)) {
            LazyColumn(Modifier.fillMaxSize()) {
                item {
                    Text("Valores que te gustaría comprar en el futuro. Se analizan igual que tu cartera (noticias, gráfico, PER) " +
                        "y la recomendación indica si es buen momento de entrada.",
                        style = MaterialTheme.typography.bodySmall, color = Muted, modifier = Modifier.padding(16.dp))
                }
                items(favs, key = { it.asset.id }) { p ->
                    PositionRow(p, 0.0, backend, settings.sharpMovePct, settings.defaultThresholdPct) { onOpen(p.asset.id) }
                }
                item { Spacer(Modifier.padding(40.dp)) }
            }
        }
    }
}
