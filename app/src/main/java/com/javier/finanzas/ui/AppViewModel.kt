package com.javier.finanzas.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.javier.finanzas.container
import com.javier.finanzas.data.AssetEntity
import com.javier.finanzas.data.BackendJson
import com.javier.finanzas.data.BackendOutput
import com.javier.finanzas.data.ChartRange
import com.javier.finanzas.data.LotEntity
import com.javier.finanzas.domain.Finance
import com.javier.finanzas.data.PortfolioSeries
import com.javier.finanzas.data.Position
import com.javier.finanzas.data.SearchResult
import com.javier.finanzas.work.Refresher
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@Serializable
data class Backup(val version: Int = 1, val assets: List<AssetEntity>, val lots: List<LotEntity>)

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val c = app.container
    val settings = c.settings
    val market = c.market

    val assets: StateFlow<List<AssetEntity>> = c.db.assets().observeAll().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val lots: StateFlow<List<LotEntity>> = c.db.lots().observeAll().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _positions = MutableStateFlow<List<Position>>(emptyList())
    val positions = _positions.asStateFlow()

    private val _backend = MutableStateFlow(c.backend.cached())
    val backend: StateFlow<BackendOutput?> = _backend.asStateFlow()

    private val _loading = MutableStateFlow(false)
    val loading = _loading.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message = _message.asStateFlow()

    private val _lastUpdate = MutableStateFlow(0L)
    val lastUpdate = _lastUpdate.asStateFlow()

    /** Mini gráficos del día para la lista de inicio. */
    private val _sparks = MutableStateFlow<Map<Long, List<Double>>>(emptyMap())
    val sparks = _sparks.asStateFlow()

    private var refreshJob: Job? = null

    init {
        refresh(force = true, backend = true)
    }

    fun clearMessage() { _message.value = null }
    fun toast(m: String) { _message.value = m }

    fun refresh(force: Boolean = false, backend: Boolean = false) {
        if (refreshJob?.isActive == true && !force) return
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            _loading.value = true
            try {
                _positions.value = c.portfolio.positions(force = force)
                _lastUpdate.value = System.currentTimeMillis()
                _sparks.value = loadSparks(_positions.value)
                if (backend && settings.current.backendConfigured) {
                    runCatching { c.backend.fetch() }
                        .onSuccess { _backend.value = it }
                        .onFailure { _message.value = it.message }
                    syncConfig(silent = true)
                    if (c.backend.triggerIfStale(_backend.value)) _message.value = "Actualizando el análisis: estará en unos minutos"
                }
                runCatching { c.portfolio.buildSnapshot(_backend.value) }
                runCatching { com.javier.finanzas.widget.Widgets.updateAll(getApplication()) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _message.value = "Error al actualizar: ${e.message}"
            } finally {
                _loading.value = false
            }
        }
    }

    private suspend fun loadSparks(ps: List<Position>): Map<Long, List<Double>> = ps.filter { it.held }.mapNotNull { p ->
        val sym = if (p.asset.isFund) p.asset.proxySymbol ?: "SXR8.DE" else p.asset.symbol
        runCatching { market.seriesEur(sym, ChartRange.D1).points.map { it.v } }.getOrNull()
            ?.let { p.asset.id to com.javier.finanzas.data.PortfolioRepository.downsample(it, 36) }
    }.toMap()

    suspend fun evolution(months: Int?) = c.portfolio.evolution(_positions.value, months)

    suspend fun series(positions: List<Position>, range: ChartRange): PortfolioSeries = c.portfolio.series(positions, range)

    fun syncConfig(silent: Boolean = false, force: Boolean = false) {
        if (!settings.current.canWriteGithub) {
            if (!silent) _message.value = "Añade tu token de GitHub en Ajustes para enviar la configuración al servidor"
            return
        }
        viewModelScope.launch {
            runCatching { c.backend.uploadConfig(c.backend.buildConfig(c.db.assets().all(), settings.current.defaultThresholdPct), force) }
                .onSuccess { changed -> if (!silent) _message.value = if (changed) "Configuración enviada al servidor" else "La configuración ya estaba al día" }
                .onFailure { if (!silent) _message.value = it.message }
        }
    }

    fun triggerAnalysis() = viewModelScope.launch {
        runCatching {
            c.backend.uploadConfig(c.backend.buildConfig(c.db.assets().all(), settings.current.defaultThresholdPct))
            c.backend.triggerRun()
        }.onSuccess { _message.value = "Análisis lanzado. Tardará unos minutos; luego desliza para actualizar." }
            .onFailure { _message.value = it.message }
    }

    // ------------------------------------------------------------ buscador puntual
    /** Símbolos que se están analizando ahora mismo y desde cuándo. */
    private val _analyzing = MutableStateFlow<Map<String, Long>>(emptyMap())
    val analyzing = _analyzing.asStateFlow()

    /** Analiza una acción que no tienes. Se guarda como consulta y caduca sola. */
    fun lookup(symbol: String, name: String, exchange: String?, onReady: (Long) -> Unit) = viewModelScope.launch {
        val dao = c.db.assets()
        val old = dao.all().firstOrNull { it.symbol == symbol || it.backendSymbol == symbol }
        val id = when {
            old == null -> dao.insert(AssetEntity(symbol = symbol, name = name, exchange = exchange, role = com.javier.finanzas.data.Role.LOOKUP))
            old.isLookup -> { dao.update(old.copy(createdAt = System.currentTimeMillis())); old.id }
            else -> old.id
        }
        _positions.value = c.portfolio.positions()
        onReady(id)
        val sym = old?.backendSymbol ?: symbol
        if (_backend.value?.assets?.containsKey(sym) == true || _analyzing.value.containsKey(sym)) return@launch
        if (!settings.current.canWriteGithub) { _message.value = "Para analizar acciones nuevas añade el token de GitHub en Ajustes"; return@launch }
        _analyzing.value += sym to System.currentTimeMillis()
        try {
            c.backend.uploadConfig(c.backend.buildConfig(dao.all(), settings.current.defaultThresholdPct))
            c.backend.triggerRun(quick = true)
            repeat(60) { // hasta 15 minutos
                kotlinx.coroutines.delay(15_000)
                val out = runCatching { c.backend.fetch() }.getOrNull() ?: return@repeat
                if (out.assets.containsKey(sym)) {
                    _backend.value = out
                    settings.markNotified("lookup-$id-${dao.get(id)?.createdAt}")
                    _message.value = "Análisis de $name listo"
                    return@launch
                }
            }
            _message.value = "El análisis de $name está tardando: te avisaré cuando esté"
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            _message.value = e.message
        } finally {
            _analyzing.value -= sym
        }
    }

    suspend fun diagnose(): String = c.backend.diagnose().also { runCatching { _backend.value = c.backend.cached() } }

    suspend fun search(q: String): List<SearchResult> = runCatching { c.market.search(q) }.getOrElse {
        _message.value = "No se pudo buscar: ${it.message}"; emptyList()
    }

    // ------------------------------------------------------------ CRUD
    fun saveAsset(a: AssetEntity, firstLot: LotEntity? = null, onDone: (Long) -> Unit = {}) = viewModelScope.launch {
        val id = if (a.id == 0L) c.db.assets().insert(a) else { c.db.assets().update(a); a.id }
        firstLot?.let { c.db.lots().insert(it.copy(assetId = id)) }
        onDone(id)
        refresh(force = true)
        syncConfig(silent = true)
    }

    fun deleteAsset(a: AssetEntity) = viewModelScope.launch {
        c.db.lots().deleteFor(a.id)
        c.db.assets().delete(a)
        refresh(force = true)
        syncConfig(silent = true)
    }

    fun saveLot(l: LotEntity) = viewModelScope.launch {
        c.db.lots().insert(l)
        // al comprarla deja de ser consulta o favorita: así nunca caduca
        c.db.assets().get(l.assetId)?.takeIf { it.role != com.javier.finanzas.data.Role.HOLDING && l.type == com.javier.finanzas.data.LotType.BUY }?.let {
            c.db.assets().update(it.copy(role = com.javier.finanzas.data.Role.HOLDING))
            syncConfig(silent = true)
        }
        refresh(force = true)
    }

    /** Precio en euros de un valor en una fecha pasada, para proponerlo al apuntar una operación. */
    suspend fun priceOn(a: AssetEntity, d: java.time.LocalDate): Double? = runCatching {
        val old = d < Finance.today().minusDays(360)
        val pts = if (a.isFund) c.market.chartRaw(a.symbol, if (old) "5y" else "1y", if (old) "1wk" else "1d", 1800).points
            .map { com.javier.finanzas.data.PricePoint(it.t, it.v * (positions.value.firstOrNull { p -> p.asset.id == a.id }?.quote?.fxNow ?: 1.0)) }
        else c.market.seriesEur(a.symbol, if (old) com.javier.finanzas.data.ChartRange.Y5 else com.javier.finanzas.data.ChartRange.Y1).points
        Finance.markerIndex(pts, d.toEpochDay(), 0.0)?.let { pts[it].v }
    }.getOrNull()

    fun deleteLot(l: LotEntity) = viewModelScope.launch { c.db.lots().delete(l); refresh(force = true) }

    fun setEntorno(a: AssetEntity, json: String?) = viewModelScope.launch {
        c.db.assets().update(a.copy(entornoJson = json))
        syncConfig(silent = false)
    }

    // ------------------------------------------------------------ copia de seguridad
    fun exportTo(uri: Uri) = viewModelScope.launch {
        runCatching {
            val b = Backup(assets = c.db.assets().all(), lots = c.db.lots().all())
            getApplication<Application>().contentResolver.openOutputStream(uri)!!.use {
                it.write(BackendJson.encodeToString(Backup.serializer(), b).toByteArray())
            }
        }.onSuccess { _message.value = "Copia exportada" }.onFailure { _message.value = "Error: ${it.message}" }
    }

    fun importFrom(uri: Uri) = viewModelScope.launch {
        runCatching {
            val txt = getApplication<Application>().contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() }
            val b = BackendJson.decodeFromString(Backup.serializer(), txt)
            c.db.lots().deleteAll()
            c.db.assets().deleteAll()
            b.assets.forEach { c.db.assets().insert(it) }
            b.lots.forEach { c.db.lots().insert(it) }
            b.assets.size
        }.onSuccess { _message.value = "Importados $it valores"; refresh(force = true); syncConfig(silent = true) }
            .onFailure { _message.value = "Error al importar: ${it.message}" }
    }

    fun fullRefreshInBackground() = viewModelScope.launch {
        runCatching { Refresher.run(getApplication()) }.onSuccess { (_, b) -> b?.let { _backend.value = it } }
    }
}
