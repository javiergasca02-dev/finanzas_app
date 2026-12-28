package com.javier.finanzas.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.javier.finanzas.data.AssetEntity
import com.javier.finanzas.data.SearchResult
import com.javier.finanzas.ui.AppViewModel
import com.javier.finanzas.ui.components.Avatar
import com.javier.finanzas.ui.components.Gap
import com.javier.finanzas.ui.components.HGap
import com.javier.finanzas.ui.components.SectionCard
import com.javier.finanzas.ui.theme.Muted
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(vm: AppViewModel, onBack: () -> Unit, onOpen: (Long) -> Unit) {
    val assets by vm.assets.collectAsState()
    var q by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<List<SearchResult>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    LaunchedEffect(q) {
        if (q.length < 2) { results = emptyList(); searching = false; return@LaunchedEffect }
        searching = true
        delay(350)
        results = vm.search(q).filter { it.type == null || it.type == "EQUITY" || it.type == "ETF" }
        searching = false
    }
    Scaffold(topBar = {
        TopAppBar(title = { Text("Buscar una acción") }, navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Atrás") } })
    }) { pad ->
        SearchContent(q, { q = it }, searching, results, assets.filter { it.isLookup }.sortedByDescending { it.createdAt }, Modifier.padding(pad),
            focus = true, onAnalyze = { s, n, e -> vm.lookup(s, n, e, onOpen) }, onOpen = onOpen, onDelete = { vm.deleteAsset(it) })
    }
}

@Composable
fun SearchContent(
    q: String, onQ: (String) -> Unit, searching: Boolean, results: List<SearchResult>, history: List<AssetEntity>, modifier: Modifier = Modifier,
    focus: Boolean = false, onAnalyze: (String, String, String?) -> Unit, onOpen: (Long) -> Unit, onDelete: (AssetEntity) -> Unit,
) {
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (focus) runCatching { fr.requestFocus() } }
    LazyColumn(modifier.fillMaxSize().imePadding()) {
        item {
            OutlinedTextField(q, onQ, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).focusRequester(fr), singleLine = true,
                shape = RoundedCornerShape(50), placeholder = { Text("Nombre o símbolo: Palantir, SAN…") }, leadingIcon = { Icon(Icons.Default.Search, null) },
                trailingIcon = { if (q.isNotEmpty()) IconButton({ onQ("") }) { Icon(Icons.Default.Close, "Borrar") } })
        }
        if (searching && results.isEmpty()) item { SectionCard { Text("Buscando…", color = Muted) } }
        if (!searching && q.length >= 2 && results.isEmpty()) item { SectionCard { Text("No encuentro nada con «$q».", color = Muted) } }
        items(results, key = { it.symbol }) { r ->
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Avatar(r.name, r.symbol)
                    HGap(12)
                    Column(Modifier.weight(1f)) {
                        Text(r.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(listOfNotNull(r.symbol, r.exchange).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = Muted, maxLines = 1)
                    }
                    Button({ onAnalyze(r.symbol, r.name, r.exchange) }) { Text("Analizar") }
                }
            }
        }
        if (q.isBlank()) {
            item {
                SectionCard {
                    Text("Analiza cualquier acción sin añadirla a tu cartera", style = MaterialTheme.typography.titleMedium)
                    Gap(4)
                    Text("Verás si tiene buena pinta, qué opinan los analistas y cómo encajaría con lo que ya tienes. Tarda unos minutos y se quita sola de Inicio a los 2 días.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (history.isNotEmpty()) item {
                SectionCard("Búsquedas anteriores") {
                    history.forEach { a ->
                        Row(Modifier.fillMaxWidth().then(if (a.lookupExpired) Modifier else Modifier.clickable { onOpen(a.id) }).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Avatar(a.name, a.backendSymbol, 36.dp)
                            HGap(10)
                            Column(Modifier.weight(1f)) {
                                Text(a.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(if (a.lookupExpired) "caducada" else lookupLeft(a.lookupMsLeft), style = MaterialTheme.typography.bodySmall, color = Muted)
                            }
                            if (a.lookupExpired) TextButton({ onAnalyze(a.symbol, a.name, a.exchange) }) { Text("Repetir") }
                            IconButton({ onDelete(a) }) { Icon(Icons.Default.Close, "Quitar ${a.name}", tint = Muted) }
                        }
                    }
                }
            }
        }
    }
}
