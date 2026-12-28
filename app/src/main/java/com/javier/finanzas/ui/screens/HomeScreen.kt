package com.javier.finanzas.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.javier.finanzas.data.AssetKind
import com.javier.finanzas.data.BackendOutput
import com.javier.finanzas.data.ChartRange
import com.javier.finanzas.data.PortfolioSeries
import com.javier.finanzas.data.Position
import com.javier.finanzas.data.Role
import com.javier.finanzas.data.Summary
import com.javier.finanzas.domain.Brief
import com.javier.finanzas.domain.Briefs
import com.javier.finanzas.domain.Finance
import com.javier.finanzas.domain.Insights
import com.javier.finanzas.ui.AppViewModel
import com.javier.finanzas.ui.components.Avatar
import com.javier.finanzas.ui.components.EventRow
import com.javier.finanzas.ui.components.Gap
import com.javier.finanzas.ui.components.HGap
import com.javier.finanzas.ui.components.LocalHide
import com.javier.finanzas.ui.components.Pill
import com.javier.finanzas.ui.components.SectionCard
import com.javier.finanzas.ui.components.SectionTitle
import com.javier.finanzas.ui.components.Spark
import com.javier.finanzas.ui.components.ago
import com.javier.finanzas.ui.components.money
import com.javier.finanzas.ui.components.num
import com.javier.finanzas.ui.components.pct
import com.javier.finanzas.ui.components.pctColor
import com.javier.finanzas.ui.theme.Coral
import com.javier.finanzas.ui.theme.Down
import com.javier.finanzas.ui.theme.HeroBrush
import com.javier.finanzas.ui.theme.HeroDownBrush
import com.javier.finanzas.ui.theme.Info
import com.javier.finanzas.ui.theme.Mint
import com.javier.finanzas.ui.theme.Muted
import com.javier.finanzas.ui.theme.Up
import java.time.LocalDate
import kotlin.math.abs

/** Acciones que lanza la pantalla de inicio. */
class HomeActions(
    val open: (Long, Int) -> Unit = { _, _ -> },
    val add: (String, Boolean) -> Unit = { _, _ -> },
    val go: (String) -> Unit = {},
    val toggleHide: () -> Unit = {},
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(vm: AppViewModel, actions: HomeActions) {
    val positions by vm.positions.collectAsState()
    val backend by vm.backend.collectAsState()
    val settings by vm.settings.state.collectAsState()
    val loading by vm.loading.collectAsState()
    val sparks by vm.sparks.collectAsState()
    val analyzing by vm.analyzing.collectAsState()
    var range by rememberSaveable { mutableStateOf(ChartRange.D1) }
    var series by remember { mutableStateOf<PortfolioSeries?>(null) }
    val last by vm.lastUpdate.collectAsState()
    LaunchedEffect(range, last) { runCatching { vm.series(positions, range) }.getOrNull()?.let { series = it } }
    PullToRefreshBox(loading, { vm.refresh(force = true, backend = true) }) {
        CompositionLocalProvider(LocalHide provides settings.hideAmounts) {
            HomeContent(positions, backend, series, range, { range = it }, sparks, settings.sharpMovePct, actions, analyzing = analyzing.keys)
        }
    }
}

@Composable
fun HomeContent(
    positions: List<Position>, backend: BackendOutput?, series: PortfolioSeries?, range: ChartRange, onRange: (ChartRange) -> Unit,
    sparks: Map<Long, List<Double>>, sharpPct: Double, actions: HomeActions, today: LocalDate = Finance.today(),
    analyzing: Set<String> = emptySet(),
) {
    val all = Summary("ALL", positions)
    val funds = Summary(AssetKind.FUND, positions.filter { it.asset.isFund })
    val stocks = Summary(AssetKind.STOCK, positions.filter { !it.asset.isFund })
    val favs = positions.filter { it.asset.role == Role.FAVORITE && !it.held }
    val briefs = remember(positions, backend, sharpPct) { Briefs.build(positions, backend, sharpPct).filter { it.notable && it.weightPct > 0 }.take(3) }
    val week = Insights.week(backend, 7, today).filter { it.type != "festivo" && it.role != "consulta" }
    val lookups = positions.filter { it.asset.isLookup && !it.asset.lookupExpired }.sortedByDescending { it.asset.createdAt }
    val nextWeek = (week.filter { it.role == "cartera" || it.role == "favorito" } + week.filter { it.importance == "alta" }).distinctBy { it.id }
        .sortedBy { it.date }.take(3)

    LazyColumn(Modifier.fillMaxSize()) {
        item { Hero(all, series, range, onRange, backend, actions) }
        if (positions.isEmpty()) item {
            SectionCard("Empieza por aquí") {
                Text("Añade tu primer fondo o acción y verás aquí cuánto vale, cuánto ganas y qué le afecta.")
                Gap()
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    androidx.compose.material3.Button({ actions.add(AssetKind.FUND, false) }) { Text("Añadir fondo") }
                    androidx.compose.material3.Button({ actions.add(AssetKind.STOCK, false) }) { Text("Añadir acción") }
                }
            }
        }
        if (funds.held.isNotEmpty() && stocks.held.isNotEmpty()) item {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Tile("Fondos", funds, Modifier.weight(1f)); Tile("Acciones", stocks, Modifier.weight(1f))
            }
        }
        item { SearchBar { actions.go("search") } }
        if (lookups.isNotEmpty()) {
            item { SectionTitle("Consultas recientes", "Buscar") { actions.go("search") } }
            item { SectionCard { lookups.forEachIndexed { i, p -> if (i > 0) Gap(14); LookupRow(p, backend, p.asset.backendSymbol in analyzing) { actions.go("buy/${p.asset.id}") } } } }
        }
        if (briefs.isNotEmpty()) {
            item { SectionTitle("Qué ha pasado", "Noticias") { actions.go("news") } }
            item { SectionCard { briefs.forEachIndexed { i, b -> if (i > 0) Gap(10); BriefLine(b) { actions.open(b.assetId, if (b.isFund) 1 else 0) } } } }
        }
        if (backend != null) {
            item { SectionTitle("Atento esta semana", "Ver todo") { actions.go("week") } }
            item {
                SectionCard(modifier = Modifier.clickable { actions.go("week") }) {
                    if (nextWeek.isEmpty()) Text("Semana tranquila: nada importante previsto para tus valores.", color = Muted)
                    nextWeek.forEach { EventRow(it, today, compact = true) }
                }
            }
        }
        if (funds.held.isNotEmpty()) {
            item { SectionTitle("Mis fondos", "Añadir") { actions.add(AssetKind.FUND, false) } }
            item { Rows(funds.held.sortedByDescending { it.value }, all, sparks, sharpPct, actions) }
        }
        if (stocks.held.isNotEmpty()) {
            item { SectionTitle("Mis acciones", "Añadir") { actions.add(AssetKind.STOCK, false) } }
            item { Rows(stocks.held.sortedByDescending { it.value }, all, sparks, sharpPct, actions) }
        }
        if (positions.isNotEmpty()) {
            item { SectionTitle("Favoritas", "Añadir") { actions.add(AssetKind.STOCK, true) } }
            item {
                SectionCard {
                    if (favs.isEmpty()) Text("Guarda aquí las que te gustaría comprar y analízalas antes de decidirte.", color = Muted)
                    favs.forEachIndexed { i, p ->
                        if (i > 0) Gap(14)
                        FavoriteRow(p, backend) { actions.go("buy/${p.asset.id}") }
                    }
                }
            }
        }
        item { Gap(24) }
    }
}

@Composable
private fun Hero(s: Summary, series: PortfolioSeries?, range: ChartRange, onRange: (ChartRange) -> Unit, backend: BackendOutput?, actions: HomeActions) {
    val up = s.dayEur >= 0
    val white = Color.White
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(bottomStart = 32.dp, bottomEnd = 32.dp))
        .background(if (up) HeroBrush else HeroDownBrush).padding(start = 20.dp, end = 8.dp, top = 10.dp, bottom = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Tu dinero ahora", color = white.copy(alpha = 0.8f), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            IconButton(actions.toggleHide) { Icon(if (LocalHide.current) Icons.Default.VisibilityOff else Icons.Default.Visibility, "Ocultar cantidades", tint = white) }
            IconButton({ actions.go("settings") }) { Icon(Icons.Default.Settings, "Ajustes", tint = white) }
        }
        Text(money(s.value), color = white, style = MaterialTheme.typography.displaySmall)
        Gap(8)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.clip(RoundedCornerShape(50)).background(white.copy(alpha = 0.18f)).padding(horizontal = 12.dp, vertical = 5.dp)) {
                Text("${if (up) "▲" else "▼"} ${money(s.dayEur, signed = true)} · ${pct(s.dayPct)} hoy", color = if (up) Mint else Color(0xFFFFC2B3), fontWeight = FontWeight.Bold)
            }
        }
        Text("Desde que empezaste: ${money(s.pl, signed = true)} (${pct(s.plPct, 1)})", color = white.copy(alpha = 0.85f),
            style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp))
        val pts = series?.points.orEmpty().map { it.v }
        if (pts.size > 1) Spark(com.javier.finanzas.data.PortfolioRepository.downsample(pts, 160), if (up) Mint else Color(0xFFFFB8A5),
            Modifier.fillMaxWidth().height(96.dp).padding(end = 12.dp, top = 8.dp), fill = true, width = 5f, baseline = series?.baseline)
        else Box(Modifier.height(96.dp))
        Row(Modifier.fillMaxWidth().padding(end = 12.dp, top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(ChartRange.D1 to "Hoy", ChartRange.D5 to "Semana", ChartRange.M1 to "Mes", ChartRange.Y1 to "Año").forEach { (r, t) ->
                Box(Modifier.weight(1f).clip(RoundedCornerShape(50)).background(if (r == range) white.copy(alpha = 0.24f) else Color.Transparent)
                    .clickable { onRange(r) }.padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                    Text(t, color = white, style = MaterialTheme.typography.labelLarge, fontWeight = if (r == range) FontWeight.Bold else FontWeight.Normal)
                }
            }
        }
        backend?.generatedAt?.let { Text("Análisis ${ago(it)}", color = white.copy(alpha = 0.6f), style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 8.dp)) }
    }
    Gap(6)
}

@Composable
private fun Tile(title: String, s: Summary, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(22.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(14.dp)) {
        Text(title, style = MaterialTheme.typography.labelLarge, color = Muted)
        Text(money(s.value, cents = false), style = MaterialTheme.typography.titleLarge)
        Text("${pct(s.dayPct)} hoy", color = pctColor(s.dayPct), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        Text("${pct(s.plPct, 1)} en total", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun BriefLine(b: Brief, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Text(if ((b.changePct ?: 0.0) >= 0) "▲" else "▼", color = pctColor(b.changePct), modifier = Modifier.width(22.dp))
        Text((if (b.hasWarning) "⚠️ " else "") + b.title, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun Rows(list: List<Position>, all: Summary, sparks: Map<Long, List<Double>>, sharpPct: Double, actions: HomeActions) = SectionCard {
    list.forEachIndexed { i, p ->
        if (i > 0) Gap(14)
        val day = p.quote?.totalPct
        val sharp = day != null && abs(day) >= sharpPct
        Row(Modifier.fillMaxWidth().clickable { actions.open(p.asset.id, 0) }, verticalAlignment = Alignment.CenterVertically) {
            Avatar(p.asset.name, p.asset.backendSymbol)
            HGap(12)
            Column(Modifier.weight(1f)) {
                Text(p.asset.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("Ganas ${pct(p.plPct, 1)}".let { if (p.plPct < 0) it.replace("Ganas", "Pierdes") else it }, color = pctColor(p.plPct), style = MaterialTheme.typography.bodySmall)
            }
            sparks[p.asset.id]?.takeIf { it.size > 1 }?.let { Spark(it, pctColor(day), Modifier.width(54.dp).height(28.dp), width = 3.5f); HGap(12) }
            Column(horizontalAlignment = Alignment.End) {
                Text(money(p.value, cents = false), style = MaterialTheme.typography.titleSmall)
                if (sharp) Pill(pct(day), if (day!! >= 0) Up else Down, bold = true)
                else Text(pct(day), color = pctColor(day), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun SearchBar(onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
        .clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Default.Search, null, tint = MaterialTheme.colorScheme.primary)
        HGap(10)
        Text("Busca una acción y analízala", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
    }
}

/** Cuánto le queda a una consulta antes de quitarse sola. */
fun lookupLeft(ms: Long): String {
    val h = ms / 3_600_000
    return if (h >= 24) "se quita en ${(h + 23) / 24} días" else if (h >= 1) "se quita en $h h" else "se quita enseguida"
}

@Composable
private fun LookupRow(p: Position, backend: BackendOutput?, running: Boolean, onClick: () -> Unit) =
    FavoriteRow(p, backend, if (running) "Analizando…" else null, lookupLeft(p.asset.lookupMsLeft), onClick)

@Composable
private fun FavoriteRow(p: Position, backend: BackendOutput?, status: String? = null, note: String? = null, onClick: () -> Unit) {
    val b = backend?.assets?.get(p.asset.backendSymbol)
    val (v, _) = Insights.verdict(b?.scorecard.orEmpty())
    val col = when (v) { Insights.Verdict.GOOD -> Up; Insights.Verdict.MIXED -> com.javier.finanzas.ui.theme.Warn; Insights.Verdict.WAIT -> Coral; else -> Info }
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        Avatar(p.asset.name, p.asset.backendSymbol)
        HGap(12)
        Column(Modifier.weight(1f)) {
            Text(p.asset.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Gap(2)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Pill(status ?: if (v == Insights.Verdict.NONE) "Ver" else v.title, if (status != null) Info else col)
                note?.let { HGap(6); Text(it, style = MaterialTheme.typography.labelSmall, color = Muted, maxLines = 1) }
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(p.quote?.let { "${num(it.priceEur)} €" } ?: "—", style = MaterialTheme.typography.titleSmall)
            Text(pct(p.quote?.totalPct), color = pctColor(p.quote?.totalPct), style = MaterialTheme.typography.bodySmall)
        }
    }
}
