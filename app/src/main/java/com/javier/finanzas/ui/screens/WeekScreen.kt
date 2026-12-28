package com.javier.finanzas.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.javier.finanzas.data.BEvent
import com.javier.finanzas.data.BackendOutput
import com.javier.finanzas.domain.Finance
import com.javier.finanzas.domain.Insights
import com.javier.finanzas.ui.AppViewModel
import com.javier.finanzas.ui.components.ES
import com.javier.finanzas.ui.components.EventRow
import com.javier.finanzas.ui.components.SectionCard
import com.javier.finanzas.ui.components.SectionTitle
import com.javier.finanzas.ui.theme.HeroBrush
import com.javier.finanzas.ui.theme.Muted
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WeekScreen(vm: AppViewModel) {
    val backend by vm.backend.collectAsState()
    val loading by vm.loading.collectAsState()
    PullToRefreshBox(loading, { vm.refresh(force = true, backend = true) }) { WeekContent(backend) }
}

private val FILTERS = listOf("Todo", "Mis valores", "Mi fondo", "Economía")

@Composable
fun WeekContent(backend: BackendOutput?, today: LocalDate = Finance.today()) {
    var filter by rememberSaveable { mutableStateOf("Todo") }
    fun ok(e: BEvent) = when (filter) {
        "Mis valores" -> e.role == "cartera" || e.role == "favorito"
        "Mi fondo" -> e.role == "fondo"
        "Economía" -> e.role == "mercado"
        else -> true
    }
    val week = Insights.week(backend, 7, today).filter { it.role != "consulta" }
    val later = Insights.week(backend, 21, today).filter { it !in week && it.role != "consulta" }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Column(Modifier.padding(16.dp).fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(HeroBrush).padding(18.dp)) {
                Text("Próximos 7 días", color = Color.White, style = MaterialTheme.typography.headlineSmall)
                Text(backend?.week?.texto?.takeIf { it.isNotBlank() } ?: "Aquí verás los resultados de tus empresas y las citas que mueven la bolsa.",
                    color = Color.White.copy(alpha = 0.92f), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 6.dp, bottom = 14.dp))
                WeekStrip(week, today)
            }
        }
        item {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FILTERS.forEach { f -> FilterChip(filter == f, { filter = f }, { Text(f) }) }
            }
        }
        val list = week.filter(::ok)
        if (list.isEmpty()) item {
            SectionCard { Text(if (backend == null) "Conecta el servidor en Ajustes para ver la agenda." else "Nada previsto esta semana con este filtro.", color = Muted) }
        }
        list.groupBy { it.date }.forEach { (d, evs) -> item(key = "d$d") { DayCard(d, evs, today) } }
        val rest = later.filter(::ok)
        if (rest.isNotEmpty()) {
            item { SectionTitle("Más adelante") }
            item { SectionCard { rest.forEach { EventRow(it, today, compact = true) } } }
        }
    }
}

/** Tira de 7 días con un punto de color por cita. */
@Composable
private fun WeekStrip(events: List<BEvent>, today: LocalDate) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for (i in 0L..6L) {
            val d = today.plusDays(i)
            val evs = events.filter { it.date == d.toString() }
            Column(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(Color.White.copy(alpha = if (i == 0L) 0.28f else 0.12f)).padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Text(d.format(DateTimeFormatter.ofPattern("EEEEE", ES)).uppercase(), color = Color.White.copy(alpha = 0.75f), style = MaterialTheme.typography.labelSmall)
                Text("${d.dayOfMonth}", color = Color.White, fontWeight = FontWeight.Bold)
                Text(if (evs.isEmpty()) " " else if (evs.size > 3) "${evs.size}" else "•".repeat(evs.size), color = Color.White, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun DayCard(date: String, evs: List<BEvent>, today: LocalDate) {
    val d = LocalDate.parse(date)
    val name = when (d) {
        today -> "Hoy"
        today.plusDays(1) -> "Mañana"
        else -> d.format(DateTimeFormatter.ofPattern("EEEE d 'de' MMMM", ES)).replaceFirstChar { it.uppercase() }
    }
    SectionCard(name) { evs.sortedBy { listOf("cartera", "favorito", "fondo", "mercado").indexOf(it.role) }.forEach { EventRow(it, today, showDate = false) } }
}
