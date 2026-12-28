package com.javier.finanzas.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Ajustes de la app (SharedPreferences con un StateFlow para que la UI reaccione). */
data class AppSettings(
    val ghOwner: String = "javiergasca02-dev",
    val ghRepo: String = "finanzas_app",
    val ghToken: String = "",
    val passphrase: String = "",
    val defaultThresholdPct: Double = 10.0,
    val sharpMovePct: Double = 3.0,
    val maxLossAlertPct: Double = 0.0,
    val refreshMinutes: Int = 15,
    val activeSession: Boolean = false,
    val activeSessionMinutes: Int = 2,
    val notifyNews: Boolean = true,
    val notifyMoves: Boolean = true,
    val notifyTechnical: Boolean = true,
    val notifyMorning: Boolean = true,
    val biometricLock: Boolean = false,
    val disclaimerAccepted: Boolean = false,
    val analysisMode: Boolean = false,
    val hideAmounts: Boolean = false,
    val newsMaxDays: Int = 3,
    val notifyWeek: Boolean = true,
) {
    val backendConfigured: Boolean get() = ghOwner.isNotBlank() && ghRepo.isNotBlank() && passphrase.isNotBlank()
    /** Con el bloqueo o el ojo activados, los widgets y avisos no muestran cantidades. */
    val hideOutside: Boolean get() = biometricLock || hideAmounts
    val canWriteGithub: Boolean get() = backendConfigured && ghToken.isNotBlank()
}

class SettingsStore(ctx: Context) {
    private val prefs: SharedPreferences = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val box = SecretBox()

    init {
        // versiones anteriores guardaban estos dos datos sin cifrar
        for (k in listOf("ghToken", "passphrase")) prefs.getString(k, null)?.let { old ->
            val e = prefs.edit()
            if (old.isNotEmpty()) e.putString(k + "Enc", box.seal(old))
            e.remove(k).commit()
        }
    }

    private val _state = MutableStateFlow(read())
    val state: StateFlow<AppSettings> = _state.asStateFlow()
    val current: AppSettings get() = _state.value

    private fun secret(k: String): String = prefs.getString(k + "Enc", null)?.let { box.open(it) } ?: ""

    private fun SharedPreferences.Editor.putSecret(k: String, v: String, old: String): SharedPreferences.Editor = when {
        v == old -> this
        v.isEmpty() -> remove(k + "Enc")
        else -> putString(k + "Enc", box.seal(v))
    }

    private fun read() = AppSettings(
        ghOwner = prefs.getString("ghOwner", null) ?: AppSettings().ghOwner,
        ghRepo = prefs.getString("ghRepo", null) ?: AppSettings().ghRepo,
        ghToken = secret("ghToken"),
        passphrase = secret("passphrase"),
        defaultThresholdPct = prefs.getFloat("defaultThresholdPct", 10f).toDouble(),
        sharpMovePct = prefs.getFloat("sharpMovePct", 3f).toDouble(),
        maxLossAlertPct = prefs.getFloat("maxLossAlertPct", 0f).toDouble(),
        refreshMinutes = prefs.getInt("refreshMinutes", 15),
        activeSession = prefs.getBoolean("activeSession", false),
        activeSessionMinutes = prefs.getInt("activeSessionMinutes", 2),
        notifyNews = prefs.getBoolean("notifyNews", true),
        notifyMoves = prefs.getBoolean("notifyMoves", true),
        notifyTechnical = prefs.getBoolean("notifyTechnical", true),
        notifyMorning = prefs.getBoolean("notifyMorning", true),
        biometricLock = prefs.getBoolean("biometricLock", false),
        disclaimerAccepted = prefs.getBoolean("disclaimerAccepted", false),
        analysisMode = prefs.getBoolean("analysisMode", false),
        hideAmounts = prefs.getBoolean("hideAmounts", false),
        newsMaxDays = prefs.getInt("newsMaxDays", 3),
        notifyWeek = prefs.getBoolean("notifyWeek", true),
    )

    fun update(f: (AppSettings) -> AppSettings) {
        val old = _state.value
        val s = f(old).let { it.copy(ghToken = it.ghToken.trim()) }
        prefs.edit()
            .putString("ghOwner", s.ghOwner.trim())
            .putString("ghRepo", s.ghRepo.trim())
            .putSecret("ghToken", s.ghToken, old.ghToken)
            .putSecret("passphrase", s.passphrase, old.passphrase)
            .putFloat("defaultThresholdPct", s.defaultThresholdPct.toFloat())
            .putFloat("sharpMovePct", s.sharpMovePct.toFloat())
            .putFloat("maxLossAlertPct", s.maxLossAlertPct.toFloat())
            .putInt("refreshMinutes", s.refreshMinutes)
            .putBoolean("activeSession", s.activeSession)
            .putInt("activeSessionMinutes", s.activeSessionMinutes)
            .putBoolean("notifyNews", s.notifyNews)
            .putBoolean("notifyMoves", s.notifyMoves)
            .putBoolean("notifyTechnical", s.notifyTechnical)
            .putBoolean("notifyMorning", s.notifyMorning)
            .putBoolean("biometricLock", s.biometricLock)
            .putBoolean("disclaimerAccepted", s.disclaimerAccepted)
            .putBoolean("analysisMode", s.analysisMode)
            .putBoolean("hideAmounts", s.hideAmounts)
            .putInt("newsMaxDays", s.newsMaxDays)
            .putBoolean("notifyWeek", s.notifyWeek)
            .apply()
        _state.value = s
    }

    // Registro de notificaciones ya enviadas (para no repetir)
    fun wasNotified(id: String): Boolean = prefs.getStringSet("notified", emptySet())!!.contains(id)
    fun markNotified(id: String) {
        val set = prefs.getStringSet("notified", emptySet())!!.toMutableSet()
        set.add(id)
        // limitar tamaño
        val trimmed = if (set.size > 600) set.toList().takeLast(400).toSet() else set
        prefs.edit().putStringSet("notified", trimmed).apply()
    }

    var lastBackendSync: Long
        get() = prefs.getLong("lastBackendSync", 0)
        set(v) = prefs.edit().putLong("lastBackendSync", v).apply()

    /** Última vez que la app lanzó el análisis por su cuenta. */
    var lastAutoTrigger: Long
        get() = prefs.getLong("lastAutoTrigger", 0)
        set(v) = prefs.edit().putLong("lastAutoTrigger", v).apply()

    var configHash: String
        get() = prefs.getString("configHash", "") ?: ""
        set(v) = prefs.edit().putString("configHash", v).apply()
}
