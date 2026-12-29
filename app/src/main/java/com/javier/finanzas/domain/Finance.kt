package com.javier.finanzas.domain

import com.javier.finanzas.data.BSignal
import com.javier.finanzas.data.LotEntity
import com.javier.finanzas.data.LotType
import java.time.LocalDate
import java.time.ZoneId

/** Lote que queda en cartera tras aplicar las ventas por FIFO (como exige Hacienda). */
data class OpenLot(val epochDay: Long, val qty: Double, val unitCost: Double)

data class FifoResult(val open: List<OpenLot>, val realizedEur: Double) {
    val qty: Double get() = open.sumOf { it.qty }
    val cost: Double get() = open.sumOf { it.qty * it.unitCost }
    val avgCost: Double get() = if (qty > 1e-9) cost / qty else 0.0
}

object Finance {

    fun fifo(lots: List<LotEntity>): FifoResult {
        val open = ArrayDeque<OpenLot>()
        var realized = 0.0
        for (l in lots.sortedWith(compareBy({ it.epochDay }, { it.type != LotType.BUY }, { it.id }))) {
            if (l.type == LotType.BUY) {
                val unit = l.priceEur + (if (l.quantity > 0) l.feesEur / l.quantity else 0.0)
                open.addLast(OpenLot(l.epochDay, l.quantity, unit))
            } else {
                var toSell = l.quantity
                val proceedsUnit = l.priceEur - (if (l.quantity > 0) l.feesEur / l.quantity else 0.0)
                while (toSell > 1e-12 && open.isNotEmpty()) {
                    val first = open.removeFirst()
                    val used = minOf(first.qty, toSell)
                    realized += used * (proceedsUnit - first.unitCost)
                    toSell -= used
                    if (first.qty - used > 1e-12) open.addFirst(first.copy(qty = first.qty - used))
                }
            }
        }
        return FifoResult(open.toList(), realized)
    }

    /** ¿En algún momento se vende más de lo que había? */
    fun oversold(lots: List<LotEntity>): Boolean {
        var q = 0.0
        return lots.sortedWith(compareBy({ it.epochDay }, { it.type != LotType.BUY }, { it.id })).any {
            q += if (it.type == LotType.BUY) it.quantity else -it.quantity
            q < -1e-6
        }
    }

    /** Admite coma o punto decimal y puntos de millar si hay coma (1.234,56). */
    fun parseNum(s: String): Double? {
        val t = s.trim()
        return (if (',' in t) t.replace(".", "").replace(',', '.') else t).toDoubleOrNull()?.takeIf { it.isFinite() }
    }

    /** Punto del gráfico donde dibujar una operación: el de ese día con el precio más parecido. Null si es anterior al gráfico. */
    fun markerIndex(points: List<com.javier.finanzas.data.PricePoint>, epochDay: Long, price: Double, zone: ZoneId = ZoneId.of("Europe/Madrid")): Int? {
        val days = points.map { java.time.Instant.ofEpochSecond(it.t).atZone(zone).toLocalDate().toEpochDay() }
        if (days.isEmpty() || epochDay < days.first()) return null
        return days.indices.filter { days[it] == epochDay }.minByOrNull { kotlin.math.abs(points[it].v - price) } ?: days.indexOfLast { it <= epochDay }
    }

    /** Participaciones que tenías en un instante (segundos epoch). */
    fun qtyAt(lots: List<LotEntity>, epochSec: Long, zone: ZoneId = ZoneId.of("Europe/Madrid")): Double {
        val day = java.time.Instant.ofEpochSecond(epochSec).atZone(zone).toLocalDate().toEpochDay()
        return lots.filter { it.epochDay <= day }.sumOf { if (it.type == LotType.BUY) it.quantity else -it.quantity }
    }

    /** Una venta con lo que se ganó en ella (coste FIFO). */
    data class Sale(val lot: LotEntity, val cost: Double, val gain: Double) {
        val pct: Double get() = if (cost > 0) gain / cost * 100 else 0.0
    }

    fun sales(lots: List<LotEntity>): List<Sale> {
        val sorted = lots.sortedWith(compareBy({ it.epochDay }, { it.type != LotType.BUY }, { it.id }))
        val out = mutableListOf<Sale>()
        for ((i, l) in sorted.withIndex()) {
            if (l.type != LotType.SELL) continue
            val before = fifo(sorted.subList(0, i))
            val after = fifo(sorted.subList(0, i + 1))
            out += Sale(l, before.cost - after.cost, after.realizedEur - before.realizedEur)
        }
        return out
    }

    private fun dayOf(epochSec: Long) =
        java.time.Instant.ofEpochSecond(epochSec).atZone(ZoneId.of("Europe/Madrid")).toLocalDate().toEpochDay()

    /** Dinero invertido (coste de lo que tenías) en un instante. */
    fun costAt(lots: List<LotEntity>, epochSec: Long): Double {
        val day = dayOf(epochSec)
        return fifo(lots.filter { it.epochDay <= day }).cost
    }

    fun priceAt(series: List<com.javier.finanzas.data.PricePoint>, t: Long): Double =
        (series.lastOrNull { it.t <= t } ?: series.first()).v

    /** Participaciones de un índice si cada compra (y venta) se hubiera hecho en él por el mismo importe. */
    fun unitsIfIndex(lots: List<LotEntity>, index: List<com.javier.finanzas.data.PricePoint>, t: Long): Double {
        val day = dayOf(t)
        var units = 0.0
        for (l in lots.filter { it.epochDay <= day }.sortedBy { it.epochDay }) {
            val price = priceAt(index, l.epochDay * 86400 + 72_000)
            val eur = l.quantity * l.priceEur
            units += if (l.type == LotType.BUY) (eur + l.feesEur) / price else -(eur - l.feesEur) / price
        }
        return units.coerceAtLeast(0.0)
    }

    // ----------------------------------------------------------------- fiscalidad
    /** Escala del ahorro (IRPF, territorio común). Editable si cambia la ley. */
    val SAVINGS_BRACKETS = listOf(
        6_000.0 to 0.19,
        50_000.0 to 0.21,
        200_000.0 to 0.23,
        300_000.0 to 0.27,
        Double.MAX_VALUE to 0.30,
    )

    fun savingsTax(base: Double, alreadyInBase: Double = 0.0): Double {
        if (base <= 0) return 0.0
        var tax = 0.0
        var lower = 0.0
        val from = alreadyInBase
        val to = alreadyInBase + base
        for ((upper, rate) in SAVINGS_BRACKETS) {
            val a = maxOf(lower, from)
            val b = minOf(upper, to)
            if (b > a) tax += (b - a) * rate
            lower = upper
        }
        return tax
    }

    data class SellSimulation(
        val qty: Double,
        val proceeds: Double,
        val costFifo: Double,
        val gain: Double,
        val tax: Double,
        val net: Double,
        val lotsUsed: List<Pair<OpenLot, Double>>,
    )

    fun simulateSell(lots: List<LotEntity>, qty: Double, priceEur: Double, feesEur: Double = 0.0, otherGainsYear: Double = 0.0): SellSimulation {
        val open = fifo(lots).open
        var left = qty
        var cost = 0.0
        val used = mutableListOf<Pair<OpenLot, Double>>()
        for (o in open) {
            if (left <= 1e-12) break
            val u = minOf(o.qty, left)
            cost += u * o.unitCost
            used += o to u
            left -= u
        }
        val sold = qty - left
        val proceeds = sold * priceEur - feesEur
        val gain = proceeds - cost
        val tax = savingsTax(gain, otherGainsYear.coerceAtLeast(0.0))
        return SellSimulation(sold, proceeds, cost, gain, tax, proceeds - tax, used)
    }

    // ----------------------------------------------------------------- recomendación personal
    enum class Tone { POSITIVE, NEUTRAL, CAUTION, NEGATIVE }

    data class PersonalRec(val title: String, val tone: Tone, val lines: List<String>)

    /**
     * Aplica tu regla: no vender con menos de [thresholdPct]% de beneficio.
     * [gainPct] = rentabilidad actual de tu posición (null si no la tienes).
     */
    fun personal(signal: BSignal?, gainPct: Double?, thresholdPct: Double, isHolding: Boolean, maxLossPct: Double = 0.0): PersonalRec {
        val lines = mutableListOf<String>()
        if (signal == null) {
            return PersonalRec("Sin análisis todavía", Tone.NEUTRAL,
                listOf("El servidor aún no ha analizado este valor. Revisa Ajustes → Servidor."))
        }
        val modelTxt = "Modelo: ${signal.action.uppercase()} (puntuación ${"%.2f".format(signal.score)}, confianza ${signal.confidence})."
        lines += modelTxt
        if (!isHolding) {
            return when (signal.action) {
                "comprar" -> PersonalRec("Posible punto de entrada", Tone.POSITIVE, lines + "Los datos acompañan; revisa soportes cercanos para elegir precio de entrada.")
                "vender" -> PersonalRec("No comprar por ahora", Tone.NEGATIVE, lines + "Las señales son negativas: mejor esperar a que mejoren.")
                else -> PersonalRec("Esperar", Tone.NEUTRAL, lines + "Sin señal clara de entrada.")
            }
        }
        val g = gainPct ?: 0.0
        val reached = g >= thresholdPct
        lines += "Tu rentabilidad: ${"%+.1f".format(g)}% · tu mínimo para vender: +${"%.0f".format(thresholdPct)}%."
        if (maxLossPct > 0 && g <= -maxLossPct) {
            lines += "⚠️ La pérdida supera tu aviso de -${"%.0f".format(maxLossPct)}%. Revisa si tu tesis de inversión sigue vigente."
        }
        if (signal.deteriorating) {
            lines += "⚠️ Los fundamentales o la tendencia se están deteriorando: revisa si los motivos por los que compraste siguen en pie."
        }
        return when (signal.action) {
            "vender" -> if (reached) {
                PersonalRec("Considerar vender o recoger parte", Tone.CAUTION, lines + "El modelo es negativo y ya superas tu objetivo de beneficio.")
            } else {
                PersonalRec("Mantener (tu regla del +${"%.0f".format(thresholdPct)}%)", if (signal.deteriorating) Tone.NEGATIVE else Tone.CAUTION,
                    lines + "El modelo es negativo, pero aún no alcanzas tu beneficio mínimo. Tu regla dice mantener; vigila los soportes.")
            }
            "comprar" -> PersonalRec(if (reached) "Mantener (objetivo alcanzado)" else "Mantener / ampliar", Tone.POSITIVE,
                lines + if (reached) "Las señales siguen siendo positivas: dejar correr el beneficio es razonable." else "Las señales son positivas.")
            else -> PersonalRec(if (reached) "Mantener — puedes asegurar parte" else "Mantener", Tone.NEUTRAL,
                lines + if (reached) "Has alcanzado tu objetivo; sin señal clara de venta." else "Sin señal clara.")
        }
    }

    fun today(): LocalDate = LocalDate.now(ZoneId.of("Europe/Madrid"))
}
