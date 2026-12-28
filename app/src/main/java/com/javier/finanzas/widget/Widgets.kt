package com.javier.finanzas.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.javier.finanzas.container
import com.javier.finanzas.data.AssetSnap
import com.javier.finanzas.data.SummarySnap
import com.javier.finanzas.data.WidgetSnapshot
import com.javier.finanzas.ui.MainActivity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

private val BG = Color(0xF00B2B33)
private val WHITE = ColorProvider(Color.White)
private val MUTED = ColorProvider(Color(0xFF9AA4B2))
private val UPC = ColorProvider(Color(0xFF2EBD85))
private val DNC = ColorProvider(Color(0xFFF6465D))
private val WARN = ColorProvider(Color(0xFFF5A524))

private fun pctColor(p: Double?) = if (p == null) MUTED else if (p >= 0) UPC else DNC
private fun pct(p: Double?) = p?.let { "%+.2f%%".format(it) } ?: "—"
private fun eur(v: Double) = "%,.2f €".format(Locale("es", "ES"), v)
private fun hhmm(t: Long) = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(t))

object Widgets {
    suspend fun updateAll(ctx: Context) {
        runCatching { PortfolioWidget().updateAll(ctx) }
        runCatching { FundsWidget().updateAll(ctx) }
        runCatching { StockWidget().updateAll(ctx) }
        runCatching { NewsWidget().updateAll(ctx) }
        runCatching { WeekWidget().updateAll(ctx) }
    }
}

private fun openApp(ctx: Context, assetId: Long? = null, route: String? = null, tab: Int? = null) =
    actionStartActivity(Intent(ctx, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK
        // cada destino necesita un Intent distinto para que Android no los mezcle
        data = android.net.Uri.parse("finanzas://open/${assetId ?: 0}/${route ?: ""}/${tab ?: 0}")
        assetId?.let { putExtra("assetId", it) }
        route?.let { putExtra("route", it) }
        tab?.let { putExtra("tab", it) }
    })

@Composable
private fun Header(title: String, updated: Long) {
    Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = TextStyle(color = MUTED, fontSize = 11.sp, fontWeight = FontWeight.Medium), modifier = GlanceModifier.defaultWeight())
        if (updated > 0) Text(hhmm(updated), style = TextStyle(color = MUTED, fontSize = 10.sp))
    }
}

@Composable
private fun SummaryContent(title: String, s: SummarySnap?, snap: WidgetSnapshot, route: String) {
    val ctx = LocalContext.current
    val size = LocalSize.current
    Column(
        GlanceModifier.fillMaxSize().background(BG).cornerRadius(18.dp).padding(12.dp).clickable(openApp(ctx, route = route))
    ) {
        Header(title, snap.updatedAt)
        if (s == null) {
            Text("Añade posiciones en la app", style = TextStyle(color = WHITE, fontSize = 13.sp))
            return@Column
        }
        Row(verticalAlignment = Alignment.Bottom) {
            Text(if (snap.hide) "•••• €" else eur(s.value), style = TextStyle(color = WHITE, fontSize = 20.sp, fontWeight = FontWeight.Bold))
            Spacer(GlanceModifier.width(8.dp))
            Text("${pct(s.dayPct)} hoy${if (s.estimated) " (est.)" else ""}", style = TextStyle(color = pctColor(s.dayPct), fontSize = 13.sp, fontWeight = FontWeight.Bold))
        }
        Text(if (snap.hide) "Total ${pct(s.plPct)}" else "Total ${if (s.plEur >= 0) "+" else ""}${eur(s.plEur)} (${pct(s.plPct)})", style = TextStyle(color = pctColor(s.plPct), fontSize = 11.sp))
        val wPx = ((size.width.value - 24) * 2.5f).toInt()
        val showList = size.height.value > 170
        val chartH = if (showList) 56f else (size.height.value - 92f).coerceAtLeast(30f)
        Spacer(GlanceModifier.height(4.dp))
        Image(ImageProvider(WidgetRender.line(s.series, wPx, (chartH * 2.5f).toInt(), s.baseline)), "Evolución del día",
            modifier = GlanceModifier.fillMaxWidth().height(chartH.dp))
        Spacer(GlanceModifier.height(4.dp))
        Image(ImageProvider(WidgetRender.composition(s.top.map { it.weightPct }, wPx, 14)), "Composición",
            modifier = GlanceModifier.fillMaxWidth().height(6.dp))
        if (showList) {
            Spacer(GlanceModifier.height(4.dp))
            val rows = ((size.height.value - 190) / 18).toInt().coerceIn(1, 6)
            s.top.take(rows).forEachIndexed { i, p ->
                val sharp = p.dayPct != null && abs(p.dayPct) >= snap.sharpPct
                Row(GlanceModifier.fillMaxWidth().clickable(openApp(ctx, p.id)), verticalAlignment = Alignment.CenterVertically) {
                    Box(GlanceModifier.size(8.dp).background(Color(WidgetRender.PALETTE[i % WidgetRender.PALETTE.size])).cornerRadius(4.dp)) {}
                    Spacer(GlanceModifier.width(6.dp))
                    Text((if (sharp) "⚡ " else "") + p.name, maxLines = 1, style = TextStyle(color = WHITE, fontSize = 12.sp,
                        fontWeight = if (sharp) FontWeight.Bold else FontWeight.Normal), modifier = GlanceModifier.defaultWeight())
                    Text("%.0f%%".format(p.weightPct), style = TextStyle(color = MUTED, fontSize = 11.sp))
                    Spacer(GlanceModifier.width(8.dp))
                    Text(pct(p.dayPct) + (p.extPct?.let { " 🌙" } ?: ""), style = TextStyle(color = pctColor(p.dayPct), fontSize = 12.sp,
                        fontWeight = if (sharp) FontWeight.Bold else FontWeight.Normal))
                }
            }
        }
    }
}

class PortfolioWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snap = context.container.portfolio.readSnapshot()
        provideContent { SummaryContent("ACCIONES · Trade Republic", snap.stocks, snap, "portfolio") }
    }
}

class FundsWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snap = context.container.portfolio.readSnapshot()
        provideContent { SummaryContent("FONDOS · MyInvestor", snap.funds, snap, "funds") }
    }
}

class StockWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    companion object {
        val KEY = longPreferencesKey("assetId")
    }

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snap = context.container.portfolio.readSnapshot()
        provideContent {
            val chosen = currentState<Preferences>()[KEY]
            val a = snap.assets.firstOrNull { it.id == chosen }
                ?: snap.assets.maxByOrNull { a -> snap.stocks?.top?.firstOrNull { it.id == a.id }?.value ?: 0.0 }
            StockContent(a, snap)
        }
    }
}

@Composable
private fun StockContent(a: AssetSnap?, snap: WidgetSnapshot) {
    val ctx = LocalContext.current
    val size = LocalSize.current
    Column(GlanceModifier.fillMaxSize().background(BG).cornerRadius(18.dp).padding(10.dp).clickable(openApp(ctx, a?.id))) {
        if (a == null) {
            Text("Elige una acción", style = TextStyle(color = WHITE, fontSize = 13.sp)); return@Column
        }
        val sharp = a.dayPct != null && abs(a.dayPct) >= snap.sharpPct
        Text((if (sharp) "⚡ " else "") + a.name, maxLines = 1, style = TextStyle(color = WHITE, fontSize = 13.sp, fontWeight = FontWeight.Bold))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(eur(a.priceEur), style = TextStyle(color = WHITE, fontSize = 16.sp, fontWeight = FontWeight.Bold))
            Spacer(GlanceModifier.width(6.dp))
            Text(pct(a.dayPct), style = TextStyle(color = pctColor(a.dayPct), fontSize = 12.sp, fontWeight = FontWeight.Bold))
        }
        val chartH = (size.height.value - 82f).coerceAtLeast(24f)
        Image(ImageProvider(WidgetRender.line(a.series, ((size.width.value - 20) * 2.5f).toInt(), (chartH * 2.5f).toInt(), a.baseline, a.supports, a.resistances)),
            "Gráfico", modifier = GlanceModifier.fillMaxWidth().height(chartH.dp))
        a.note?.let { Text("🌙 $it", maxLines = 1, style = TextStyle(color = MUTED, fontSize = 10.sp)) }
        a.signal?.let {
            val col = when (a.signalTone) { "POSITIVE" -> UPC; "NEGATIVE" -> DNC; "CAUTION" -> WARN; else -> MUTED }
            Text(it, maxLines = 1, style = TextStyle(color = col, fontSize = 11.sp, fontWeight = FontWeight.Medium))
        }
    }
}

class NewsWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snap = context.container.portfolio.readSnapshot()
        provideContent {
            val ctx = LocalContext.current
            val size = LocalSize.current
            Column(GlanceModifier.fillMaxSize().background(BG).cornerRadius(18.dp).padding(12.dp).clickable(openApp(ctx, route = "news"))) {
                Header("NOVEDADES DE TU CARTERA", snap.updatedAt)
                Spacer(GlanceModifier.height(4.dp))
                if (snap.briefs.isEmpty()) {
                    Text("Sin novedades (o servidor sin configurar)", style = TextStyle(color = MUTED, fontSize = 12.sp))
                }
                val n = ((size.height.value - 36) / 38).toInt().coerceIn(1, 6)
                snap.briefs.take(n).forEach { b ->
                    val col = pctColor(b.changePct)
                    Row(GlanceModifier.fillMaxWidth().padding(vertical = 3.dp).clickable(openApp(ctx, b.assetId, tab = if (b.isFund) 1 else 0)),
                        verticalAlignment = Alignment.Top) {
                        Text(if ((b.changePct ?: 0.0) >= 0) "▲" else "▼", style = TextStyle(color = col, fontSize = 12.sp))
                        Spacer(GlanceModifier.width(6.dp))
                        Text((if (b.warning) "⚠️ " else "") + b.title, maxLines = 2,
                            style = TextStyle(color = WHITE, fontSize = 12.sp, fontWeight = if (b.isFund) FontWeight.Bold else FontWeight.Normal),
                            modifier = GlanceModifier.defaultWeight())
                    }
                }
            }
        }
    }
}

class WeekWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snap = context.container.portfolio.readSnapshot()
        val today = java.time.LocalDate.now()
        val fmt = java.time.format.DateTimeFormatter.ofPattern("EEE d", Locale("es", "ES"))
        provideContent {
            val ctx = LocalContext.current
            val rows = ((LocalSize.current.height.value - 40) / 34).toInt().coerceIn(1, 8)
            Column(GlanceModifier.fillMaxSize().background(BG).cornerRadius(18.dp).padding(12.dp).clickable(openApp(ctx, route = "week"))) {
                Header("ESTA SEMANA", snap.updatedAt)
                Spacer(GlanceModifier.height(4.dp))
                val evs = snap.events.filter { it.date >= today.toString() }
                if (evs.isEmpty()) Text("Nada importante previsto", style = TextStyle(color = MUTED, fontSize = 12.sp))
                evs.take(rows).forEach { e ->
                    val d = java.time.LocalDate.parse(e.date)
                    Row(GlanceModifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (d == today) "hoy" else d.format(fmt), style = TextStyle(color = if (e.mine) UPC else WARN, fontSize = 12.sp, fontWeight = FontWeight.Bold),
                            modifier = GlanceModifier.width(52.dp))
                        Text(e.title + (e.time?.let { " · $it" } ?: ""), maxLines = 2, style = TextStyle(color = WHITE, fontSize = 12.sp), modifier = GlanceModifier.defaultWeight())
                    }
                }
            }
        }
    }
}

class WeekWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = WeekWidget() }
class PortfolioWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = PortfolioWidget() }
class FundsWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = FundsWidget() }
class StockWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = StockWidget() }
class NewsWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = NewsWidget() }
