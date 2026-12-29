package com.javier.finanzas.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.javier.finanzas.data.AssetEntity
import com.javier.finanzas.data.BAsset
import com.javier.finanzas.data.BTechnical
import com.javier.finanzas.data.ChartRange
import com.javier.finanzas.data.PricePoint
import com.javier.finanzas.data.Position
import com.javier.finanzas.data.asText
import com.javier.finanzas.domain.Finance
import com.javier.finanzas.ui.AppViewModel
import com.javier.finanzas.ui.components.ChipsRow
import com.javier.finanzas.ui.components.Disclaimer
import com.javier.finanzas.ui.components.Expandable
import com.javier.finanzas.ui.components.Gap
import com.javier.finanzas.ui.components.HBar
import com.javier.finanzas.ui.components.HLine
import com.javier.finanzas.ui.components.KV
import com.javier.finanzas.ui.components.Overlay
import com.javier.finanzas.ui.components.Pill
import com.javier.finanzas.ui.components.PriceChart
import com.javier.finanzas.ui.components.SectionCard
import com.javier.finanzas.ui.components.Seg
import com.javier.finanzas.ui.components.actionColor
import com.javier.finanzas.ui.components.ago
import com.javier.finanzas.ui.components.dateToEpoch
import com.javier.finanzas.ui.components.eur
import com.javier.finanzas.ui.components.eurSigned
import com.javier.finanzas.ui.components.num
import com.javier.finanzas.ui.components.pct
import com.javier.finanzas.ui.components.pctColor
import com.javier.finanzas.ui.components.sma
import com.javier.finanzas.ui.components.toneColor
import com.javier.finanzas.ui.theme.Down
import com.javier.finanzas.ui.theme.Info
import com.javier.finanzas.ui.theme.Muted
import com.javier.finanzas.ui.theme.Up
import com.javier.finanzas.ui.theme.Warn
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AssetDetailScreen(vm: AppViewModel, id: Long, initialTab: Int = 0, onBack: () -> Unit, onEdit: (Long) -> Unit, onBuy: (Long) -> Unit) {
    val assets by vm.assets.collectAsState()
    val positions by vm.positions.collectAsState()
    val backend by vm.backend.collectAsState()
    val settings by vm.settings.state.collectAsState()
    val asset = assets.firstOrNull { it.id == id }
    if (asset == null) {
        Text("Cargando…", Modifier.padding(24.dp)); return
    }
    val pos = positions.firstOrNull { it.asset.id == id }
    val b = backend?.assets?.get(asset.backendSymbol)
    val brief = remember(pos, backend, settings.sharpMovePct) {
        pos?.let { com.javier.finanzas.domain.Briefs.build(listOf(it), backend, settings.sharpMovePct).firstOrNull() }
    }
    val nameFor: (String) -> String = { t -> assets.firstOrNull { it.backendSymbol == t }?.name ?: t }
    // sencillo por defecto; «Análisis a fondo» añade las pestañas y opciones avanzadas en esta ficha
    var pro by rememberSaveable(id) { mutableStateOf(settings.analysisMode) }
    val news = com.javier.finanzas.domain.Insights.freshNews(backend, settings.newsMaxDays)
    val tabs = if (asset.isFund) listOf("Resumen", "Hoy", "Operaciones")
        else if (pro) listOf("Resumen", "Análisis", "Noticias", "Entorno", "Operaciones") else listOf("Resumen", "Noticias", "Operaciones")
    var tab by rememberSaveable(id) { mutableIntStateOf(initialTab) }

    var trading by rememberSaveable(id) { mutableStateOf(false) }
    if (trading) TradeSheet(vm, id) { trading = false }
    Scaffold(floatingActionButton = { AddTradeButton { trading = true } }, topBar = {
        TopAppBar(
            title = { Column { Text(asset.name, maxLines = 1); Text(asset.symbol, style = MaterialTheme.typography.labelSmall, color = Muted) } },
            navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Atrás") } },
            actions = {
                if (!asset.isFund) IconButton({ vm.saveAsset(asset.copy(important = !asset.important)) }) {
                    Icon(if (asset.important) Icons.Default.Star else Icons.Default.StarBorder, "Importante")
                }
                IconButton({ onEdit(asset.id) }) { Icon(Icons.Default.Edit, "Editar") }
            },
        )
    }) { pad ->
        LazyColumn(Modifier.fillMaxSize().padding(pad)) {
            item { HeaderBlock(vm, asset, pos, b, pro) }
            item {
                PrimaryScrollableTabRow(selectedTabIndex = tab.coerceAtMost(tabs.size - 1), edgePadding = 8.dp, containerColor = Color.Transparent) {
                    tabs.forEachIndexed { i, t -> Tab(tab == i, { tab = i }, text = { Text(t) }) }
                }
            }
            val name = tabs[tab.coerceAtMost(tabs.size - 1)]
            when (name) {
                "Resumen" -> {
                    if (asset.isFund) {
                        if (pos?.held == true) item { PositionCard(pos, null) }
                        if (brief != null && backend != null) item { com.javier.finanzas.ui.components.BriefCard(brief, nameFor, initiallyOpen = true, showHeader = false) }
                        backend?.funds?.get(asset.id.toString())?.let { f -> if (f.topHoldings.isNotEmpty()) item { FundInside(f) } }
                    } else {
                        item {
                            SimpleAsset(asset, pos, b, brief, backend?.agenda.orEmpty().filter { it.ticker == asset.backendSymbol },
                                asset.thresholdPct ?: settings.defaultThresholdPct, settings.maxLossAlertPct, pro,
                                onDeep = { pro = !pro; tab = 0 }, onBuy = { onBuy(asset.id) })
                        }
                        if (pro) resumenTab(asset, pos, b, settings.defaultThresholdPct, settings.maxLossAlertPct, onAnalysis = { tab = 1 })
                    }
                }
                "Análisis" -> analysisTab(b, asset)
                "Noticias" -> newsTab(news.filter { asset.backendSymbol in it.tickers }.sortedByDescending { it.score }, assets)
                "Entorno" -> item { EntornoTab(vm, asset, b) }
                "Operaciones" -> item { LotsTab(vm, asset, pos, settings.defaultThresholdPct, onDeleted = onBack) }
                "Hoy" -> {
                    if (brief != null) item { com.javier.finanzas.ui.components.BriefCard(brief, nameFor, initiallyOpen = true, showHeader = false) }
                    fundTodayTab(backend?.funds?.get(asset.id.toString()), backend?.news.orEmpty().associateBy { it.id }, nameFor)
                }
            }
            item { Disclaimer(); Gap(72) }
        }
    }
}

private val markFmt = java.time.format.DateTimeFormatter.ofPattern("d MMM yy", java.util.Locale("es", "ES"))

// ------------------------------------------------------------------ cabecera + gráfico
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HeaderBlock(vm: AppViewModel, a: AssetEntity, p: Position?, b: BAsset?, pro: Boolean) {
    val q = p?.quote
    var range by rememberSaveable(a.id) { mutableStateOf(if (a.isFund) ChartRange.M6 else ChartRange.D1) }
    var levelsOn by rememberSaveable(a.id) { mutableStateOf(true) }
    var trendsOn by rememberSaveable(a.id) { mutableStateOf(a.important) }
    var smaOn by rememberSaveable(a.id) { mutableStateOf(false) }
    val showLevels = pro && levelsOn
    val showTrends = pro && trendsOn
    val showSma = pro && smaOn
    var showCost by rememberSaveable(a.id) { mutableStateOf(true) }
    var original by rememberSaveable(a.id) { mutableStateOf(false) }
    val useAnalysisSymbol = a.analysisSymbol?.isNotBlank() == true && a.analysisSymbol != a.symbol && (showLevels || showTrends)
    val chartSymbol = if (useAnalysisSymbol) a.analysisSymbol!! else a.symbol
    var pts by remember { mutableStateOf<List<PricePoint>?>(null) }
    var baseline by remember { mutableStateOf<Double?>(null) }
    var fx by remember { mutableStateOf(1.0) }
    var ccy by remember { mutableStateOf("EUR") }
    var estimated by remember { mutableStateOf(false) }

    LaunchedEffect(chartSymbol, range, original, a.isFund) {
        pts = null
        runCatching {
            if (a.isFund) {
                if (range == ChartRange.D1 || range == ChartRange.D5) {
                    val proxy = a.proxySymbol ?: "SXR8.DE"
                    val s = vm.market.seriesEur(proxy, range)
                    estimated = true
                    pts = s.points; baseline = if (range == ChartRange.D1) s.prevCloseEur else null; fx = 1.0; ccy = "EUR"
                } else {
                    val r = when (range) { ChartRange.M1 -> "1mo"; ChartRange.M6 -> "6mo"; ChartRange.Y1 -> "1y"; else -> "5y" }
                    val d = vm.market.chartRaw(a.symbol, r, if (range == ChartRange.Y5) "1wk" else "1d", 1800)
                    val f = q?.fxNow ?: 1.0
                    estimated = false
                    pts = d.points.map { PricePoint(it.t, it.v * f) }; baseline = null; fx = f; ccy = "EUR"
                }
            } else {
                val s = vm.market.seriesEur(chartSymbol, range)
                estimated = false
                fx = s.fxNow; ccy = s.currency
                pts = if (original) s.pointsOrig else s.points
                baseline = if (range == ChartRange.D1) (if (original) s.raw.previousClose else s.prevCloseEur) else null
            }
        }.onFailure { pts = emptyList(); vm.toast("No se pudo cargar el gráfico: ${it.message}") }
    }

    val isOrig = original && ccy != "EUR"
    val conv = if (isOrig) 1.0 else fx
    val fmt: (Double) -> String = if (isOrig) { v -> "%,.2f %s".format(v, ccy) } else { v -> eur(v) }
    val tech: BTechnical? = b?.technical?.takeIf { chartSymbol == a.backendSymbol }

    SectionCard {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(eur(q?.priceEur), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(8.dp))
            Text(pct(q?.totalPct), color = pctColor(q?.totalPct), style = MaterialTheme.typography.titleMedium)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
            q?.extPct?.let { Pill("🌙 Fuera de horario ${pct(it)}", pctColor(it), bold = abs(it) > 2) }
            q?.marketState?.let { Pill(marketStateEs(it), Muted) }
            if (pro && q != null && q.currency != "EUR") Pill("${q.currency}→EUR ${"%.4f".format(q.fxNow)}", Muted)
        }
        Gap()
        val lines = mutableListOf<HLine>()
        val segs = mutableListOf<Seg>()
        val overlays = mutableListOf<Overlay>()
        if (tech != null && showLevels) {
            tech.levels.forEach { l ->
                val c = if (l.kind == "soporte") Up else Down
                lines += HLine(l.price * conv, c, "${if (l.kind == "soporte") "S" else "R"} ${num(l.price * conv)} (${l.touches}×)",
                    band = if (l.low != null && l.high != null) (l.low * conv) to (l.high * conv) else null)
            }
        }
        if (tech != null && showTrends && range.ordinal >= ChartRange.M1.ordinal) {
            tech.trendlines.forEach { t ->
                segs += Seg(dateToEpoch(t.startDate), t.startPrice * conv, dateToEpoch(t.endDate), t.endPrice * conv,
                    if (t.kind == "soporte") Color(0xFF22C3E6) else Color(0xFFB46CFF), "Tendencia ${t.kind}")
            }
        }
        val pp = pts
        if (showSma && pp != null && range.ordinal >= ChartRange.M6.ordinal) {
            overlays += Overlay(sma(pp, 50), Color(0xFFF5A524), "Media 50")
            if (pp.size > 200) overlays += Overlay(sma(pp, 200), Color(0xFFE7E36B), "Media 200")
        }
        if (showCost && p?.held == true && !useAnalysisSymbol) {
            val c = if (isOrig) p.fifo.avgCost / fx else p.fifo.avgCost
            lines += HLine(c, Info, "Tu precio medio ${fmt(c)}", dashed = false)
        }
        val hidden = vm.settings.state.collectAsState().value.hideAmounts
        val marks = remember(pp, p?.lots, isOrig, hidden) {
            pp.orEmpty().let { s ->
                p?.lots.orEmpty().mapNotNull { l ->
                    val pr = if (isOrig) l.priceEur / fx else l.priceEur
                    Finance.markerIndex(s, l.epochDay, pr)?.let { i ->
                        val buy = l.type == com.javier.finanzas.data.LotType.BUY
                        val n = if (hidden) "" else num(l.quantity, 3).trimEnd('0').trimEnd(',') + " "
                        com.javier.finanzas.ui.components.Marker(i, buy, "${if (buy) "Compra" else "Venta"} ${n}a ${eur(l.priceEur)} · ${java.time.LocalDate.ofEpochDay(l.epochDay).format(markFmt)}")
                    }
                }
            }
        }
        if (pp == null) Text("Cargando gráfico…", color = Muted, modifier = Modifier.padding(32.dp))
        else PriceChart(pp, baseline = baseline, hLines = lines, segments = segs, overlays = overlays, markers = marks,
            intraday = range.ordinal <= 2, valueFmt = fmt, height = if (pro && a.important) 280.dp else 200.dp)
        if (estimated) Text("Estimación intradía con un ETF que replica el mismo índice; el valor liquidativo oficial llega al día siguiente.",
            style = MaterialTheme.typography.labelSmall, color = Warn)
        if (useAnalysisSymbol) Text("Mostrando ${a.analysisSymbol} (cotización analizada) para dibujar soportes y tendencias.",
            style = MaterialTheme.typography.labelSmall, color = Muted)
        Gap(4)
        ChipsRow(ChartRange.entries.map { it.label }, range.label) { l -> range = ChartRange.entries.first { it.label == l } }
        if (!a.isFund && pro) {
            FlowRow(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(levelsOn, { levelsOn = !levelsOn }, { Text("Soportes/resist.") })
                FilterChip(trendsOn, { trendsOn = !trendsOn }, { Text("Tendencias") })
                FilterChip(smaOn, { smaOn = !smaOn }, { Text("Medias 50/200") })
                if (p?.held == true) FilterChip(showCost, { showCost = !showCost }, { Text("Mi precio") })
                if (ccy != "EUR") FilterChip(original, { original = !original }, { Text("Ver en $ccy") })
            }
            if (tech == null && (showLevels || showTrends)) Text("Los soportes y tendencias aparecen cuando el servidor analiza este valor.",
                style = MaterialTheme.typography.labelSmall, color = Muted, modifier = Modifier.padding(start = 12.dp))
        }
    }
}

fun marketStateEs(s: String) = when (s.uppercase()) {
    "REGULAR" -> "Mercado abierto"; "PRE", "PREPRE" -> "Pre-market"; "POST", "POSTPOST" -> "After-hours"; "CLOSED" -> "Cerrado"; "NAV" -> "Valor liquidativo"; else -> s
}

// ------------------------------------------------------------------ Resumen
private fun LazyListScope.resumenTab(a: AssetEntity, p: Position?, b: BAsset?, defThr: Double, maxLoss: Double, onAnalysis: () -> Unit) {
    val thr = a.thresholdPct ?: defThr
    if (!a.isFund) item {
        val rec = Finance.personal(b?.signal, if (p?.held == true) p.plPct else null, thr, p?.held == true, maxLoss)
        SectionCard("Recomendación", trailing = { TextButton(onAnalysis) { Text("Ver por qué") } }) {
            Pill(rec.title, toneColor(rec.tone), bold = true)
            Gap(6)
            rec.lines.forEach { Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 2.dp)) }
        }
    }
    b?.overnight?.let { o ->
        item {
            SectionCard("Fuera de horario (EE. UU.)") {
                KV("Último cierre regular", num(o.regularPrice) + " " + (b.fundamentals?.currency ?: ""), hint = o.regularChangePct?.let { "Sesión: ${pct(it)}" })
                o.postChangePct?.let { KV("After-hours", "${num(o.postPrice)} (${pct(it)})", pctColor(it)) }
                o.preChangePct?.let { KV("Pre-market", "${num(o.prePrice)} (${pct(it)})", pctColor(it)) }
                Text("Datos del análisis de ${ago(o.asOf)}. El pre-market de EE. UU. abre a las 10:00 h de Madrid; el after-hours dura hasta las 02:00 h.",
                    style = MaterialTheme.typography.labelSmall, color = Muted)
            }
        }
    }
    b?.fundamentals?.let { f ->
        item {
            SectionCard("Valoración") {
                KV("PER", num(f.pe, 1), hint = "Precio / beneficio de los últimos 12 meses")
                KV("PER futuro", num(f.forwardPe, 1), hint = "Con los beneficios estimados para los próximos 12 meses")
                KV("PEG", num(f.peg), hint = "PER ajustado por crecimiento (<1 barato, >2 caro)")
                f.analystMean?.let { KV("Analistas", "${num(it, 1)}/5 · ${f.analystCount?.toInt() ?: 0} opiniones", hint = "1 = compra fuerte · 5 = venta fuerte") }
                f.targetMean?.let { KV("Precio objetivo medio", "${num(it)} ${f.currency ?: ""}", hint = "Rango ${num(f.targetLow)} – ${num(f.targetHigh)}") }
                f.nextEarnings?.let { KV("Próximos resultados", it.take(10)) }
                KV("Rango 52 semanas", "${num(f.low52)} – ${num(f.high52)}")
                f.dividendYield?.let { KV("Rentabilidad por dividendo", "%.2f %%".format(it)) }
                f.sector?.let { KV("Sector", listOfNotNull(it, f.industry).joinToString(" · ")) }
                f.peComment?.let { Gap(6); Text(it, style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
    if (b == null && !a.isFund) item {
        SectionCard { Text("El análisis aparecerá tras la próxima ejecución del servidor Configúralo en Ajustes si aún no lo has hecho.", color = Muted) }
    }
}

// ------------------------------------------------------------------ Análisis
private val SECTION_TITLES = listOf(
    "titular" to "", "situacion" to "Situación", "grafico" to "Qué dice el gráfico", "fundamentales" to "Fundamentales",
    "noticias_entorno" to "Noticias y entorno", "riesgos" to "Riesgos", "vigilar" to "Qué vigilar", "conclusion" to "Conclusión",
)

private fun LazyListScope.analysisTab(b: BAsset?, a: AssetEntity) {
    if (b == null) {
        item { SectionCard { Text("Aún no hay análisis de ${a.backendSymbol}. Revisa Ajustes → Servidor y pulsa \"Analizar ahora\".") } }
        return
    }
    b.signal?.let { s ->
        item {
            SectionCard("Señal combinada") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Pill(s.action.uppercase(), actionColor(s.action), bold = true)
                    Spacer(Modifier.width(8.dp))
                    Text("Puntuación ${"%+.2f".format(s.score)} · confianza ${s.confidence}", style = MaterialTheme.typography.bodySmall)
                }
                Gap()
                s.components.forEach { (k, v) ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
                        Text(k.replaceFirstChar { it.uppercase() }, Modifier.width(100.dp), style = MaterialTheme.typography.bodySmall)
                        HBar(((v + 1) / 2).toFloat(), if (v > 0.15) Up else if (v < -0.15) Down else Info, Modifier.weight(1f))
                        Text(" ${"%+.2f".format(v)}", style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (s.reasons.isNotEmpty()) { Gap(); Text("A favor", fontWeight = FontWeight.SemiBold, color = Up) }
                s.reasons.forEach { Text("✅ $it", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 2.dp)) }
                if (s.risks.isNotEmpty()) { Gap(); Text("En contra / riesgos", fontWeight = FontWeight.SemiBold, color = Down) }
                s.risks.forEach { Text("⚠️ $it", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 2.dp)) }
                if (s.deteriorating) { Gap(); Pill("Deterioro detectado: revisa tu tesis", Down, bold = true) }
                s.method?.let { Gap(); Expandable("¿Cómo se calcula?") { Text(it, style = MaterialTheme.typography.bodySmall) } }
            }
        }
    }
    b.analysis?.let { an ->
        item {
            SectionCard("Análisis explicado (IA)") {
                SECTION_TITLES.forEach { (k, title) ->
                    val v = an[k]?.asText()?.takeIf { it.isNotBlank() } ?: return@forEach
                    if (title.isEmpty()) Text(v, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleSmall)
                    else { Gap(6); Text(title, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge); Text(v, style = MaterialTheme.typography.bodyMedium) }
                }
                Gap(6)
                Text("Generado por ${an["generated_by"]?.asText() ?: "IA"} ${ago(an["generated_at"]?.asText())}. La IA solo recibe los datos de esta pantalla; verifica antes de decidir.",
                    style = MaterialTheme.typography.labelSmall, color = Muted)
            }
        }
    }
    b.technical?.let { t -> technicalItems(t) }
}

private fun LazyListScope.technicalItems(t: BTechnical) {
    item {
        SectionCard("Análisis técnico (${t.asOf ?: ""})") {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Pill("Sesgo ${t.bias ?: "?"}", when (t.bias) { "alcista" -> Up; "bajista" -> Down; else -> Info }, bold = true)
                Pill("Puntuación ${"%+.1f".format(t.score ?: 0.0)}", Muted)
            }
            t.indicators?.let { i ->
                Gap()
                KV("RSI 14", num(i.rsi, 0), hint = when { (i.rsi ?: 50.0) > 70 -> "Sobrecompra"; (i.rsi ?: 50.0) < 30 -> "Sobreventa"; else -> "Zona neutral (30-70)" })
                KV("MACD / señal", "${num(i.macd)} / ${num(i.macdSignal)}", if ((i.macd ?: 0.0) > (i.macdSignal ?: 0.0)) Up else Down)
                KV("Medias 20 · 50 · 200", "${num(i.sma20)} · ${num(i.sma50)} · ${num(i.sma200)}")
                KV("Bandas de Bollinger", "${num(i.bbLower)} – ${num(i.bbUpper)}")
                KV("Volumen vs media 20d", i.volumeRatio?.let { "%.2f×".format(it) } ?: "—", hint = "OBV: ${i.obvTrend ?: "?"} (${if (i.obvTrend == "acumulación") "entra dinero" else "sale dinero"})")
                KV("Variación 1S · 1M · año", "${pct(i.change1w, 1)} · ${pct(i.change1m, 1)} · ${pct(i.changeYtd, 1)}")
            }
            t.method?.let { Gap(); Expandable("Método de análisis usado") { Text(it, style = MaterialTheme.typography.bodySmall) } }
        }
    }
    item {
        SectionCard("Soportes y resistencias") {
            t.levels.sortedByDescending { it.price }.forEach { l ->
                Expandable("${if (l.kind == "soporte") "🟢 Soporte" else "🔴 Resistencia"} ${num(l.price)} · ${l.touches} toques · ${pct(l.distancePct, 1)}") {
                    Text(l.explanation, style = MaterialTheme.typography.bodySmall)
                }
            }
            if (t.levels.isEmpty()) Text("Sin niveles claros", color = Muted)
        }
    }
    if (t.trendlines.isNotEmpty()) item {
        SectionCard("Líneas de tendencia") {
            t.trendlines.forEach { tl ->
                Text("${if (tl.broken) "⚠️ " else ""}${tl.kind.replaceFirstChar { it.uppercase() }} ${tl.direction ?: ""}", fontWeight = FontWeight.Medium)
                Text(tl.explanation, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(bottom = 8.dp))
            }
        }
    }
    val found = t.patterns.filter { it.status == "identificado" }
    val discarded = t.patterns.filter { it.status != "identificado" }
    item {
        SectionCard("Patrones identificados") {
            if (found.isEmpty()) Text("Ningún patrón cumple las reglas ahora mismo.", color = Muted)
            found.forEach { pt ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(pt.name, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    pt.confidence?.let { Pill("confianza $it", if (it == "alta") Up else if (it == "media") Info else Muted) }
                }
                Text(pt.explanation, style = MaterialTheme.typography.bodySmall)
                Text("Por qué: ${pt.why}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(bottom = 8.dp))
            }
            if (discarded.isNotEmpty()) {
                Expandable("Patrones descartados y por qué (${discarded.size})") {
                    discarded.forEach { pt ->
                        Text("✗ ${pt.name}", fontWeight = FontWeight.Medium, style = MaterialTheme.typography.bodySmall)
                        Text(pt.why, style = MaterialTheme.typography.bodySmall, color = Muted, modifier = Modifier.padding(bottom = 6.dp))
                    }
                }
            }
        }
    }
    item {
        SectionCard("Señales técnicas") {
            t.signals.sortedByDescending { abs(it.weight) }.forEach { s ->
                Row(Modifier.padding(vertical = 2.dp)) {
                    Text("%+.1f".format(s.weight), color = if (s.weight > 0) Up else Down, modifier = Modifier.width(44.dp), style = MaterialTheme.typography.bodySmall)
                    Text(s.text, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

private fun LazyListScope.newsTab(news: List<com.javier.finanzas.data.BNews>, assets: List<AssetEntity>) {
    if (news.isEmpty()) item { SectionCard { Text("Sin noticias relevantes en los últimos días.", color = Muted) } }
    items(news, key = { it.id }) { n ->
        com.javier.finanzas.ui.components.NewsCard(n) { t -> assets.firstOrNull { it.backendSymbol == t }?.name ?: t }
    }
}

@Composable
private fun FundInside(f: com.javier.finanzas.data.BFundOut) = SectionCard("Qué lleva dentro") {
    val top = f.topHoldings.take(8)
    val max = top.maxOf { it.weight }
    top.forEachIndexed { i, h -> com.javier.finanzas.ui.components.ShareRow(h.name, h.weight, max, com.javier.finanzas.ui.theme.Palette[i % com.javier.finanzas.ui.theme.Palette.size]) }
}

private fun LazyListScope.fundTodayTab(
    f: com.javier.finanzas.data.BFundOut?,
    newsById: Map<String, com.javier.finanzas.data.BNews>,
    nameFor: (String) -> String,
) {
    if (f == null) {
        item { SectionCard { Text("La explicación diaria aparecerá tras la próxima ejecución del servidor.", color = Muted) } }
        return
    }
    item {
        SectionCard("Cifras del día (${f.sessionDate ?: ""})") {
            KV("Estimación del fondo en €", pct(f.estimatedChangePct), pctColor(f.estimatedChangePct))
            KV("Índice (${f.proxy})", pct(f.indexChangePct), pctColor(f.indexChangePct))
            f.fxEffectPts?.let { KV("Efecto euro/dólar", "%+.2f pts".format(it), pctColor(it), hint = "Si el dólar baja frente al euro, el fondo en euros baja") }
            f.navChangePct?.let { KV("Valor liquidativo oficial (${f.navDate})", "${num(f.nav, 4)} (${pct(it)})", pctColor(it)) }
        }
    }
    item {
        SectionCard("Empresas que más empujan") {
            val maxAbs = (f.contributorsPos + f.contributorsNeg).maxOfOrNull { abs(it.contributionPts ?: 0.0) }?.takeIf { it > 0 } ?: 1.0
            Text("A favor", color = Up, fontWeight = FontWeight.SemiBold)
            f.contributorsPos.forEach { ContribRow(it, maxAbs) }
            Gap()
            Text("En contra", color = Down, fontWeight = FontWeight.SemiBold)
            f.contributorsNeg.forEach { ContribRow(it, maxAbs) }
            f.restPts?.let { Gap(4); Text("Resto del índice: %+.2f pts".format(it), style = MaterialTheme.typography.labelSmall, color = Muted) }
        }
    }
    val withNews = (f.contributorsNeg + f.contributorsPos).sortedByDescending { abs(it.contributionPts ?: 0.0) }
        .mapNotNull { c -> f.driversNews[c.symbol]?.mapNotNull { newsById[it] }?.takeIf { it.isNotEmpty() }?.let { c to it } }
    if (withNews.isNotEmpty()) item {
        SectionCard("Por qué se mueven esas empresas") {
            withNews.forEach { (c, ns) ->
                Expandable("${c.name} ${pct(c.returnPct)} · ${ns.size} noticia${if (ns.size > 1) "s" else ""}") {
                    ns.forEach { n -> com.javier.finanzas.ui.components.NewsCard(n, nameFor) }
                }
            }
        }
    }
    if (f.sectors.isNotEmpty()) item {
        SectionCard("Por sectores") {
            f.sectors.forEach { s -> KV(s.sector, "%+.3f pts".format(s.pts ?: 0.0), pctColor(s.pts)) }
        }
    }
    f.method?.let { item { SectionCard { Expandable("Cómo se calcula") { Text(it, style = MaterialTheme.typography.bodySmall) } } } }
}

@Composable
private fun ContribRow(c: com.javier.finanzas.data.BContrib, maxAbs: Double) {
    Column(Modifier.padding(vertical = 3.dp)) {
        Row {
            Text(c.name, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f), maxLines = 1)
            Text("${pct(c.returnPct)} · peso ${"%.1f".format(c.weight ?: 0.0)}% → ${"%+.3f".format(c.contributionPts ?: 0.0)} pts",
                style = MaterialTheme.typography.bodySmall, color = pctColor(c.contributionPts))
        }
        HBar((abs(c.contributionPts ?: 0.0) / maxAbs).toFloat(), pctColor(c.contributionPts), Modifier.fillMaxWidth())
    }
}
