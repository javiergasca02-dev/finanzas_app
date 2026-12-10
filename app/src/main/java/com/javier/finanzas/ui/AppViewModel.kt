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
                if (backend && settings.current.backendConfigured) {
                    runCatching { c.backend.fetch() }
                        .onSuccess { _backend.value = it }
                        .onFailure { _message.value = it.message }
                    syncConfig(silent = true)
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

    fun saveLot(l: LotEntity) = viewModelScope.launch { c.db.lots().insert(l); refresh(force = true) }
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
