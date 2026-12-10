package com.javier.finanzas.data

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class ChartRange(val label: String, val range: String, val interval: String, val prePost: Boolean, val ttlSec: Long) {
    D1("1D", "1d", "5m", true, 60),
    D5("5D", "5d", "15m", true, 300),
    M1("1M", "1mo", "60m", false, 900),
    M6("6M", "6mo", "1d", false, 3600),
    Y1("1A", "1y", "1d", false, 3600),
    Y5("5A", "5y", "1wk", false, 6 * 3600),
}

/** Serie en euros de un símbolo. */
data class EurSeries(
    val symbol: String,
    val currency: String,
    val points: List<PricePoint>,      // en EUR
    val pointsOrig: List<PricePoint>,  // en divisa original
    val prevCloseEur: Double?,
    val fxNow: Double,                 // 1 unidad de divisa = fxNow EUR
    val raw: ChartData,
)

data class Quote(
    val symbol: String,
    val currency: String,
    val priceEur: Double,          // último precio (incluye fuera de horario)
    val regularPriceEur: Double,
    val prevCloseEur: Double?,
    val dayPct: Double?,           // sesión regular frente al cierre anterior
    val extPct: Double?,           // movimiento fuera de horario frente al precio regular
    val totalPct: Double?,         // último precio frente al cierre anterior
    val marketState: String?,
    val time: Long,
    val fxNow: Double,
    val priceOrig: Double,
    val isNavOnly: Boolean = false,
)

class MarketRepository(private val yahoo: YahooClient) {
    private data class Cached(val at: Long, val data: ChartData)

    private val cache = HashMap<String, Cached>()
    private val mutex = Mutex()

    private fun now() = System.currentTimeMillis() / 1000

    suspend fun chart(symbol: String, r: ChartRange, force: Boolean = false): ChartData {
        val key = "$symbol|${r.name}"
        if (!force) mutex.withLock { cache[key]?.let { if (now() - it.at < r.ttlSec) return it.data } }
        val d = yahoo.chart(symbol, r.range, r.interval, r.prePost)
        mutex.withLock { cache[key] = Cached(now(), d) }
        return d
    }

    suspend fun chartRaw(symbol: String, range: String, interval: String, ttl: Long = 600): ChartData {
        val key = "$symbol|$range|$interval"
        mutex.withLock { cache[key]?.let { if (now() - it.at < ttl) return it.data } }
        val d = yahoo.chart(symbol, range, interval, false)
        mutex.withLock { cache[key] = Cached(now(), d) }
        return d
    }

    /** Par de Yahoo para convertir [currency] a EUR y factor (GBp = peniques). */
    private fun fxPair(currency: String): Pair<String, Double>? = when (currency) {
        "EUR" -> null
        "GBp", "GBX" -> "GBPEUR=X" to 0.01
        "ILA" -> "ILSEUR=X" to 0.01
        "ZAc" -> "ZAREUR=X" to 0.01
        else -> "${currency.uppercase()}EUR=X" to 1.0
    }

    suspend fun seriesEur(symbol: String, r: ChartRange, force: Boolean = false): EurSeries {
        val d = chart(symbol, r, force)
        val pair = fxPair(d.currency)
        if (pair == null) {
            return EurSeries(symbol, d.currency, d.points, d.points, d.previousClose, 1.0, d)
        }
        val (fxSym, factor) = pair
        val fx = runCatching { chart(fxSym, if (r == ChartRange.D1) ChartRange.D5 else r) }.getOrNull()
        val fxPts = fx?.points.orEmpty()
        val fxNow = (fx?.regularPrice ?: fxPts.lastOrNull()?.v ?: 1.0) * factor
        fun rateAt(t: Long): Double {
            if (fxPts.isEmpty()) return fxNow
            var lo = 0
            var hi = fxPts.size - 1
            if (t < fxPts[0].t) return fxPts[0].v * factor
            while (lo < hi) {
                val mid = (lo + hi + 1) / 2
                if (fxPts[mid].t <= t) lo = mid else hi = mid - 1
            }
            return fxPts[lo].v * factor
        }
        val eur = d.points.map { PricePoint(it.t, it.v * rateAt(it.t)) }
        val prevEur = d.previousClose?.let { pc -> pc * (d.points.firstOrNull()?.let { rateAt(it.t - 3600) } ?: fxNow) }
        return EurSeries(symbol, d.currency, eur, d.points, prevEur, fxNow, d)
    }

    suspend fun quote(symbol: String, isFund: Boolean = false, force: Boolean = false): Quote {
        if (isFund) return navQuote(symbol)
        val s = seriesEur(symbol, ChartRange.D1, force)
        val d = s.raw
        val last = s.points.lastOrNull()
        val regular = d.regularPrice ?: d.points.lastOrNull()?.v ?: 0.0
        val regularEur = regular * s.fxNow
        val lastEur = last?.v ?: regularEur
        val lastT = last?.t ?: (d.regularTime ?: now())
        val inExt = d.regularEnd != null && d.regularStart != null && (lastT >= d.regularEnd || lastT < d.regularStart)
        val prev = s.prevCloseEur
        val dayPct = prev?.takeIf { it > 0 }?.let { (regularEur / it - 1) * 100 }
        val extPct = if (inExt && regularEur > 0) (lastEur / regularEur - 1) * 100 else null
        val totalPct = prev?.takeIf { it > 0 }?.let { (lastEur / it - 1) * 100 }
        return Quote(symbol, d.currency, lastEur, regularEur, prev, dayPct, extPct?.takeIf { kotlin.math.abs(it) > 0.001 },
            totalPct, d.marketState, lastT, s.fxNow, last?.let { s.pointsOrig.last().v } ?: regular)
    }

    /** Fondos: valor liquidativo diario. */
    suspend fun navQuote(symbol: String): Quote {
        val d = chartRaw(symbol, "1mo", "1d", ttl = 1800)
        val pair = fxPair(d.currency)
        val fx = if (pair == null) 1.0 else runCatching { chartRaw(pair.first, "5d", "1d").regularPrice }.getOrNull()?.times(pair.second) ?: 1.0
        val pts = d.points
        val last = pts.lastOrNull()?.v ?: d.regularPrice ?: 0.0
        val prev = if (pts.size >= 2) pts[pts.size - 2].v else d.previousClose
        val pct = prev?.takeIf { it > 0 }?.let { (last / it - 1) * 100 }
        return Quote(symbol, d.currency, last * fx, last * fx, prev?.times(fx), pct, null, pct, "NAV",
            pts.lastOrNull()?.t ?: now(), fx, last, isNavOnly = true)
    }

    suspend fun search(q: String) = yahoo.search(q)
}
