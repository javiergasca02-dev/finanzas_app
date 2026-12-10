package com.javier.finanzas.domain

import com.javier.finanzas.data.BContrib
import com.javier.finanzas.data.BNews
import com.javier.finanzas.data.BackendOutput
import com.javier.finanzas.data.Position
import com.javier.finanzas.data.asStringList
import com.javier.finanzas.data.asText
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Resumen del día de un fondo o una acción: qué ha pasado, por qué y qué puede implicar,
 * con sus noticias ordenadas por importancia.
 */
data class Brief(
    val key: String,
    val assetId: Long,
    val isFund: Boolean,
    val name: String,
    val title: String,
    val why: String?,
    val consequences: String?,
    val watch: List<String>,
    val changePct: Double?,
    val valueEur: Double,
    val weightPct: Double,
    val priority: Double,
    val news: List<BNews>,
    val keyNews: List<BNews>,
    val drivers: List<BContrib>,
    val generatedBy: String?,
    val notable: Boolean,
) {
    val hasWarning: Boolean get() = keyNews.any { it.warning != null }
}

object Briefs {

    /**
     * Orden: peso de la posición en tu patrimonio (raíz cuadrada, para que un movimiento fuerte de una
     * posición pequeña también suba) × (base + tamaño del movimiento + importancia de su mejor noticia).
     */
    fun build(positions: List<Position>, backend: BackendOutput?, sharpPct: Double): List<Brief> {
        val held = positions.filter { it.held }
        val total = held.sumOf { it.value }.takeIf { it > 0 } ?: 1.0
        val news = backend?.news.orEmpty()
        val byId = news.associateBy { it.id }
        val out = mutableListOf<Brief>()

        for (p in positions) {
            if (!p.held && p.asset.role != "favorito") continue
            val w = if (p.held) p.value / total else 0.0
            if (p.asset.isFund) {
                val f = backend?.funds?.get(p.asset.id.toString())
                val change = f?.estimatedChangePct ?: p.quote?.dayPct
                val fnews = news.filter { p.asset.id.toString() in it.funds }.sortedByDescending { it.score }
                val br = f?.brief
                val keyIds = br?.get("noticias_clave").asStringList()
                val keyNews = keyIds.mapNotNull { byId[it] }.ifEmpty { fnews.take(3) }
                val drivers = (f?.contributorsNeg.orEmpty().take(3) + f?.contributorsPos.orEmpty().take(3))
                    .sortedByDescending { abs(it.contributionPts ?: 0.0) }
                val title = br?.get("titular")?.asText()?.takeIf { it.isNotBlank() } ?: fundTemplate(p.asset.name, change, drivers)
                out += make("fund:${p.asset.id}", p, true, title, br?.get("porque")?.asText() ?: f?.explanation,
                    br?.get("consecuencias")?.asText(), br?.get("vigilar").asStringList(), change, w, fnews, keyNews, drivers,
                    br?.get("generated_by")?.asText(), sharpPct)
            } else {
                val b = backend?.assets?.get(p.asset.backendSymbol)
                val change = p.quote?.totalPct
                val snews = news.filter { p.asset.backendSymbol in it.tickers }.sortedByDescending { it.score }
                val an = b?.analysis
                val keyNews = an?.get("noticias_clave").asStringList().mapNotNull { byId[it] }.ifEmpty { snews.take(3) }
                val title = an?.get("resumen_hoy")?.asText()?.takeIf { it.isNotBlank() } ?: stockTemplate(p.asset.name, change, snews.firstOrNull())
                out += make("stock:${p.asset.backendSymbol}", p, false, title, an?.get("situacion")?.asText(),
                    an?.get("consecuencias")?.asText(), an?.get("vigilar").asStringList(), change, w, snews, keyNews,
                    emptyList(), an?.get("generated_by")?.asText(), sharpPct)
            }
        }
        return out.sortedByDescending { it.priority }
    }

    private fun make(
        key: String, p: Position, isFund: Boolean, title: String, why: String?, cons: String?, watch: List<String>,
        change: Double?, w: Double, all: List<BNews>, keyNews: List<BNews>, drivers: List<BContrib>, by: String?, sharpPct: Double,
    ): Brief {
        val move = min(3.0, abs(change ?: 0.0) / sharpPct.coerceAtLeast(0.5))
        val newsImp = min(1.0, (all.firstOrNull()?.score ?: 0.0) / 2.5)
        val base = if (isFund) 0.6 else 0.3
        val weightFactor = if (p.held) sqrt(w) else 0.08
        val priority = weightFactor * (base + move + newsImp)
        // ¿merece aparecer en el widget? Fondos siempre; acciones si se mueven bastante o hay una noticia muy relevante
        val notable = isFund || abs(change ?: 0.0) >= sharpPct / 2 || (all.firstOrNull()?.score ?: 0.0) >= 1.5
        return Brief(key, p.asset.id, isFund, p.asset.name, title, why?.takeIf { it.isNotBlank() }, cons?.takeIf { it.isNotBlank() },
            watch, change, p.value, w * 100, priority, all, keyNews, drivers, by, notable)
    }

    private fun pctTxt(v: Double?) = v?.let { "%+.2f%%".format(it) } ?: ""

    private fun fundTemplate(name: String, ch: Double?, drivers: List<BContrib>): String {
        if (ch == null) return name
        val lead = drivers.filter { (it.contributionPts ?: 0.0) * ch > 0 }.take(2)
        val who = lead.joinToString(" y ") { "${it.name} (${pctTxt(it.returnPct)})" }
        return "$name ${pctTxt(ch)}" + if (who.isNotBlank()) ": ${if (ch < 0) "lastran" else "empujan"} $who" else ""
    }

    private fun stockTemplate(name: String, ch: Double?, top: BNews?): String =
        "$name ${pctTxt(ch)}" + (top?.takeIf { it.score >= 0.8 }?.let { ": " + (it.summary ?: it.title) } ?: "")
}
