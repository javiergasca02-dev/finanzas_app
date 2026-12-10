package com.javier.finanzas.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.javier.finanzas.data.AssetEntity
import com.javier.finanzas.data.AssetKind
import com.javier.finanzas.data.LotEntity
import com.javier.finanzas.data.LotType
import com.javier.finanzas.data.Role
import com.javier.finanzas.data.SearchResult
import com.javier.finanzas.ui.AppViewModel
import com.javier.finanzas.ui.components.Gap
import com.javier.finanzas.ui.components.SectionCard
import com.javier.finanzas.ui.components.eur
import com.javier.finanzas.ui.theme.Muted
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddAssetScreen(vm: AppViewModel, kindArg: String, favorite: Boolean, editId: Long, onDone: (Long) -> Unit, onBack: () -> Unit) {
    val assets by vm.assets.collectAsState()
    val editing = assets.firstOrNull { it.id == editId && editId > 0 }
    val scope = rememberCoroutineScope()

    var kind by remember(editing) { mutableStateOf(editing?.kind ?: if (kindArg == AssetKind.FUND) AssetKind.FUND else AssetKind.STOCK) }
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<SearchResult>>(emptyList()) }
    var symbol by remember(editing) { mutableStateOf(editing?.symbol ?: "") }
    var name by remember(editing) { mutableStateOf(editing?.name ?: "") }
    var exchange by remember(editing) { mutableStateOf(editing?.exchange) }
    var analysis by remember(editing) { mutableStateOf(editing?.analysisSymbol ?: "") }
    var broker by remember(editing, kind) { mutableStateOf(editing?.broker ?: if (kind == AssetKind.FUND) "MyInvestor" else "Trade Republic") }
    var isin by remember(editing) { mutableStateOf(editing?.isin ?: "") }
    var proxyIndex by remember(editing) { mutableStateOf(editing?.proxyIndex ?: "SP500") }
    var proxySymbol by remember(editing) { mutableStateOf(editing?.proxySymbol ?: "SXR8.DE") }
    var hedged by remember(editing) { mutableStateOf(editing?.hedged ?: false) }
    var role by remember(editing) { mutableStateOf(editing?.role ?: if (favorite) Role.FAVORITE else Role.HOLDING) }
    var important by remember(editing) { mutableStateOf(editing?.important ?: false) }
    var threshold by remember(editing) { mutableStateOf(editing?.thresholdPct?.toString() ?: "") }
    var qty by remember { mutableStateOf("") }
    var price by remember { mutableStateOf("") }
    var fees by remember { mutableStateOf(if (kind == AssetKind.STOCK) "1" else "0") }
    var date by remember { mutableStateOf(LocalDate.now().format(DateTimeFormatter.ofPattern("dd/MM/yyyy"))) }
    var livePrice by remember { mutableStateOf<Double?>(null) }

    LaunchedEffect(query) {
        if (query.length < 2) { results = emptyList(); return@LaunchedEffect }
        delay(350)
        results = vm.search(query)
    }
    LaunchedEffect(symbol, kind) {
        livePrice = null
        if (symbol.isNotBlank()) livePrice = runCatching { vm.market.quote(symbol, kind == AssetKind.FUND).priceEur }.getOrNull()
    }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(if (editing != null) "Editar ${editing.name}" else if (kind == AssetKind.FUND) "Añadir fondo" else "Añadir acción") },
            navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Atrás") } },
        )
    }) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState())) {
            if (editing == null) {
                Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(kind == AssetKind.STOCK, { kind = AssetKind.STOCK }, { Text("Acción") })
                    FilterChip(kind == AssetKind.FUND, { kind = AssetKind.FUND }, { Text("Fondo") })
                }
                SectionCard("Buscar") {
                    OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(),
                        label = { Text(if (kind == AssetKind.FUND) "Nombre o ISIN del fondo" else "Nombre o ticker (p. ej. NVIDIA)") }, singleLine = true)
                    Text(
                        if (kind == AssetKind.FUND) "Para fondos de MyInvestor busca por ISIN (lo ves en la ficha del fondo). Si no aparece, prueba con el nombre."
                        else "Para empresas de EE. UU. elige la cotización principal (p. ej. NVDA en NASDAQ): la app la pasa a euros y así ves también el pre-market y el after-hours.",
                        style = MaterialTheme.typography.labelSmall, color = Muted,
                    )
                    results.forEach { r ->
                        ListItem(
                            headlineContent = { Text(r.name) },
                            supportingContent = { Text("${r.symbol} · ${r.exchange ?: ""} · ${r.type ?: ""}") },
                            modifier = Modifier.clickable {
                                symbol = r.symbol; name = r.name; exchange = r.exchange
                                if (r.type == "MUTUALFUND") kind = AssetKind.FUND
                                if (kind == AssetKind.FUND && query.length == 12 && query.take(2).all { it.isLetter() }) isin = query.uppercase()
                                results = emptyList(); query = ""
                            },
                        )
                    }
                }
            }
            SectionCard("Datos") {
                OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Nombre") }, singleLine = true)
                OutlinedTextField(symbol, { symbol = it.trim() }, Modifier.fillMaxWidth(), label = { Text("Símbolo (Yahoo)") }, singleLine = true)
                livePrice?.let { Text("Precio actual: ${eur(it)}", color = Muted, style = MaterialTheme.typography.bodySmall) }
                OutlinedTextField(broker, { broker = it }, Modifier.fillMaxWidth(), label = { Text("Bróker") }, singleLine = true)
                if (kind == AssetKind.STOCK) {
                    OutlinedTextField(analysis, { analysis = it.trim().uppercase() }, Modifier.fillMaxWidth(),
                        label = { Text("Símbolo para el análisis (opcional)") }, singleLine = true)
                    Text("Solo si has elegido una cotización europea de una empresa americana (p. ej. NVD.DE): pon aquí NVDA para que el análisis, las noticias y el after-hours usen la cotización principal.",
                        style = MaterialTheme.typography.labelSmall, color = Muted)
                    Gap()
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(role == Role.HOLDING, { role = Role.HOLDING }, { Text("En cartera") })
                        FilterChip(role == Role.FAVORITE, { role = Role.FAVORITE }, { Text("Favorito") })
                        FilterChip(important, { important = !important }, { Text("⭐ Importante") })
                    }
                    OutlinedTextField(threshold, { threshold = it }, Modifier.fillMaxWidth(),
                        label = { Text("Beneficio mínimo para vender % (vacío = el general)") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                } else {
                    OutlinedTextField(isin, { isin = it.trim().uppercase() }, Modifier.fillMaxWidth(), label = { Text("ISIN") }, singleLine = true)
                    OutlinedTextField(proxyIndex, { proxyIndex = it.trim().uppercase() }, Modifier.fillMaxWidth(),
                        label = { Text("Índice que replica") }, singleLine = true)
                    Text("SP500 para fondos del S&P 500 (explicación con las 500 empresas). Para otro índice escribe un ETF que lo replique (p. ej. URTH para MSCI World).",
                        style = MaterialTheme.typography.labelSmall, color = Muted)
                    OutlinedTextField(proxySymbol, { proxySymbol = it.trim().uppercase() }, Modifier.fillMaxWidth(),
                        label = { Text("ETF en euros para estimar el día") }, singleLine = true)
                    Text("SXR8.DE = iShares Core S&P 500 en euros (Xetra). Se usa para estimar el valor durante el día.",
                        style = MaterialTheme.typography.labelSmall, color = Muted)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Fondo cubierto de divisa (hedged)", Modifier.weight(1f))
                        Switch(hedged, { hedged = it })
                    }
                }
            }
            if (editing == null && role == Role.HOLDING) {
                SectionCard("Primera compra (opcional)") {
                    OutlinedTextField(date, { date = it }, Modifier.fillMaxWidth(), label = { Text("Fecha (dd/mm/aaaa)") }, singleLine = true)
                    OutlinedTextField(qty, { qty = it }, Modifier.fillMaxWidth(), label = { Text("Participaciones") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                    OutlinedTextField(price, { price = it }, Modifier.fillMaxWidth(), label = { Text("Precio por participación pagado (€)") },
                        singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                    OutlinedTextField(fees, { fees = it }, Modifier.fillMaxWidth(), label = { Text("Comisión (€)") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                    Text("Puedes añadir más compras luego desde la pestaña Compras.", style = MaterialTheme.typography.labelSmall, color = Muted)
                }
            }
            Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onBack) { Text("Cancelar") }
                Button(enabled = symbol.isNotBlank() && name.isNotBlank(), onClick = {
                    scope.launch {
                        val ccy = runCatching { vm.market.quote(symbol, kind == AssetKind.FUND).currency }.getOrDefault(editing?.currency ?: "EUR")
                        val a = (editing ?: AssetEntity(symbol = symbol, name = name)).copy(
                            kind = kind, symbol = symbol, name = name, currency = ccy, exchange = exchange,
                            analysisSymbol = analysis.ifBlank { null }, broker = broker.ifBlank { null },
                            isin = isin.ifBlank { null }, proxyIndex = if (kind == AssetKind.FUND) proxyIndex.ifBlank { "SP500" } else null,
                            proxySymbol = if (kind == AssetKind.FUND) proxySymbol.ifBlank { null } else null, hedged = hedged,
                            role = if (kind == AssetKind.FUND) Role.HOLDING else role, important = important,
                            thresholdPct = threshold.replace(',', '.').toDoubleOrNull(),
                        )
                        val q = qty.replace(',', '.').toDoubleOrNull()
                        val p = price.replace(',', '.').toDoubleOrNull()
                        val d = runCatching { LocalDate.parse(date, DateTimeFormatter.ofPattern("dd/MM/yyyy")) }.getOrDefault(LocalDate.now())
                        val lot = if (editing == null && q != null && p != null && q > 0) LotEntity(assetId = 0, type = LotType.BUY,
                            epochDay = d.toEpochDay(), quantity = q, priceEur = p, feesEur = fees.replace(',', '.').toDoubleOrNull() ?: 0.0) else null
                        vm.saveAsset(a, lot) { id -> onDone(if (editing == null) id else 0) }
                    }
                }) { Text("Guardar") }
            }
        }
    }
}
