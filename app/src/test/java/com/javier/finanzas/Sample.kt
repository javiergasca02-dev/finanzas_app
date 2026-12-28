package com.javier.finanzas

import com.javier.finanzas.data.*
import com.javier.finanzas.domain.Finance
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.LocalDate
import java.time.OffsetDateTime
import kotlin.math.sin

/** Cartera inventada para las capturas y las pruebas. */
object Sample {
    val today: LocalDate = LocalDate.of(2027, 1, 25)
    private var lotId = 0L
    private fun buy(a: Long, d: String, q: Double, p: Double) = LotEntity(++lotId, a, LotType.BUY, LocalDate.parse(d).toEpochDay(), q, p, 1.0)
    private fun sell(a: Long, d: String, q: Double, p: Double) = LotEntity(++lotId, a, LotType.SELL, LocalDate.parse(d).toEpochDay(), q, p, 1.0)
    private fun pos(id: Long, name: String, sym: String, price: Double, day: Double, lots: List<LotEntity>, fund: Boolean = false, role: String = Role.HOLDING): Position {
        val a = AssetEntity(id = id, kind = if (fund) AssetKind.FUND else AssetKind.STOCK, symbol = sym, name = name, role = role, proxyIndex = if (fund) "SP500" else null)
        val prev = price / (1 + day / 100)
        return Position(a, lots, Finance.fifo(lots), Quote(sym, "USD", price, price, prev, day, null, day, "REGULAR", 0, 1.0, price))
    }

    val positions = listOf(
        pos(1, "Fidelity S&P 500", "0PF", 14.2, 0.42, listOf(buy(1, "2025-09-10", 420.0, 11.9), buy(1, "2026-04-14", 300.0, 12.4), buy(1, "2026-11-20", 150.0, 13.9)), fund = true),
        pos(2, "NVIDIA", "NVDA", 121.0, -3.8, listOf(buy(2, "2025-10-02", 12.0, 98.0), buy(2, "2026-06-11", 6.0, 131.0), sell(2, "2026-09-03", 5.0, 162.0))),
        pos(3, "Banco Santander", "SAN.MC", 10.7, 1.1, listOf(buy(3, "2025-11-19", 90.0, 7.4))),
        pos(4, "ASML Holding", "ASML.AS", 1298.0, 0.9, listOf(buy(4, "2026-02-05", 1.0, 1010.0))),
        pos(5, "Iberdrola", "IBE.MC", 17.9, -0.4, listOf(buy(5, "2026-07-08", 40.0, 18.6))),
        pos(6, "Inditex", "ITX.MC", 51.0, 0.2, listOf(buy(6, "2025-12-01", 10.0, 47.0), sell(6, "2026-10-15", 10.0, 54.5))),
        pos(7, "Palantir", "PLTR", 176.0, 2.3, emptyList(), role = Role.FAVORITE),
        pos(8, "Novo Nordisk", "NVO", 44.0, -1.2, emptyList(), role = Role.FAVORITE),
    )

    val lookup by lazy { pos(20, "Rocket Lab", "RKLB", 61.0, 4.2, emptyList(), role = Role.LOOKUP) }

    private fun score(vararg s: Int) = listOf("Precio" to "Pagas 81 veces el beneficio esperado; ajustado a su crecimiento (PEG 1,4) es razonable.",
        "Crecimiento" to "Respecto a hace un año: ventas +96 % y beneficio +144 %.", "Solidez" to "Se queda 50 € de cada 100 que vende; deuda baja.",
        "Analistas" to "Opinión favorable, fiabilidad media.", "Momento" to "La tendencia del precio acompaña.", "Estabilidad" to "Se mueve de media un 3,7 % al día.")
        .mapIndexed { i, (n, t) -> BScore(n.lowercase(), n, s[i], t) }
    private val analysts = BAnalysts(63, "Favorable", "baja", 65, BAnalystCounts(11, 40, 12, 2, 0), 56.0, 233.4, 220.0, 360.0, 135.0, 141.0,
        listOf(BAnalystChange("2026-12-09", "Canaccord Genuity", "Comprar", "inicia", 180.0), BAnalystChange("2026-12-08", "Argus Research", "Neutral", "rebaja", 175.0, 220.0)),
        listOf("78 % recomienda comprar (65 analistas).", "Ven margen de subida: +56 % hasta el precio que calculan."),
        listOf("Últimas revisiones de precio objetivo: 0 al alza y 13 a la baja.", "Su opinión empeora respecto a hace 3 meses (-17 puntos)."), "Los analistas suelen ser optimistas.")
    private fun asset(sym: String, name: String, sector: String, country: String, s: List<BScore>, action: String = "mantener") = sym to BAsset(sym, name,
        fundamentals = BFundamentals(sectorEs = sector, country = country, currency = "USD", pe = 32.0, forwardPe = 24.0, peg = 1.4, high52 = 212.0, low52 = 118.0, dividendYield = 0.02),
        technical = BTechnical(price = 141.0), signal = BSignal(action, 0.1), analysts = analysts, scorecard = s,
        analysis = buildJsonObject {
            put("resumen_simple", "$name sigue vendiendo mucho, pero la acción lleva semanas cayendo por miedo a que baje el gasto en IA.")
            put("resumen_hoy", "$name cae un 3,8 % por nuevos límites a la exportación de chips")
            put("opinion_analistas", "La mayoría recomienda comprar, pero todos están bajando su precio objetivo. Conviene no fiarse del objetivo medio.")
        })

    private val now = OffsetDateTime.now()
    val backend = BackendOutput(
        generatedAt = now.minusMinutes(18).toString(),
        assets = mapOf(
            asset("NVDA", "NVIDIA", "Tecnología", "EE. UU.", score(94, 100, 98, 63, 33, 13)), asset("SAN.MC", "Santander", "Finanzas", "España", score(94, 48, 90, 77, 8, 71)),
            asset("ASML.AS", "ASML", "Tecnología", "Países Bajos", score(54, 100, 97, 94, 40, 44)), asset("IBE.MC", "Iberdrola", "Servicios públicos", "España", score(50, 52, 45, 50, 48, 88)),
            asset("PLTR", "Palantir", "Tecnología", "EE. UU.", score(37, 100, 98, 72, 85, 38)), asset("NVO", "Novo Nordisk", "Salud", "Dinamarca", score(88, 20, 80, 44, 12, 40)),
        ),
        funds = mapOf("1" to BFundOut("1", "Fidelity S&P 500", proxy = "SP500", estimatedChangePct = 0.42,
            brief = buildJsonObject { put("titular", "El S&P 500 sube un 0,4 %: Apple (+1,9 %) y JPMorgan (+1,2 %) compensan la caída de NVIDIA"); put("porque", "Apple sube tras sus ventas navideñas.") },
            sectorWeights = mapOf("Tecnología" to 35.8, "Finanzas" to 12.5, "Salud" to 10.5, "Consumo cíclico" to 9.9, "Comunicación" to 9.2, "Industria" to 7.8, "Consumo básico" to 5.1, "Energía" to 3.6, "Servicios públicos" to 2.1, "Inmobiliario" to 1.9, "Materiales" to 1.6),
            topHoldings = listOf(BHolding("AAPL", "Apple", 7.85), BHolding("MSFT", "Microsoft", 5.4), BHolding("NVDA", "Nvidia Corp", 5.3)))),
        agenda = listOf(
            BEvent("a", "2027-01-25", "16:00", "macro", "Confianza del consumidor · EE. UU.", "Anticipa el gasto de los hogares.", "media"),
            BEvent("b", "2027-01-27", "07:00", "resultados", "ASML Holding presenta resultados", "Se espera beneficio por acción 7,40 EUR y ventas 9,6 mil M EUR. Suele moverse más de lo normal ese día.", "alta", "cartera", "ASML.AS"),
            BEvent("c", "2027-01-27", "20:00", "banco_central", "La Fed decide los tipos de interés", "Decisión a las 20:00 y rueda de prensa después. Suele mover toda la bolsa, incluido tu fondo.", "alta"),
            BEvent("d", "2027-01-28", "22:30", "resultados", "Apple presenta resultados", "Se espera beneficio por acción 2,81 USD. Pesa un 7,8 % en tu fondo.", "alta", "fondo", "AAPL"),
            BEvent("e", "2027-02-01", "22:05", "resultados", "Palantir presenta resultados", "Suele moverse más de lo normal ese día.", "media", "favorito", "PLTR", true),
            BEvent("f", "2027-02-03", "07:00", "resultados", "Banco Santander presenta resultados", "Suele moverse más de lo normal ese día.", "alta", "cartera", "SAN.MC"),
            BEvent("g", "2027-02-04", "14:15", "banco_central", "El BCE decide los tipos de interés", "Afecta al euro, a los bancos y a las hipotecas.", "alta"),
        ),
        week = BWeek("Semana fuerte: el miércoles ASML presenta resultados por la mañana y la Fed decide los tipos por la tarde. El jueves toca Apple, la empresa que más pesa en tu fondo."),
        news = listOf(BNews("n1", "x", published = now.minusHours(3).toString(), tickers = listOf("NVDA"), impact = "alto", score = 2.0, summary = "EE. UU. estudia nuevos límites a la venta de chips", verification = "confirmado"),
            BNews("n2", "vieja", published = now.minusDays(6).toString(), tickers = listOf("NVDA"), impact = "alto", score = 2.0)),
    )

    fun walk(n: Int, from: Double, to: Double, noise: Double) = List(n) { i -> from + (to - from) * i / (n - 1) + noise * (sin(i * 0.9) + sin(i * 0.37) * 1.6) }
    private val t0 = LocalDate.parse("2025-09-10").toEpochDay() * 86400 + 60_000
    private val lots = positions.flatMap { it.lots }
    val evolution: Evolution by lazy {
        val days = (0..500 step 7).map { t0 + it * 86400L }
        val inv = days.map { t -> PricePoint(t, positions.sumOf { Finance.costAt(it.lots, t) }) }
        val f = walk(days.size, 1.0, 1.19, 0.012)
        val g = walk(days.size, 1.0, 1.14, 0.008)
        Evolution(inv.mapIndexed { i, p -> PricePoint(p.t, p.v * f[i]) }, inv, inv.mapIndexed { i, p -> PricePoint(p.t, p.v * g[i]) })
    }
    val day = PortfolioSeries(walk(90, 15980.0, 16040.0, 18.0).mapIndexed { i, v -> PricePoint(i * 300L, v) }, 15990.0, true)
    val sparks = positions.associate { it.asset.id to walk(30, 100.0, 100 + (it.quote?.totalPct ?: 0.0), 0.25) }
}
