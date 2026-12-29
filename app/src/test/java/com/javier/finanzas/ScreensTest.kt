package com.javier.finanzas

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import com.javier.finanzas.data.ChartRange
import com.javier.finanzas.domain.Briefs
import com.javier.finanzas.ui.screens.*
import com.javier.finanzas.ui.theme.FinanzasTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Dibuja cada pantalla con datos inventados: sirve para revisar el diseño sin instalar la app. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h2000dp-xhdpi", application = android.app.Application::class)
class ScreensTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun shot(name: String, dark: Boolean = false, content: @Composable () -> Unit) {
        rule.setContent { FinanzasTheme(dark) { Surface(Modifier.fillMaxSize()) { Box(Modifier.background(MaterialTheme.colorScheme.background)) { content() } } } }
        rule.waitForIdle()
        rule.onRoot().captureRoboImage("build/capturas/$name.png")
    }

    private val ps = Sample.positions
    private val b = Sample.backend

    @Test fun inicio() = shot("1_inicio") { HomeContent(ps, b, Sample.day, ChartRange.D1, {}, Sample.sparks, 3.0, HomeActions(), Sample.today) }
    @Test fun inicioOscuro() = shot("1_inicio_oscuro", true) { HomeContent(ps, b, Sample.day, ChartRange.D1, {}, Sample.sparks, 3.0, HomeActions(), Sample.today) }
    @Test fun reparto() = shot("2_reparto") { PortfolioContent(ps, b, 0, {}, null, null, {}, {}) }
    @Test fun evolucion() = shot("3_evolucion") { PortfolioContent(ps, b, 1, {}, Sample.evolution, null, {}, {}) }
    @Test fun historial() = shot("4_historial") { PortfolioContent(ps, b, 2, {}, null, null, {}, {}) }
    @Test fun semana() = shot("5_semana") { WeekContent(b, Sample.today) }
    @Test fun ficha() = shot("6_ficha") {
        val p = ps[1]
        SimpleAsset(p.asset, p, b.assets["NVDA"], Briefs.build(listOf(p), b, 3.0).first(), emptyList(), 10.0, 0.0, false, {}, {}, Sample.today)
    }
    @Test fun comprar() = shot("7_comprar") { BuyCheckContent(ps[6], ps, b, Sample.today) }
    @Test fun comprarOscuro() = shot("7_comprar_oscuro", true) { BuyCheckContent(ps[6], ps, b, Sample.today) }
    @Test fun buscar() = shot("9_buscar") {
        SearchContent("", {}, false, emptyList(), listOf(Sample.lookup.asset, Sample.lookup.asset.copy(id = 99, name = "Rheinmetall", createdAt = 0)), onAnalyze = { _, _, _ -> }, onOpen = {}, onDelete = {})
    }
    @Test fun resultados() = shot("9_resultados") {
        SearchContent("pal", {}, false, listOf(com.javier.finanzas.data.SearchResult("PLTR", "Palantir Technologies Inc.", "NASDAQ", "EQUITY"), com.javier.finanzas.data.SearchResult("PANW", "Palo Alto Networks, Inc.", "NASDAQ", "EQUITY")),
            emptyList(), onAnalyze = { _, _, _ -> }, onOpen = {}, onDelete = {})
    }
    @Test fun analizando() = shot("9_analizando") { BuyCheckContent(Sample.lookup, ps + Sample.lookup, b, Sample.today, analyzing = false) }
    @Test fun inicioConConsulta() = shot("1_inicio_consulta") { HomeContent(ps + Sample.lookup, b, Sample.day, ChartRange.D1, {}, Sample.sparks, 3.0, HomeActions(), Sample.today, setOf("RKLB")) }
    @Test fun apuntar() = shot("10_apuntar") { TradeForm(ps, 2, ps[1].lots.last(), Sample.today, { _, _ -> null }, {}, {}, {}) }
    @Test fun apuntarNueva() = shot("10_nueva") { TradeForm(ps, null, null, Sample.today, { _, _ -> null }, {}, {}, {}) }
    @Test fun graficoConOperaciones() = shot("11_grafico") {
        val t0 = 1759363200L
        com.javier.finanzas.ui.components.PriceChart(Sample.walk(300, 98.0, 121.0, 3.0).mapIndexed { i, v -> com.javier.finanzas.data.PricePoint(t0 + i * 86400L, v) }, intraday = false,
            markers = listOf(com.javier.finanzas.ui.components.Marker(20, true, "Compra"), com.javier.finanzas.ui.components.Marker(190, false, "Venta"), com.javier.finanzas.ui.components.Marker(299, true, "Compra")))
    }
    @Test fun vacia() = shot("8_vacia") { HomeContent(emptyList(), null, null, ChartRange.D1, {}, emptyMap(), 3.0, HomeActions(), Sample.today) }
}
