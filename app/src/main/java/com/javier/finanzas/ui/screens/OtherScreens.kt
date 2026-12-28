package com.javier.finanzas.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.javier.finanzas.data.asText
import com.javier.finanzas.domain.Briefs
import com.javier.finanzas.ui.components.BriefCard
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Tab
import com.javier.finanzas.ui.AppViewModel
import com.javier.finanzas.ui.components.Disclaimer
import com.javier.finanzas.ui.components.Gap
import com.javier.finanzas.ui.components.KV
import com.javier.finanzas.ui.components.NewsCard
import com.javier.finanzas.ui.components.Pill
import com.javier.finanzas.ui.components.SectionCard
import com.javier.finanzas.ui.components.ago
import com.javier.finanzas.ui.components.pct
import com.javier.finanzas.ui.components.pctColor
import com.javier.finanzas.ui.theme.Info
import com.javier.finanzas.ui.theme.Muted
import com.javier.finanzas.ui.theme.Warn
import com.javier.finanzas.work.ActiveSessionService
import com.javier.finanzas.work.Scheduler
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import java.time.OffsetDateTime

// ------------------------------------------------------------------ Novedades / Noticias
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewsScreen(vm: AppViewModel, tickerArg: String?, onOpen: (Long, Int) -> Unit) {
    val backend by vm.backend.collectAsState()
    val assets by vm.assets.collectAsState()
    val positions by vm.positions.collectAsState()
    val settings by vm.settings.state.collectAsState()
    val loading by vm.loading.collectAsState()
    var view by rememberSaveable { mutableStateOf(if (tickerArg != null) 1 else 0) }
    var filter by rememberSaveable { mutableStateOf("Mi cartera") }
    var ticker by rememberSaveable { mutableStateOf(tickerArg) }
    val mine = assets.map { it.backendSymbol }.toSet()
    val fundIds = assets.filter { it.isFund }.map { it.id.toString() }.toSet()
    val nameFor: (String) -> String = { t -> assets.firstOrNull { it.backendSymbol == t }?.name ?: t }
    val briefs = remember(positions, backend, settings.sharpMovePct) { Briefs.build(positions, backend, settings.sharpMovePct) }
    val all = com.javier.finanzas.domain.Insights.freshNews(backend, settings.newsMaxDays)
    val list = all.filter { n ->
        val t = ticker
        (t == null || t in n.tickers) && when (filter) {
            "Mi cartera" -> n.tickers.any { it in mine } || n.funds.any { it in fundIds }
            "Fondos" -> n.funds.any { it in fundIds }
            "Alto impacto" -> n.impact == "alto"
            "Sin confirmar" -> n.verification in setOf("rumor", "una_fuente")
            "Figuras públicas" -> n.category == "figura_publica" || n.figures.isNotEmpty()
            "Mercado" -> "macro" in n.origins
            else -> true
        }
    }.sortedByDescending { it.score }
    Scaffold(topBar = {
        TopAppBar(title = { Column { Text("Noticias"); backend?.generatedAt?.let { Text("Análisis ${ago(it)}", style = MaterialTheme.typography.labelSmall, color = Muted) } } })
    }) { pad ->
        PullToRefreshBox(loading, { vm.refresh(force = true, backend = true) }, Modifier.padding(pad)) {
            LazyColumn(Modifier.fillMaxSize()) {
                item {
                    SecondaryTabRow(selectedTabIndex = view) {
                        Tab(view == 0, { view = 0 }, text = { Text("Resumen del día") })
                        Tab(view == 1, { view = 1 }, text = { Text("Todas las noticias") })
                    }
                }
                if (backend == null) {
                    item { SectionCard { Text("Configura el servidor en Ajustes para recibir noticias analizadas.", color = Muted) } }
                } else if (view == 0) {
                    item {
                        Text("Ordenado por el dinero que tienes en cada posición y por cuánto se ha movido. Toca una tarjeta para ver el porqué, " +
                            "las posibles consecuencias y las noticias clave.",
                            style = MaterialTheme.typography.labelSmall, color = Muted, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                    }
                    val main = briefs.filter { it.notable }
                    val calm = briefs.filter { !it.notable }
                    if (briefs.isEmpty()) item { SectionCard { Text("Añade posiciones para ver aquí su resumen diario.", color = Muted) } }
                    items(main, key = { it.key }) { b ->
                        BriefCard(b, nameFor, onOpenDetail = { onOpen(b.assetId, if (b.isFund) 1 else 0) })
                    }
                    if (calm.isNotEmpty()) item {
                        SectionCard("Sin cambios importantes") {
                            calm.forEach { b ->
                                Row(Modifier.fillMaxWidth().clickable { onOpen(b.assetId, 0) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(b.name, Modifier.weight(1f), maxLines = 1)
                                    Text(pct(b.changePct), color = pctColor(b.changePct), style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                    val macro = all.filter { "macro" in it.origins }.sortedByDescending { it.score }.take(3)
                    if (macro.isNotEmpty()) {
                        item { Text("Mercado en general", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(16.dp, 8.dp)) }
                        items(macro, key = { "m" + it.id }) { n -> NewsCard(n, nameFor) }
                    }
                } else {
                    item {
                        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("Mi cartera", "Fondos", "Alto impacto", "Sin confirmar", "Figuras públicas", "Mercado", "Todas").forEach { f ->
                                FilterChip(filter == f, { filter = f }, { Text(f) })
                            }
                        }
                        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(ticker == null, { ticker = null }, { Text("Todos los valores") })
                            assets.filter { !it.isFund && !it.lookupExpired }.forEach { a -> FilterChip(ticker == a.backendSymbol, { ticker = a.backendSymbol }, { Text(a.name) }) }
                        }
                        Text("Ordenadas por importancia. ✅ confirmado · 🏛 oficial · ❔ pocas fuentes · ⚠️ rumor: no decidas sin verificar",
                            style = MaterialTheme.typography.labelSmall, color = Muted, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                    }
                    if (list.isEmpty()) item { SectionCard { Text("Nada con este filtro.", color = Muted) } }
                    items(list, key = { it.id }) { n -> NewsCard(n, nameFor) }
                }
                item { Disclaimer() }
            }
        }
    }
}

// ------------------------------------------------------------------ Noche y apertura
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MorningScreen(vm: AppViewModel, onBack: () -> Unit, onOpen: (Long) -> Unit) {
    val backend by vm.backend.collectAsState()
    val positions by vm.positions.collectAsState()
    val loading by vm.loading.collectAsState()
    val m: JsonObject? = backend?.morning
    Scaffold(topBar = { TopAppBar(title = { Text("Noche y apertura") }, navigationIcon = { androidx.compose.material3.IconButton(onBack) { androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.AutoMirrored.Filled.ArrowBack, "Atrás") } }) }) { pad ->
        PullToRefreshBox(loading, { vm.refresh(force = true, backend = true) }, Modifier.padding(pad)) {
            LazyColumn(Modifier.fillMaxSize()) {
                item { MarketStrip(backend) }
                if (m != null) item {
                    SectionCard("☀️ Resumen matinal ${m["date"]?.asText() ?: ""}") {
                        m["titular"]?.asText()?.let { Text(it, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleSmall) }
                        m["mercado"]?.asText()?.takeIf { it.isNotBlank() }?.let { Gap(6); Text("Mercado", color = MaterialTheme.colorScheme.primary); Text(it) }
                        (m["cartera"] as? JsonArray)?.takeIf { it.isNotEmpty() }?.let { arr ->
                            Gap(6); Text("Tu cartera", color = MaterialTheme.colorScheme.primary)
                            arr.forEach { e ->
                                val o = e as? JsonObject
                                if (o != null) Text("• ${o["accion"]?.asText()}: ${o["texto"]?.asText()}", modifier = Modifier.padding(vertical = 2.dp))
                                else Text("• ${e.asText()}")
                            }
                        }
                        m["agenda"]?.asText()?.takeIf { it.isNotBlank() }?.let { Gap(6); Text("Agenda de hoy", color = MaterialTheme.colorScheme.primary); Text(it) }
                        m["atencion"]?.asText()?.takeIf { it.isNotBlank() }?.let { Gap(6); Text("Atención", color = Warn); Text(it) }
                        Gap(4)
                        Text("Generado por ${m["generated_by"]?.asText() ?: "IA"} ${ago(m["generated_at"]?.asText())}", style = MaterialTheme.typography.labelSmall, color = Muted)
                    }
                } else item {
                    SectionCard { Text("El resumen matinal se genera los días laborables entre las 6:00 y las 11:00 (hora de Madrid).", color = Muted) }
                }
                item {
                    SectionCard("Movimiento fuera de horario") {
                        val stocks = positions.filter { !it.asset.isFund }
                        if (stocks.isEmpty()) Text("Sin acciones", color = Muted)
                        stocks.forEach { p ->
                            val o = backend?.assets?.get(p.asset.backendSymbol)?.overnight
                            Row(Modifier.fillMaxWidth().clickable { onOpen(p.asset.id) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(p.asset.name, fontWeight = FontWeight.Medium)
                                    Text("Último día ${pct(o?.regularChangePct)}", style = MaterialTheme.typography.bodySmall, color = Muted)
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    o?.postChangePct?.let { Text("After ${pct(it)}", color = pctColor(it), style = MaterialTheme.typography.bodySmall) }
                                    o?.preChangePct?.let { Text("Pre ${pct(it)}", color = pctColor(it), style = MaterialTheme.typography.bodySmall) }
                                    p.quote?.extPct?.let { Text("Ahora ${pct(it)}", color = pctColor(it), fontWeight = FontWeight.Bold) }
                                }
                            }
                        }
                        Text("After-hours EE. UU.: 22:00–02:00 · Pre-market: 10:00–15:30 (hora de Madrid). Los futuros del índice (arriba) " +
                            "cotizan casi 24 h y anticipan cómo abrirá el mercado.", style = MaterialTheme.typography.labelSmall, color = Muted)
                    }
                }
                val cutoff = OffsetDateTime.now().minusHours(16)
                val mine = positions.map { it.asset.backendSymbol }.toSet()
                val night = backend?.news.orEmpty().filter { n ->
                    runCatching { OffsetDateTime.parse(n.published).isAfter(cutoff) }.getOrDefault(false) && n.tickers.any { it in mine }
                }
                item { Text("Noticias de las últimas horas", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(16.dp, 8.dp)) }
                if (night.isEmpty()) item { SectionCard { Text("Sin noticias relevantes de tu cartera en las últimas horas.", color = Muted) } }
                items(night, key = { it.id }) { n -> NewsCard(n) }
                backend?.alerts?.takeIf { it.isNotEmpty() }?.let { al ->
                    item {
                        SectionCard("Alertas activas") {
                            al.forEach { a -> Text("${a.title}: ${a.body}", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 3.dp)) }
                        }
                    }
                }
                item { Disclaimer() }
            }
        }
    }
}

// ------------------------------------------------------------------ Ajustes
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(vm: AppViewModel, onBack: () -> Unit) {
    val s by vm.settings.state.collectAsState()
    val backend by vm.backend.collectAsState()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var owner by remember(s.ghOwner) { mutableStateOf(s.ghOwner) }
    var repo by remember(s.ghRepo) { mutableStateOf(s.ghRepo) }
    var token by remember(s.ghToken) { mutableStateOf(s.ghToken) }
    var pass by remember(s.passphrase) { mutableStateOf(s.passphrase) }
    var diag by remember { mutableStateOf<String?>(null) }
    var thr by remember(s.defaultThresholdPct) { mutableStateOf(s.defaultThresholdPct.toString()) }
    var sharp by remember(s.sharpMovePct) { mutableStateOf(s.sharpMovePct.toString()) }
    var maxLoss by remember(s.maxLossAlertPct) { mutableStateOf(s.maxLossAlertPct.toString()) }
    val exportL = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { it?.let(vm::exportTo) }
    val importL = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::importFrom) }

    Scaffold(topBar = { TopAppBar(title = { Text("Ajustes") }, navigationIcon = { androidx.compose.material3.IconButton(onBack) { androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.AutoMirrored.Filled.ArrowBack, "Atrás") } }) }) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState())) {
            SectionCard("Cómo quieres ver la app") {
                ToggleRow("Análisis a fondo siempre", s.analysisMode) { v -> vm.settings.update { it.copy(analysisMode = v) } }
                Text("Apagado: fichas sencillas. Puedes abrir el análisis de una acción cuando lo necesites con su botón «Análisis a fondo».",
                    style = MaterialTheme.typography.labelSmall, color = Muted)
                Gap()
                Text("Quitar las noticias con más de", style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(1 to "1 día", 3 to "3 días", 5 to "5 días").forEach { (d, t) ->
                        FilterChip(s.newsMaxDays == d, { vm.settings.update { it.copy(newsMaxDays = d) } }, { Text(t) })
                    }
                }
            }
            SectionCard("Servidor de análisis (GitHub, gratis)") {
                Text("El análisis de noticias, gráficos e IA se ejecuta en GitHub Actions de tu repositorio. Con el token puesto, la app lo pone al día cada hora mientras hay mercado. " +
                    "Todo viaja cifrado con tu clave: el repositorio es público pero nadie puede leer tu cartera.",
                    style = MaterialTheme.typography.bodySmall, color = Muted)
                Gap()
                OutlinedTextField(owner, { owner = it }, Modifier.fillMaxWidth(), label = { Text("Usuario de GitHub") }, singleLine = true)
                OutlinedTextField(repo, { repo = it }, Modifier.fillMaxWidth(), label = { Text("Repositorio") }, singleLine = true)
                OutlinedTextField(pass, { pass = it }, Modifier.fillMaxWidth(), label = { Text("Clave de cifrado (igual que el secreto FINANZAS_KEY)") },
                    singleLine = true, visualTransformation = PasswordVisualTransformation())
                if (pass.isNotEmpty() && pass.length < 16) Text("Frase corta: mejor 5 o más palabras al azar.", style = MaterialTheme.typography.labelSmall, color = Warn)
                OutlinedTextField(token, { token = it }, Modifier.fillMaxWidth(), label = { Text("Token de GitHub (fine-grained)") },
                    singleLine = true, visualTransformation = PasswordVisualTransformation())
                Text("Token con acceso solo a este repositorio y permisos Contents: Read and write + Actions: Read and write. " +
                    "Se guarda cifrado y solo en este móvil. No lo compartas: da acceso a tu repositorio.", style = MaterialTheme.typography.labelSmall, color = Muted)
                TextButton({ ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/settings/personal-access-tokens/new"))) }) {
                    Text("Crear token en GitHub ↗")
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button({
                        vm.settings.update { it.copy(ghOwner = owner, ghRepo = repo, ghToken = token, passphrase = pass) }
                        scope.launch { diag = "Comprobando…"; diag = vm.diagnose() }
                        vm.syncConfig(silent = true, force = true)
                    }) { Text("Guardar y probar") }
                    OutlinedButton({ vm.triggerAnalysis() }, enabled = s.canWriteGithub) { Text("Analizar ahora") }
                }
                diag?.let { Gap(); Text(it, style = MaterialTheme.typography.bodySmall) }
                backend?.let { b ->
                    Gap()
                    KV("Último análisis", ago(b.generatedAt), hint = b.runSeconds?.let { "Duró ${it.toInt()} s" })
                    b.llm?.let { l ->
                        KV("IAs disponibles", l.available.joinToString().ifBlank { "ninguna" })
                        l.stats.forEach { (name, st) ->
                            KV("  $name", "${st.ok} ok · ${st.rateLimited} límite · ${st.fail} error", hint = st.model)
                        }
                    }
                }
            }
            SectionCard("Reglas de inversión") {
                OutlinedTextField(thr, { thr = it }, Modifier.fillMaxWidth(), label = { Text("Beneficio mínimo para vender (%) por defecto") },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                OutlinedTextField(sharp, { sharp = it }, Modifier.fillMaxWidth(), label = { Text("Movimiento brusco a destacar (%)") },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                OutlinedTextField(maxLoss, { maxLoss = it }, Modifier.fillMaxWidth(), label = { Text("Aviso si la pérdida supera (%) · 0 = nunca") },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                TextButton({
                    vm.settings.update {
                        it.copy(
                            defaultThresholdPct = thr.replace(',', '.').toDoubleOrNull() ?: it.defaultThresholdPct,
                            sharpMovePct = sharp.replace(',', '.').toDoubleOrNull() ?: it.sharpMovePct,
                            maxLossAlertPct = maxLoss.replace(',', '.').toDoubleOrNull() ?: it.maxLossAlertPct,
                        )
                    }
                    vm.toast("Guardado"); vm.syncConfig(silent = true)
                }) { Text("Guardar reglas") }
            }
            SectionCard("Actualización y widgets") {
                Text("Frecuencia en segundo plano", style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(15, 30, 60).forEach { m ->
                        FilterChip(s.refreshMinutes == m, {
                            vm.settings.update { it.copy(refreshMinutes = m) }; Scheduler.schedule(ctx, m)
                        }, { Text("$m min") })
                    }
                }
                Text("Android no permite actualizar widgets más de cada 15 min en segundo plano. Para más frecuencia, usa la sesión activa.",
                    style = MaterialTheme.typography.labelSmall, color = Muted)
                Gap()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Sesión activa")
                        Text("Actualiza cada ${s.activeSessionMinutes} min de lunes a viernes 7:30–23:00. Gasta más batería.",
                            style = MaterialTheme.typography.labelSmall, color = Muted)
                    }
                    Switch(s.activeSession, { on ->
                        vm.settings.update { it.copy(activeSession = on) }
                        if (on) {
                            if (!ActiveSessionService.marketHours()) vm.toast("Fuera de horario: se activará cuando la enciendas en horario de mercado")
                            ActiveSessionService.start(ctx)
                        } else ActiveSessionService.stop(ctx)
                    })
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(1, 2, 5).forEach { m ->
                        FilterChip(s.activeSessionMinutes == m, { vm.settings.update { it.copy(activeSessionMinutes = m) } }, { Text("$m min") })
                    }
                }
                Gap()
                OutlinedButton({ vm.fullRefreshInBackground(); vm.toast("Actualizando widgets…") }) { Text("Actualizar widgets ahora") }
                Text("Para añadir widgets: mantén pulsado el escritorio → Widgets → Finanzas.", style = MaterialTheme.typography.labelSmall, color = Muted)
            }
            SectionCard("Notificaciones") {
                ToggleRow("Movimientos bruscos", s.notifyMoves) { v -> vm.settings.update { it.copy(notifyMoves = v) } }
                ToggleRow("Noticias de alto impacto", s.notifyNews) { v -> vm.settings.update { it.copy(notifyNews = v) } }
                ToggleRow("Soportes, patrones y resultados", s.notifyTechnical) { v -> vm.settings.update { it.copy(notifyTechnical = v) } }
                ToggleRow("Tu próxima semana (domingo por la tarde)", s.notifyWeek) { v -> vm.settings.update { it.copy(notifyWeek = v) } }
                ToggleRow("Resumen matinal", s.notifyMorning) { v -> vm.settings.update { it.copy(notifyMorning = v) } }
            }
            SectionCard("Privacidad y datos") {
                ToggleRow("Bloquear con huella / PIN", s.biometricLock) { v -> vm.settings.update { it.copy(biometricLock = v) }; vm.fullRefreshInBackground() }
                Text("También oculta las cantidades en widgets y avisos, y no permite capturas de pantalla.", style = MaterialTheme.typography.labelSmall, color = Muted)
                Gap()
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({ exportL.launch("finanzas_copia.json") }) { Text("Exportar copia") }
                    OutlinedButton({ importL.launch(arrayOf("application/json", "*/*")) }) { Text("Importar") }
                }
                Text("Tus compras y precios solo se guardan en el móvil. Al servidor solo van los nombres de los valores a vigilar, cifrados.",
                    style = MaterialTheme.typography.labelSmall, color = Muted)
            }
            SectionCard("Acerca de") {
                Pill("Datos: Yahoo Finance, Google News, SEC, medios", Info)
                Gap(4)
                Text("IAs gratuitas en relevo: Gemini, Groq, Cerebras, Mistral, OpenRouter, Hugging Face y Pollinations (sin clave). " +
                    "Si una llega a su límite, continúa la siguiente.", style = MaterialTheme.typography.bodySmall)
            }
            Disclaimer()
            Spacer(Modifier.padding(30.dp))
        }
    }
}

@Composable
private fun ToggleRow(label: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(value, onChange)
    }
}
