package com.javier.finanzas.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.javier.finanzas.data.AssetEntity
import com.javier.finanzas.data.BAsset
import com.javier.finanzas.data.BackendJson
import com.javier.finanzas.data.LotEntity
import com.javier.finanzas.data.LotType
import com.javier.finanzas.data.Position
import com.javier.finanzas.data.asStringList
import com.javier.finanzas.data.asText
import com.javier.finanzas.domain.Finance
import com.javier.finanzas.ui.AppViewModel
import com.javier.finanzas.ui.components.Gap
import com.javier.finanzas.ui.components.KV
import com.javier.finanzas.ui.components.SectionCard
import com.javier.finanzas.ui.components.eur
import com.javier.finanzas.ui.components.eurSigned
import com.javier.finanzas.ui.components.num
import com.javier.finanzas.ui.components.pctColor
import com.javier.finanzas.ui.theme.Down
import com.javier.finanzas.ui.theme.Muted
import com.javier.finanzas.ui.theme.Up
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.putJsonArray
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

private val ENTORNO_KEYS = listOf(
    "clientes" to "Clientes", "proveedores" to "Proveedores", "materias" to "Materias primas / insumos",
    "competidores" to "Competidores", "reguladores" to "Reguladores y leyes", "figuras" to "Figuras públicas",
    "keywords" to "Temas que la mueven (búsquedas)",
)

// ------------------------------------------------------------------ Entorno
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EntornoTab(vm: AppViewModel, a: AssetEntity, b: BAsset?) {
    val userObj: JsonObject? = a.entornoJson?.let { runCatching { BackendJson.parseToJsonElement(it).jsonObject }.getOrNull() }
    val src = b?.entorno
    val state = remember(a.id, a.entornoJson, src) {
        mutableStateMapOf<String, List<String>>().apply {
            ENTORNO_KEYS.forEach { (k, _) -> put(k, (userObj?.get(k) ?: src?.get(k)).asStringList()) }
        }
    }
    var dirty by remember(a.id) { mutableStateOf(false) }
    Column {
        SectionCard("Entorno de ${a.name}") {
            Text("Toca un elemento para quitarlo. La app busca noticias de todo lo que rodea a la empresa: si sube el precio de un material clave, si un cliente " +
                "reduce pedidos, si un político anuncia restricciones… La IA propone este entorno y tú puedes corregirlo.",
                style = MaterialTheme.typography.bodySmall, color = Muted)
            src?.get("resumen_es")?.asText()?.takeIf { it.isNotBlank() }?.let { Gap(); Text(it, style = MaterialTheme.typography.bodyMedium) }
            Gap(4)
            Text(when {
                userObj != null -> "✏️ Editado por ti"
                src != null -> "🤖 Propuesto por ${src["generated_by"]?.asText() ?: "IA"}"
                else -> "Aún sin datos: se generará en la próxima ejecución del servidor"
            }, style = MaterialTheme.typography.labelSmall, color = Muted)
        }
        ENTORNO_KEYS.forEach { (k, title) ->
            var add by remember(a.id, k) { mutableStateOf("") }
            SectionCard(title) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    state[k].orEmpty().forEach { item ->
                        InputChip(
                            selected = false,
                            onClick = { state[k] = state[k].orEmpty() - item; dirty = true },
                            label = { Text(item) },
                            trailingIcon = { Icon(Icons.Default.Close, "Quitar") },
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(add, { add = it }, Modifier.weight(1f), label = { Text("Añadir") }, singleLine = true)
                    TextButton({
                        if (add.isNotBlank()) { state[k] = state[k].orEmpty() + add.trim(); add = ""; dirty = true }
                    }) { Text("Añadir") }
                }
            }
        }
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = dirty, onClick = {
                val obj = buildJsonObject {
                    ENTORNO_KEYS.forEach { (k, _) -> putJsonArray(k) { state[k].orEmpty().forEach { add(JsonPrimitive(it)) } } }
                }
                vm.setEntorno(a, obj.toString()); dirty = false
            }) { Text("Guardar y enviar al servidor") }
            if (userObj != null) OutlinedButton({ vm.setEntorno(a, null) }) { Text("Volver a la propuesta IA") }
        }
    }
}

// ------------------------------------------------------------------ Compras y ajustes del valor
private val dateFmt = DateTimeFormatter.ofPattern("dd/MM/yyyy")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LotsTab(vm: AppViewModel, a: AssetEntity, p: Position?, defThr: Double, onDeleted: () -> Unit = {}) {
    val allLots by vm.lots.collectAsState()
    val lots = allLots.filter { it.assetId == a.id }
    var showAdd by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    Column {
        SectionCard("Operaciones", trailing = { TextButton({ showAdd = true }) { Text("+ Añadir") } }) {
            if (lots.isEmpty()) Text("Sin operaciones. Añade tus compras para calcular la rentabilidad.", color = Muted)
            lots.forEach { l ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${if (l.type == LotType.BUY) "Compra" else "Venta"} · ${LocalDate.ofEpochDay(l.epochDay).format(dateFmt)}",
                            color = if (l.type == LotType.BUY) Up else Down, fontWeight = FontWeight.Medium)
                        Text("${num(l.quantity, 4)} × ${eur(l.priceEur)}${if (l.feesEur > 0) " + comisión ${eur(l.feesEur)}" else ""} = ${eur(l.quantity * l.priceEur + l.feesEur)}",
                            style = MaterialTheme.typography.bodySmall)
                    }
                    IconButton({ vm.deleteLot(l) }) { Icon(Icons.Default.Delete, "Borrar", tint = Muted) }
                }
            }
        }
        if (p?.held == true) TaxSimulator(lots, p)
        SectionCard("Ajustes de este valor") {
            var thr by remember(a.id) { mutableStateOf((a.thresholdPct ?: defThr).toString()) }
            if (!a.isFund) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(thr, { thr = it }, Modifier.weight(1f), label = { Text("Beneficio mínimo para vender (%)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                    TextButton({ thr.replace(',', '.').toDoubleOrNull()?.let { vm.saveAsset(a.copy(thresholdPct = it)); vm.toast("Guardado") } }) { Text("Guardar") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(a.role == "cartera", { vm.saveAsset(a.copy(role = "cartera")) }, { Text("En cartera") })
                    FilterChip(a.role == "favorito", { vm.saveAsset(a.copy(role = "favorito")) }, { Text("Favorito") })
                    FilterChip(a.important, { vm.saveAsset(a.copy(important = !a.important)) }, { Text("⭐ Importante") })
                }
                Text("Las importantes muestran el gráfico grande con soportes y tendencias por defecto.", style = MaterialTheme.typography.labelSmall, color = Muted)
            }
            Gap()
            OutlinedButton({ confirmDelete = true }) { Text("Eliminar ${if (a.isFund) "fondo" else "valor"}", color = Down) }
        }
    }
    if (showAdd) AddLotDialog(a.id, p?.quote?.priceEur, onDismiss = { showAdd = false }) { vm.saveLot(it); showAdd = false }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        confirmButton = { TextButton({ confirmDelete = false; onDeleted(); vm.deleteAsset(a) }) { Text("Eliminar", color = Down) } },
        dismissButton = { TextButton({ confirmDelete = false }) { Text("Cancelar") } },
        title = { Text("¿Eliminar ${a.name}?") },
        text = { Text("Se borrarán también sus operaciones. No se puede deshacer (salvo que tengas una copia exportada).") },
    )
}

@Composable
private fun TaxSimulator(lots: List<LotEntity>, p: Position) {
    var qty by remember(p.asset.id) { mutableStateOf(num(p.qty, 4).replace(".", "").replace(',', '.')) }
    var other by remember { mutableStateOf("0") }
    val price = p.quote?.priceEur ?: return
    val q = qty.replace(',', '.').toDoubleOrNull() ?: 0.0
    val o = other.replace(',', '.').toDoubleOrNull() ?: 0.0
    val sim = Finance.simulateSell(lots, q.coerceAtMost(p.qty), price, otherGainsYear = o)
    SectionCard("Si vendo hoy… (fiscalidad FIFO)") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(qty, { qty = it }, Modifier.weight(1f), label = { Text("Participaciones") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
            OutlinedTextField(other, { other = it }, Modifier.weight(1f), label = { Text("Otras ganancias del año €") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
        }
        Gap()
        KV("Importe de la venta", eur(sim.proceeds))
        KV("Coste según FIFO", eur(sim.costFifo), hint = "Hacienda considera vendidas primero las acciones más antiguas")
        KV("Ganancia patrimonial", eurSigned(sim.gain), pctColor(sim.gain))
        KV("IRPF estimado (base del ahorro)", eur(sim.tax), Down)
        KVBold("Te quedaría neto", eur(sim.net))
        Text("Escala del ahorro: 19% hasta 6.000 €, 21% hasta 50.000 €, 23% hasta 200.000 €, 27% hasta 300.000 €, 30% después. " +
            "Las pérdidas pueden compensar ganancias. Estimación orientativa: confírmalo en tu declaración.",
            style = MaterialTheme.typography.labelSmall, color = Muted)
    }
}

@Composable
private fun KVBold(k: String, v: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(k, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text(v, fontWeight = FontWeight.Bold)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddLotDialog(assetId: Long, currentPrice: Double?, onDismiss: () -> Unit, onSave: (LotEntity) -> Unit) {
    var type by remember { mutableStateOf(LotType.BUY) }
    var date by remember { mutableStateOf(LocalDate.now()) }
    var qty by remember { mutableStateOf("") }
    var price by remember { mutableStateOf(currentPrice?.let { "%.2f".format(java.util.Locale.US, it) } ?: "") }
    var fees by remember { mutableStateOf("0") }
    var pickDate by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Nueva operación") },
        text = {
            Column {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(type == LotType.BUY, { type = LotType.BUY }, { Text("Compra") })
                    FilterChip(type == LotType.SELL, { type = LotType.SELL }, { Text("Venta") })
                }
                OutlinedButton({ pickDate = true }, Modifier.fillMaxWidth()) { Text("Fecha: ${date.format(dateFmt)}") }
                OutlinedTextField(qty, { qty = it }, label = { Text("Participaciones") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                OutlinedTextField(price, { price = it }, label = { Text("Precio por participación (€)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                OutlinedTextField(fees, { fees = it }, label = { Text("Comisión total (€)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                Text("Trade Republic cobra 1 € por operación (salvo planes de inversión).", style = MaterialTheme.typography.labelSmall, color = Muted)
            }
        },
        confirmButton = {
            TextButton({
                val q = qty.replace(',', '.').toDoubleOrNull()
                val pr = price.replace(',', '.').toDoubleOrNull()
                if (q != null && q > 0 && pr != null && pr > 0) {
                    onSave(LotEntity(assetId = assetId, type = type, epochDay = date.toEpochDay(), quantity = q, priceEur = pr,
                        feesEur = fees.replace(',', '.').toDoubleOrNull() ?: 0.0))
                }
            }) { Text("Guardar") }
        },
        dismissButton = { TextButton(onDismiss) { Text("Cancelar") } },
    )
    if (pickDate) {
        val st = rememberDatePickerState(initialSelectedDateMillis = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = {
                TextButton({
                    st.selectedDateMillis?.let { date = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }
                    pickDate = false
                }) { Text("OK") }
            },
        ) { DatePicker(st) }
    }
}
