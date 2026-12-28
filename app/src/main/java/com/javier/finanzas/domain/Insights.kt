package com.javier.finanzas.domain

import com.javier.finanzas.data.BEvent
import com.javier.finanzas.data.BNews
import com.javier.finanzas.data.BackendOutput
import com.javier.finanzas.data.LotEntity
import com.javier.finanzas.data.LotType
import com.javier.finanzas.data.Position
import java.time.LocalDate
import java.time.OffsetDateTime

data class Slice(val name: String, val eur: Double, val pct: Double)

/** Cuánto dinero tienes de verdad en una empresa: acciones directas + lo que hay dentro de tus fondos. */
data class RealExposure(val name: String, val direct: Double, val viaFunds: Double, val pct: Double) {
    val total get() = direct + viaFunds
}

/** Balance de un valor desde la primera compra. */
data class AssetResult(
    val position: Position,
    val bought: Double,
    val sold: Double,
    val realized: Double,
    val open: Double,
) {
    val total get() = realized + open
    val pct get() = if (bought > 0) total / bought * 100 else 0.0
}

data class Operation(val position: Position, val lot: LotEntity, val sale: Finance.Sale?) {
    val amount get() = lot.quantity * lot.priceEur + if (lot.type == LotType.BUY) lot.feesEur else -lot.feesEur
}

/** Cálculos para las pantallas de cartera, agenda y noticias. Sin Android, para poder probarlos. */
object Insights {
    const val UNKNOWN = "Sin clasificar"

    private fun slices(m: Map<String, Double>): List<Slice> {
        val total = m.values.sum().takeIf { it > 0 } ?: return emptyList()
        return m.map { (k, v) -> Slice(k, v, v / total * 100) }.sortedWith(compareBy({ it.name == UNKNOWN }, { -it.eur }))
    }

    fun sectorMap(held: List<Position>, b: BackendOutput?): Map<String, Double> {
        val m = LinkedHashMap<String, Double>()
        for (p in held) {
            if (p.asset.isFund) {
                val w = b?.funds?.get(p.asset.id.toString())?.sectorWeights.orEmpty()
                val sum = w.values.sum()
                if (sum <= 0) m.merge(UNKNOWN, p.value, Double::plus)
                else w.forEach { (k, v) -> m.merge(k, p.value * v / sum, Double::plus) }
            } else {
                m.merge(b?.assets?.get(p.asset.backendSymbol)?.fundamentals?.sectorEs ?: UNKNOWN, p.value, Double::plus)
            }
        }
        return m
    }

    fun sectors(positions: List<Position>, b: BackendOutput?) = slices(sectorMap(positions.filter { it.held }, b))

    fun countries(positions: List<Position>, b: BackendOutput?): List<Slice> {
        val m = LinkedHashMap<String, Double>()
        for (p in positions.filter { it.held }) {
            val c = if (p.asset.isFund) {
                if ((p.asset.proxyIndex ?: "SP500") == "SP500") "EE. UU." else "Global (fondo)"
            } else b?.assets?.get(p.asset.backendSymbol)?.fundamentals?.country ?: UNKNOWN
            m.merge(c, p.value, Double::plus)
        }
        return slices(m)
    }

    fun realExposure(positions: List<Position>, b: BackendOutput?): List<RealExposure> {
        val held = positions.filter { it.held }
        val total = held.sumOf { it.value }.takeIf { it > 0 } ?: return emptyList()
        val names = HashMap<String, String>()
        val direct = HashMap<String, Double>()
        val via = HashMap<String, Double>()
        for (p in held) {
            if (p.asset.isFund) b?.funds?.get(p.asset.id.toString())?.topHoldings?.forEach { h ->
                names.putIfAbsent(h.symbol, h.name)
                via.merge(h.symbol, p.value * h.weight / 100, Double::plus)
            } else {
                names[p.asset.backendSymbol] = p.asset.name
                direct.merge(p.asset.backendSymbol, p.value, Double::plus)
            }
        }
        return names.map { (s, n) ->
            val d = direct[s] ?: 0.0
            val v = via[s] ?: 0.0
            RealExposure(n, d, v, (d + v) / total * 100)
        }.sortedByDescending { it.total }
    }

    /** Avisos sencillos sobre el reparto. */
    fun diversification(positions: List<Position>, b: BackendOutput?): List<String> {
        val out = mutableListOf<String>()
        realExposure(positions, b).firstOrNull()?.let {
            if (it.pct >= 20) out += "${it.name} es el ${"%.0f".format(it.pct)} % de tu dinero" +
                (if (it.viaFunds > 0 && it.direct > 0) " contando lo que hay dentro de tu fondo" else "") + "."
        }
        sectors(positions, b).firstOrNull { it.name != UNKNOWN }?.let {
            if (it.pct >= 40) out += "${it.name} pesa un ${"%.0f".format(it.pct)} %: si ese sector cae, lo notarás mucho."
        }
        return out
    }

    // ------------------------------------------------------------ histórico
    fun results(positions: List<Position>): List<AssetResult> = positions.filter { it.lots.isNotEmpty() }.map { p ->
        AssetResult(
            p,
            bought = p.lots.filter { it.type == LotType.BUY }.sumOf { it.quantity * it.priceEur + it.feesEur },
            sold = p.lots.filter { it.type == LotType.SELL }.sumOf { it.quantity * it.priceEur - it.feesEur },
            realized = p.fifo.realizedEur,
            open = if (p.held) p.pl else 0.0,
        )
    }.sortedByDescending { it.total }

    fun operations(positions: List<Position>): List<Operation> = positions.flatMap { p ->
        val sales = Finance.sales(p.lots).associateBy { it.lot.id }
        p.lots.map { Operation(p, it, if (it.type == LotType.SELL) sales[it.id] else null) }
    }.sortedWith(compareByDescending<Operation> { it.lot.epochDay }.thenByDescending { it.lot.id })

    // ------------------------------------------------------------ agenda y noticias
    fun week(b: BackendOutput?, days: Int, today: LocalDate = Finance.today()): List<BEvent> = b?.agenda.orEmpty().filter {
        val d = runCatching { LocalDate.parse(it.date) }.getOrNull() ?: return@filter false
        !d.isBefore(today) && d.isBefore(today.plusDays(days.toLong()))
    }

    fun freshNews(b: BackendOutput?, maxDays: Int): List<BNews> {
        val limit = OffsetDateTime.now().minusDays(maxDays.toLong())
        return b?.news.orEmpty().filter { runCatching { OffsetDateTime.parse(it.published).isAfter(limit) }.getOrDefault(true) }
    }

    // ------------------------------------------------------------ antes de comprar
    data class BuyImpact(
        val weightBefore: Double, val weightAfter: Double,
        val sector: String?, val sectorBefore: Double, val sectorAfter: Double,
        val avgBefore: Double?, val avgAfter: Double, val units: Double,
    )

    fun buyImpact(p: Position, positions: List<Position>, b: BackendOutput?, amount: Double): BuyImpact? {
        val price = p.quote?.priceEur?.takeIf { it > 0 } ?: return null
        val held = positions.filter { it.held }
        val total = held.sumOf { it.value }
        val now = if (p.held) p.value else 0.0
        val units = amount / price
        val sector = b?.assets?.get(p.asset.backendSymbol)?.fundamentals?.sectorEs
        val sec = sector?.let { sectorMap(held, b)[it] } ?: 0.0
        fun share(x: Double, t: Double) = if (t > 0) x / t * 100 else 0.0
        return BuyImpact(
            share(now, total), share(now + amount, total + amount), sector, share(sec, total), share(sec + amount, total + amount),
            if (p.held) p.fifo.avgCost else null, (p.fifo.cost + amount) / (p.qty + units), units,
        )
    }

    enum class Verdict(val title: String) { GOOD("Tiene buena pinta"), MIXED("Hay dudas"), WAIT("Mejor esperar"), NONE("Sin datos suficientes") }

    fun verdict(scores: List<com.javier.finanzas.data.BScore>): Pair<Verdict, Int> {
        if (scores.size < 3) return Verdict.NONE to 0
        val avg = scores.map { it.score }.average().toInt()
        val weak = scores.count { it.score < 30 }
        val v = when {
            avg >= 62 && weak == 0 -> Verdict.GOOD
            avg < 42 || weak >= 3 -> Verdict.WAIT
            else -> Verdict.MIXED
        }
        return v to avg
    }
}
