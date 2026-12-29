package com.javier.finanzas

import com.javier.finanzas.data.LotEntity
import com.javier.finanzas.data.LotType
import com.javier.finanzas.data.PricePoint
import com.javier.finanzas.domain.Finance
import com.javier.finanzas.domain.Insights
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InsightsTest {
    private fun lot(id: Long, type: String, day: Long, q: Double, p: Double, fee: Double = 0.0) = LotEntity(id, 1, type, day, q, p, fee)

    @Test fun ventasPorFifo() {
        val lots = listOf(lot(1, LotType.BUY, 10, 10.0, 10.0, 1.0), lot(2, LotType.BUY, 20, 10.0, 20.0), lot(3, LotType.SELL, 30, 15.0, 30.0, 1.0))
        val s = Finance.sales(lots).single()
        // coste: 10×10,1 + 5×20 = 201; ingreso: 15×30 − 1 = 449
        assertEquals(201.0, s.cost, 1e-6); assertEquals(248.0, s.gain, 1e-6)
        assertEquals(100.0, Finance.costAt(lots, 31L * 86400 + 40_000), 1e-6)
        assertEquals(101.0, Finance.costAt(lots, 12L * 86400), 1e-6)
    }

    @Test fun comparacionConIndice() {
        val idx = (0L..40L).map { PricePoint(it * 86400 + 60_000, if (it < 25) 50.0 else 100.0) }
        val lots = listOf(lot(1, LotType.BUY, 10, 10.0, 10.0), lot(2, LotType.SELL, 30, 5.0, 10.0))
        assertEquals(2.0, Finance.unitsIfIndex(lots, idx, 15L * 86400), 1e-6)
        assertEquals(1.5, Finance.unitsIfIndex(lots, idx, 35L * 86400), 1e-6)
    }

    @Test fun repartos() {
        val sec = Insights.sectors(Sample.positions, Sample.backend)
        assertEquals(100.0, sec.sumOf { it.pct }, 1e-6)
        assertEquals(Sample.positions.filter { it.held }.sumOf { it.value }, sec.sumOf { it.eur }, 1e-6)
        val nv = Insights.realExposure(Sample.positions, Sample.backend).first { it.name.startsWith("N", true) && it.direct > 0 }
        assertEquals(13 * 121.0, nv.direct, 1e-6); assertEquals(870 * 14.2 * 0.053, nv.viaFunds, 1e-6)
    }

    @Test fun historial() {
        val res = Insights.results(Sample.positions)
        assertEquals(6, res.size)
        val itx = res.first { it.position.asset.symbol == "ITX.MC" }
        assertEquals(0.0, itx.open, 0.0); assertEquals(10 * 54.5 - 1 - (10 * 47.0 + 1), itx.total, 1e-6)
        assertTrue(Insights.operations(Sample.positions).filter { it.lot.type == LotType.SELL }.all { it.sale != null })
    }

    @Test fun agendaYNoticias() {
        assertEquals(listOf("a", "b", "c", "d"), Insights.week(Sample.backend, 7, Sample.today).map { it.id })
        assertEquals(listOf("n1"), Insights.freshNews(Sample.backend, 3).map { it.id })
    }

    @Test fun operaciones() {
        fun l(id: Long, t: String, d: Long, q: Double) = com.javier.finanzas.data.LotEntity(id, 1, t, d, q, 10.0)
        assertTrue(com.javier.finanzas.domain.Finance.oversold(listOf(l(1, LotType.BUY, 10, 5.0), l(2, LotType.SELL, 9, 1.0))))
        assertTrue(!com.javier.finanzas.domain.Finance.oversold(listOf(l(3, LotType.BUY, 10, 5.0), l(2, LotType.SELL, 10, 5.0))))
        assertEquals(1234.56, com.javier.finanzas.domain.Finance.parseNum("1.234,56")!!, 0.0); assertEquals(0.125, com.javier.finanzas.domain.Finance.parseNum("0.125")!!, 0.0)
        val pts = listOf(0L, 1L, 1L, 3L).mapIndexed { i, d -> com.javier.finanzas.data.PricePoint(d * 86400 + 40000 + i, 10.0 + i) }
        assertEquals(2, com.javier.finanzas.domain.Finance.markerIndex(pts, 1, 12.1)); assertEquals(2, com.javier.finanzas.domain.Finance.markerIndex(pts, 2, 0.0))
        assertEquals(null, com.javier.finanzas.domain.Finance.markerIndex(pts, -1, 0.0))
    }

    @Test fun impactoDeCompra() {
        val p = Sample.positions.first { it.asset.symbol == "PLTR" }
        val i = Insights.buyImpact(p, Sample.positions, Sample.backend, 1760.0)!!
        assertEquals(10.0, i.units, 1e-6); assertEquals(0.0, i.weightBefore, 0.0); assertEquals(176.0, i.avgAfter, 1e-6)
        assertTrue(i.sectorAfter > i.sectorBefore)
    }
}
