package com.javier.finanzas.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.javier.finanzas.data.LotEntity
import com.javier.finanzas.data.LotType
import com.javier.finanzas.data.Position
import com.javier.finanzas.domain.Finance
import com.javier.finanzas.ui.AppViewModel
import com.javier.finanzas.ui.components.Gap
import com.javier.finanzas.ui.components.KV
import com.javier.finanzas.ui.components.eur
import com.javier.finanzas.ui.components.eurSigned
import com.javier.finanzas.ui.components.num
import com.javier.finanzas.ui.components.pctColor
import com.javier.finanzas.ui.theme.Down
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

private val df = DateTimeFormatter.ofPattern("d MMM yyyy", Locale("es", "ES"))
private fun plain(v: Double, dec: Int) = "%.${dec}f".format(Locale.US, v).trimEnd('0').trimEnd('.').replace('.', ',')

@Composable
fun AddTradeButton(onClick: () -> Unit) = androidx.compose.material3.ExtendedFloatingActionButton(onClick) { Text("+  Compra o venta") }

/** Apuntar o corregir una compra o venta desde cualquier pantalla. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TradeSheet(vm: AppViewModel, assetId: Long?, lot: LotEntity? = null, onOther: () -> Unit = {}, onClose: () -> Unit) {
    val positions by vm.positions.collectAsState()
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        TradeForm(positions, assetId ?: lot?.assetId, lot, priceOn = { p, d -> vm.priceOn(p.asset, d) }, onOther = onOther,
            onDelete = { vm.deleteLot(it); onClose() }) { vm.saveLot(it); onClose() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TradeForm(
    positions: List<Position>, assetId: Long?, lot: LotEntity?, today: LocalDate = Finance.today(),
    priceOn: suspend (Position, LocalDate) -> Double?, onOther: () -> Unit, onDelete: (LotEntity) -> Unit, onSave: (LotEntity) -> Unit,
) {
    val options = positions.filter { !it.asset.isLookup || it.asset.id == assetId }.sortedByDescending { if (it.held) it.value else 0.0 }
    var id by remember { mutableStateOf(assetId ?: options.firstOrNull()?.asset?.id) }
    var type by remember { mutableStateOf(lot?.type ?: LotType.BUY) }
    var date by remember { mutableStateOf(lot?.let { LocalDate.ofEpochDay(it.epochDay) } ?: today) }
    var qty by remember { mutableStateOf(lot?.let { plain(it.quantity, 8) } ?: "") }
    var byTotal by remember { mutableStateOf(false) }
    var price by remember { mutableStateOf(lot?.let { plain(it.priceEur, 6) } ?: "") }
    var touched by remember { mutableStateOf(lot != null) }
    var fees by remember { mutableStateOf(lot?.let { plain(it.feesEur, 2) }) }
    var pick by remember { mutableStateOf(false) }
    var askDelete by remember { mutableStateOf(false) }

    val p = positions.firstOrNull { it.asset.id == id }
    // mientras no lo escribas tú, se propone el precio de ese día
    LaunchedEffect(id, date, byTotal) {
        if (!touched && !byTotal && p != null) {
            price = ""
            (if (date == today) p.quote?.priceEur else priceOn(p, date))?.let { if (!touched) price = plain(it, 4) }
        }
    }
    val feeTxt = fees ?: p?.lots?.lastOrNull()?.let { plain(it.feesEur, 2) } ?: if (p?.asset?.isFund == true) "0" else "1"
    val q = Finance.parseNum(qty)
    val x = Finance.parseNum(price)
    val fee = if (feeTxt.isBlank()) 0.0 else Finance.parseNum(feeTxt)
    val unit = if (x != null && byTotal) q?.takeIf { it > 0 }?.let { x / it } else x
    val others = p?.lots.orEmpty().filter { it.id != lot?.id }
    val draft = if (p != null && q != null && q > 0 && unit != null && unit > 0 && fee != null && fee >= 0)
        LotEntity(id = lot?.id ?: 0, assetId = p.asset.id, type = type, epochDay = date.toEpochDay(), quantity = q, priceEur = unit, feesEur = fee) else null
    val bad = draft != null && Finance.oversold(others + draft)
    val available = Finance.fifo(others.filter { it.epochDay <= date.toEpochDay() }).qty
    val decimal = KeyboardOptions(keyboardType = KeyboardType.Decimal)

    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).imePadding().navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(if (lot == null) "Apuntar operación" else "Corregir operación", style = MaterialTheme.typography.titleLarge)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            listOf(LotType.BUY to "Compra", LotType.SELL to "Venta").forEachIndexed { i, (t, n) ->
                SegmentedButton(type == t, { type = t }, SegmentedButtonDefaults.itemShape(i, 2)) { Text(n) }
            }
        }
        if (assetId == null && lot == null) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            options.filter { type == LotType.BUY || it.held }.forEach { o ->
                FilterChip(id == o.asset.id, { if (id != o.asset.id) { id = o.asset.id; touched = false } }, { Text(o.asset.name) })
            }
            if (type == LotType.BUY) FilterChip(false, onOther, { Text("+ Otra acción o fondo") })
        } else Text(p?.asset?.name ?: "", style = MaterialTheme.typography.titleMedium)

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(date == today, { date = today }, { Text("Hoy") })
            FilterChip(date == today.minusDays(1), { date = today.minusDays(1) }, { Text("Ayer") })
            val other = date != today && date != today.minusDays(1)
            FilterChip(other, { pick = true }, { Text(if (other) date.format(df) else "Otra fecha") })
        }
        OutlinedTextField(qty, { qty = it }, Modifier.fillMaxWidth(), label = { Text("Participaciones") }, singleLine = true, keyboardOptions = decimal)
        if (type == LotType.SELL && available > 0) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(false, { qty = plain(available, 8) }, { Text("Todas (${num(available, 3).trimEnd('0').trimEnd(',')})") })
            FilterChip(false, { qty = plain(available / 2, 8) }, { Text("La mitad") })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(!byTotal, { if (byTotal) { byTotal = false; price = unit?.let { plain(it, 6) } ?: "" } }, { Text("Sé el precio") })
            FilterChip(byTotal, { if (!byTotal) { byTotal = true; price = if (q != null && x != null) plain(q * x, 2) else ""; touched = true } }, { Text("Sé el total") })
        }
        OutlinedTextField(price, { price = it; touched = true }, Modifier.fillMaxWidth(), singleLine = true, keyboardOptions = decimal,
            label = { Text(if (byTotal) "Importe total sin comisión (€)" else "Precio por participación (€)") },
            supportingText = if (!touched && price.isNotEmpty()) ({ Text("Precio aproximado de ese día. Cámbialo por el tuyo.") }) else null)
        OutlinedTextField(feeTxt, { fees = it }, Modifier.fillMaxWidth(), label = { Text("Comisión (€)") }, singleLine = true, keyboardOptions = decimal)

        if (bad) Text("Con esto habrías vendido más participaciones de las que tenías en esa fecha.", color = Down, style = MaterialTheme.typography.bodyMedium)
        else if (draft != null) {
            if (type == LotType.BUY) {
                KV("Pagas en total", eur(draft.quantity * draft.priceEur + draft.feesEur))
                KV("Tu precio medio quedaría en", eur(Finance.fifo(others + draft).avgCost))
            } else {
                KV("Recibes", eur(draft.quantity * draft.priceEur - draft.feesEur))
                val gain = Finance.fifo(others + draft).realizedEur - Finance.fifo(others).realizedEur
                KV("Ganas con la venta", eurSigned(gain), pctColor(gain))
            }
        }
        Button({ draft?.let(onSave) }, Modifier.fillMaxWidth(), enabled = draft != null && !bad) { Text(if (lot == null) "Guardar" else "Guardar cambios") }
        if (lot != null) {
            if (Finance.oversold(others)) Text("Para borrar esta compra, borra o corrige antes la venta posterior.", style = MaterialTheme.typography.bodySmall)
            else TextButton({ if (askDelete) onDelete(lot) else askDelete = true }, Modifier.fillMaxWidth()) {
                Text(if (askDelete) "Pulsa otra vez para borrarla" else "Borrar operación", color = Down)
            }
        }
        Gap(12)
    }
    if (pick) {
        val max = today.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val st = rememberDatePickerState(initialSelectedDateMillis = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
            selectableDates = object : SelectableDates { override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis <= max })
        DatePickerDialog(onDismissRequest = { pick = false }, confirmButton = {
            TextButton({ st.selectedDateMillis?.let { date = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }; pick = false }) { Text("Aceptar") }
        }) { DatePicker(st) }
    }
}
