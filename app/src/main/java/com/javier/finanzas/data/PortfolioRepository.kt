package com.javier.finanzas.data

import android.content.Context
import com.javier.finanzas.domain.Finance
import com.javier.finanzas.domain.FifoResult
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.Serializable
import java.io.File
import kotlin.math.abs

data class Position(
    val asset: AssetEntity,
    val lots: List<LotEntity>,
    val fifo: FifoResult,
    val quote: Quote?,
) {
    val qty get() = fifo.qty
    val cost get() = fifo.cost
    val value get() = quote?.let { it.priceEur * qty } ?: cost
    val pl get() = value - cost
    val plPct get() = if (cost > 0) pl / cost * 100 else 0.0
    val dayEur get() = quote?.prevCloseEur?.let { (quote.priceEur - it) * qty } ?: 0.0
    val dayPct get() = quote?.totalPct
    val held get() = qty > 1e-9
}

data class Summary(
    val kind: String,
    val positions: List<Position>,
) {
    val held = positions.filter { it.held }
    val value = held.sumOf { it.value }
    val cost = held.sumOf { it.cost }
    val pl = value - cost
    val plPct = if (cost > 0) pl / cost * 100 else 0.0
    val dayEur = held.sumOf { it.dayEur }
    val dayPct = (value - dayEur).let { base -> if (base > 0) dayEur / base * 100 else 0.0 }
    fun weight(p: Position) = if (value > 0) p.value / value * 100 else 0.0
}

data class Evolution(
    val value: List<PricePoint> = emptyList(),
    val invested: List<PricePoint> = emptyList(),
    val index: List<PricePoint> = emptyList(),
)

data class PortfolioSeries(val points: List<PricePoint>, val baseline: Double?, val estimated: Boolean)

// ------------------------------------------------------------ instantánea para widgets
@Serializable
data class PosSnap(val id: Long, val name: String, val symbol: String, val weightPct: Double, val dayPct: Double?, val extPct: Double?, val value: Double)

@Serializable
data class SummarySnap(
    val value: Double, val dayEur: Double, val dayPct: Double, val plEur: Double, val plPct: Double,
    val series: List<Double>, val baseline: Double?, val top: List<PosSnap>, val estimated: Boolean = false,
)

@Serializable
data class AssetSnap(
    val id: Long, val name: String, val symbol: String, val priceEur: Double, val dayPct: Double?, val extPct: Double?,
    val series: List<Double>, val baseline: Double?, val supports: List<Double>, val resistances: List<Double>,
    val signal: String?, val signalTone: String?, val note: String?,
)

@Serializable
data class NewsSnap(val title: String, val verification: String, val impact: String?, val tickers: List<String>, val warning: Boolean)

@Serializable
data class BriefSnap(val assetId: Long, val isFund: Boolean, val title: String, val changePct: Double?, val warning: Boolean)

@Serializable
data class EventSnap(val date: String, val time: String?, val title: String, val type: String, val mine: Boolean)

@Serializable
data class WidgetSnapshot(
    val updatedAt: Long = 0,
    val stocks: SummarySnap? = null,
    val funds: SummarySnap? = null,
    val assets: List<AssetSnap> = emptyList(),
    val news: List<NewsSnap> = emptyList(),
    val sharpPct: Double = 3.0,
    val briefs: List<BriefSnap> = emptyList(),
    val events: List<EventSnap> = emptyList(),
    val hide: Boolean = false,
)

class PortfolioRepository(
    private val ctx: Context,
    private val db: AppDatabase,
    private val market: MarketRepository,
    private val settings: SettingsStore,
) {
    private val snapFile = File(ctx.filesDir, "widget_snapshot.json")

    suspend fun positions(kind: String? = null, force: Boolean = false): List<Position> = coroutineScope {
        val assets = db.assets().all().filter { (kind == null || it.kind == kind) && !it.lookupExpired }
        val lots = db.lots().all().groupBy { it.assetId }
        assets.map { a ->
            async {
                val l = lots[a.id].orEmpty()
                val q = runCatching { market.quote(a.symbol, a.isFund, force) }.getOrNull()
                Position(a, l, Finance.fifo(l), q)
            }
        }.awaitAll()
    }

    suspend fun summary(kind: String, force: Boolean = false) = Summary(kind, positions(kind, force))

    /** Evolución del valor de un conjunto de posiciones en euros. */
    suspend fun series(positions: List<Position>, range: ChartRange): PortfolioSeries = coroutineScope {
        val held = positions.filter { range != ChartRange.D1 || it.held }
        var estimated = false
        val parts = held.map { p ->
            async {
                runCatching<Triple<List<PricePoint>, Double?, Position>?> {
                    if (p.asset.isFund) {
                        if (range == ChartRange.D1 || range == ChartRange.D5) {
                            val proxy = p.asset.proxySymbol ?: if ((p.asset.proxyIndex ?: "SP500") == "SP500") "SXR8.DE" else null
                            val nav = p.quote?.priceEur ?: return@runCatching null
                            if (proxy == null) return@runCatching null
                            val s = market.seriesEur(proxy, range)
                            val base = s.prevCloseEur ?: s.points.firstOrNull()?.v ?: return@runCatching null
                            estimated = true
                            val pts = s.points.map { PricePoint(it.t, p.qty * nav * it.v / base) }
                            Triple(pts, p.qty * nav, p)
                        } else {
                            val r = when (range) { ChartRange.M1 -> "1mo"; ChartRange.M6 -> "6mo"; ChartRange.Y1 -> "1y"; else -> "5y" }
                            val d = market.chartRaw(p.asset.symbol, r, if (range == ChartRange.Y5) "1wk" else "1d", 3600)
                            val fx = p.quote?.fxNow ?: 1.0
                            val pts = d.points.map { PricePoint(it.t, Finance.qtyAt(p.lots, it.t) * it.v * fx) }
                            Triple(pts, null, p)
                        }
                    } else {
                        val s = market.seriesEur(p.asset.symbol, range)
                        val pts = if (range == ChartRange.D1) s.points.map { PricePoint(it.t, p.qty * it.v) }
                        else s.points.map { PricePoint(it.t, Finance.qtyAt(p.lots, it.t) * it.v) }
                        Triple(pts, s.prevCloseEur?.let { it * p.qty }, p)
                    }
                }.getOrNull()
            }
        }.awaitAll().filterNotNull()
        if (parts.isEmpty()) return@coroutineScope PortfolioSeries(emptyList(), null, false)
        val times = parts.flatMap { it.first.map { p -> p.t } }.distinct().sorted()
        val idx = IntArray(parts.size)
        val out = ArrayList<PricePoint>(times.size)
        for (t in times) {
            var sum = 0.0
            for ((i, part) in parts.withIndex()) {
                val pts = part.first
                while (idx[i] + 1 < pts.size && pts[idx[i] + 1].t <= t) idx[i]++
                sum += if (pts.isNotEmpty() && pts[idx[i]].t <= t) pts[idx[i]].v else (part.second ?: pts.firstOrNull()?.v ?: 0.0)
            }
            out.add(PricePoint(t, sum))
        }
        val baseline = if (range == ChartRange.D1) parts.sumOf { it.second ?: it.first.firstOrNull()?.v ?: 0.0 } else null
        PortfolioSeries(out, baseline, estimated)
    }

    /** Valor de la cartera, dinero puesto y «qué tendría si todo hubiera ido al S&P 500», desde la primera compra. */
    suspend fun evolution(positions: List<Position>, months: Int?): Evolution = coroutineScope {
        val lots = positions.flatMap { it.lots }
        val firstDay = lots.minOfOrNull { it.epochDay } ?: return@coroutineScope Evolution()
        val today = Finance.today().toEpochDay()
        val fromDay = maxOf(firstDay, if (months != null) today - months * 30L else firstDay)
        val range = if (today - fromDay > 360) ChartRange.Y5 else ChartRange.Y1
        val value = series(positions, range).points.filter { it.t / 86400 >= fromDay }
        if (value.size < 2) return@coroutineScope Evolution()
        val byAsset = positions.map { it.lots }
        val invested = value.map { p -> PricePoint(p.t, byAsset.sumOf { Finance.costAt(it, p.t) }) }
        val index = runCatching {
            val s = market.seriesEur("SXR8.DE", range).points
            if (s.isEmpty() || s.first().t / 86400 > firstDay + 10) null
            else value.map { p -> PricePoint(p.t, Finance.unitsIfIndex(lots, s, p.t) * Finance.priceAt(s, p.t)) }
        }.getOrNull().orEmpty()
        Evolution(value, invested, index)
    }

    // ------------------------------------------------------------ instantánea
    fun readSnapshot(): WidgetSnapshot = try {
        if (snapFile.exists()) BackendJson.decodeFromString(WidgetSnapshot.serializer(), snapFile.readText()) else WidgetSnapshot()
    } catch (_: Exception) {
        WidgetSnapshot()
    }

    suspend fun buildSnapshot(backend: BackendOutput?): WidgetSnapshot {
        val all = positions(force = true)
        val s = settings.current
        suspend fun sum(kind: String): SummarySnap? {
            val sm = Summary(kind, all.filter { it.asset.kind == kind })
            if (sm.held.isEmpty()) return null
            val ser = runCatching { series(sm.held, ChartRange.D1) }.getOrNull()
            return SummarySnap(
                sm.value, sm.dayEur, sm.dayPct, sm.pl, sm.plPct,
                downsample(ser?.points.orEmpty().map { it.v }, 120), ser?.baseline,
                sm.held.sortedByDescending { it.value }.map {
                    PosSnap(it.asset.id, it.asset.name, it.asset.symbol, sm.weight(it), it.dayPct, it.quote?.extPct, it.value)
                },
                ser?.estimated ?: false,
            )
        }
        val assetsSnap = all.filter { !it.asset.isFund && !it.asset.isLookup }.map { p ->
            val ser = runCatching { market.seriesEur(p.asset.symbol, ChartRange.D1) }.getOrNull()
            val b = backend?.assets?.get(p.asset.backendSymbol)
            val fx = p.quote?.fxNow ?: 1.0
            val tech = b?.technical
            val sameCcy = b?.fundamentals?.currency == null || b.fundamentals.currency == p.quote?.currency
            val conv = if (sameCcy) fx else 1.0
            val rec = Finance.personal(b?.signal, if (p.held) p.plPct else null, p.asset.thresholdPct ?: s.defaultThresholdPct, p.held, s.maxLossAlertPct)
            val ov = b?.overnight
            val note = when {
                ov?.preChangePct != null && ov.marketState?.startsWith("PRE") == true -> "Pre-market ${"%+.2f".format(ov.preChangePct)}%"
                ov?.postChangePct != null -> "After-hours ${"%+.2f".format(ov.postChangePct)}%"
                else -> null
            }
            AssetSnap(
                p.asset.id, p.asset.name, p.asset.symbol, p.quote?.priceEur ?: 0.0, p.quote?.totalPct, p.quote?.extPct,
                downsample(ser?.points.orEmpty().map { it.v }, 120), ser?.prevCloseEur,
                tech?.levels.orEmpty().filter { it.kind == "soporte" }.take(2).map { it.price * conv },
                tech?.levels.orEmpty().filter { it.kind == "resistencia" }.take(2).map { it.price * conv },
                rec.title, rec.tone.name, note,
            )
        }
        val mySyms = all.filter { !it.asset.isLookup }.map { it.asset.backendSymbol }.toSet()
        val news = com.javier.finanzas.domain.Insights.freshNews(backend, s.newsMaxDays)
            .filter { it.tickers.any { t -> t in mySyms } && it.impact in setOf("alto", "medio") }
            .sortedByDescending { it.score }
            .take(8)
            .map { NewsSnap(it.summary ?: it.title, it.verification, it.impact, it.tickers, it.warning != null) }
        val briefs = com.javier.finanzas.domain.Briefs.build(all, backend, s.sharpMovePct)
            .filter { it.notable }.take(8)
            .map { BriefSnap(it.assetId, it.isFund, it.title, it.changePct, it.hasWarning) }
        val snap = WidgetSnapshot(System.currentTimeMillis(), sum(AssetKind.STOCK), sum(AssetKind.FUND), assetsSnap, news, s.sharpMovePct, briefs,
            com.javier.finanzas.domain.Insights.week(backend, 7).filter { it.role != "consulta" }.take(8).map { EventSnap(it.date, it.time, it.title, it.type, it.role == "cartera") }, s.hideOutside)
        snapFile.writeText(BackendJson.encodeToString(WidgetSnapshot.serializer(), snap))
        return snap
    }

    companion object {
        fun downsample(v: List<Double>, max: Int): List<Double> {
            if (v.size <= max) return v
            val step = v.size.toDouble() / max
            return (0 until max).map { v[(it * step).toInt()] } + v.last()
        }

        fun isSharp(pct: Double?, threshold: Double) = pct != null && abs(pct) >= threshold
    }
}
