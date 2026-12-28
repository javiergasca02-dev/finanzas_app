package com.javier.finanzas.data

import android.content.Context
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * Comunicación con el "servidor", que en realidad es el propio repositorio de GitHub:
 *  - rama `data`: latest.enc.json con los análisis (cifrado). Se puede leer sin token.
 *  - rama `config`: config.enc.json con las acciones a vigilar (cifrado). Se escribe con tu token.
 *  - workflow backend.yml: se puede lanzar a mano ("Analizar ahora").
 */
class BackendClient(
    private val ctx: Context,
    private val settings: SettingsStore,
    private val http: OkHttpClient = YahooClient.defaultHttp(),
) {
    private val cacheFile = File(ctx.filesDir, "backend_latest.json")
    private val jsonType = "application/json".toMediaType()

    /** Último resultado guardado en el móvil (para arrancar al instante y para los widgets). */
    fun cached(): BackendOutput? = try {
        if (cacheFile.exists()) BackendJson.decodeFromString(BackendOutput.serializer(), cacheFile.readText()) else null
    } catch (_: Exception) {
        null
    }

    suspend fun fetch(): BackendOutput = withContext(Dispatchers.IO) {
        val s = settings.current
        if (!s.backendConfigured) throw IOException("Configura el repositorio y la clave en Ajustes")
        val envelope = if (s.ghToken.isNotBlank()) {
            // Con token: API de GitHub (sin caché de CDN, siempre lo último)
            val req = Request.Builder()
                .url("https://api.github.com/repos/${s.ghOwner}/${s.ghRepo}/contents/latest.enc.json?ref=data")
                .header("Authorization", "Bearer ${s.ghToken}")
                .header("Accept", "application/vnd.github.raw+json")
                .build()
            http.newCall(req).execute().use { r ->
                if (r.code == 404) throw IOException("Aún no hay análisis: el servidor no se ha ejecutado todavía")
                if (!r.isSuccessful) throw IOException("GitHub ${r.code}")
                r.body!!.string()
            }
        } else {
            val req = Request.Builder()
                .url("https://raw.githubusercontent.com/${s.ghOwner}/${s.ghRepo}/data/latest.enc.json?t=${System.currentTimeMillis() / 60000}")
                .build()
            http.newCall(req).execute().use { r ->
                if (r.code == 404) throw IOException("Aún no hay análisis: el servidor no se ha ejecutado todavía")
                if (!r.isSuccessful) throw IOException("GitHub ${r.code}")
                r.body!!.string()
            }
        }
        val plain = try {
            CryptoBox.decrypt(envelope, s.passphrase)
        } catch (e: Exception) {
            throw IOException("No se pudo descifrar: la clave de la app no coincide con el secreto FINANZAS_KEY")
        }
        val out = BackendJson.decodeFromString(BackendOutput.serializer(), plain)
        cacheFile.writeText(plain)
        settings.lastBackendSync = System.currentTimeMillis()
        out
    }

    /** Construye la configuración que necesita el servidor. No incluye cantidades ni precios de compra. */
    fun buildConfig(assets: List<AssetEntity>, defaultThreshold: Double): JsonObject = buildJsonObject {
        put("version", 1)
        putJsonArray("stocks") {
            assets.filter { !it.isFund && !it.lookupExpired }.sortedBy { it.isLookup }.distinctBy { it.backendSymbol }.forEach { a ->
                add(buildJsonObject {
                    put("symbol", a.backendSymbol)
                    put("name", a.name)
                    put("role", a.role)
                    put("important", a.important)
                    put("threshold_pct", a.thresholdPct ?: defaultThreshold)
                    a.entornoJson?.let { ej ->
                        runCatching { BackendJson.parseToJsonElement(ej).jsonObject }.getOrNull()?.let { put("entorno", it) }
                    }
                })
            }
        }
        putJsonArray("funds") {
            assets.filter { it.isFund }.forEach { a ->
                add(buildJsonObject {
                    put("id", a.id.toString())
                    put("name", a.name)
                    put("symbol", a.symbol)
                    a.isin?.let { put("isin", it) }
                    put("proxy", a.proxyIndex ?: "SP500")
                    put("hedged", a.hedged)
                })
            }
        }
        putJsonArray("general_queries") {
            add("stock market today Wall Street")
            add("Federal Reserve interest rates")
            add("Trump tariffs markets")
            add("Bolsa hoy Ibex Wall Street")
        }
    }

    private fun gh(path: String): Request.Builder = Request.Builder()
        .url("https://api.github.com/repos/${settings.current.ghOwner}/${settings.current.ghRepo}$path")
        .header("Authorization", "Bearer ${settings.current.ghToken}")
        .header("Accept", "application/vnd.github+json")
        .header("X-GitHub-Api-Version", "2022-11-28")

    private fun call(req: Request): Pair<Int, String> =
        http.newCall(req).execute().use { r -> r.code to (r.body?.string() ?: "") }

    /** Sube la configuración cifrada a la rama `config`. Devuelve true si había cambios. */
    suspend fun uploadConfig(cfg: JsonObject, force: Boolean = false): Boolean = withContext(Dispatchers.IO) {
        val s = settings.current
        if (!s.canWriteGithub) throw IOException("Falta el token de GitHub en Ajustes")
        val plain = cfg.toString()
        val hash = MessageDigest.getInstance("SHA-1").digest((plain + s.passphrase).toByteArray())
            .joinToString("") { "%02x".format(it) }
        if (!force && hash == settings.configHash) return@withContext false
        // asegurar que existe la rama config
        val (bc, _) = call(gh("/branches/config").get().build())
        if (bc == 404) {
            val (rc, rb) = call(gh("/git/ref/heads/main").get().build())
            if (rc != 200) throw IOException("No encuentro la rama main del repositorio ($rc)")
            val sha = BackendJson.parseToJsonElement(rb).jsonObject["object"]!!.jsonObject["sha"]!!.jsonPrimitive.content
            val body = buildJsonObject { put("ref", "refs/heads/config"); put("sha", sha) }.toString()
            val (cc, cb) = call(gh("/git/refs").post(body.toRequestBody(jsonType)).build())
            if (cc !in 200..299) throw IOException("No se pudo crear la rama config ($cc): ${cb.take(100)}")
        }
        val (fc, fb) = call(gh("/contents/config.enc.json?ref=config").get().build())
        val oldSha = if (fc == 200) BackendJson.parseToJsonElement(fb).jsonObject["sha"]?.jsonPrimitive?.content else null
        val content = Base64.encodeToString(CryptoBox.encrypt(plain, s.passphrase).toByteArray(), Base64.NO_WRAP)
        val body = buildJsonObject {
            put("message", "Actualizar configuración (cifrada)")
            put("content", content)
            put("branch", "config")
            oldSha?.let { put("sha", it) }
        }.toString()
        val (pc, pb) = call(gh("/contents/config.enc.json").put(body.toRequestBody(jsonType)).build())
        if (pc !in 200..299) throw IOException("GitHub rechazó la configuración ($pc): ${pb.take(120)}")
        settings.configHash = hash
        true
    }

    /** Lanza el análisis en GitHub Actions ahora mismo. */
    suspend fun triggerRun(quick: Boolean = false): Unit = withContext(Dispatchers.IO) {
        if (!settings.current.canWriteGithub) throw IOException("Falta el token de GitHub en Ajustes")
        val body = buildJsonObject {
            put("ref", "main")
            if (quick) putJsonObject("inputs") { put("modo", "rapido") }
        }.toString()
        val (c, b) = call(gh("/actions/workflows/backend.yml/dispatches").post(body.toRequestBody(jsonType)).build())
        if (c !in 200..299) throw IOException("No se pudo lanzar el análisis ($c): ${b.take(120)}")
    }

    /**
     * GitHub apenas ejecuta el horario programado (unas 5 veces al día), así que la app lanza el análisis
     * cuando el último está anticuado: más de 1 h en horario de mercado, más de 8 h el resto del tiempo.
     */
    suspend fun triggerIfStale(out: BackendOutput?): Boolean {
        if (!settings.current.canWriteGithub) return false
        val now = java.time.ZonedDateTime.now(java.time.ZoneId.of("Europe/Madrid"))
        val market = now.dayOfWeek.value <= 5 && now.hour in 8..22
        val maxAge = if (market) 60L else 8 * 60L
        val age = out?.generatedAt?.let {
            runCatching { java.time.Duration.between(java.time.OffsetDateTime.parse(it), now.toOffsetDateTime()).toMinutes() }.getOrNull()
        } ?: Long.MAX_VALUE
        if (age < maxAge || System.currentTimeMillis() - settings.lastAutoTrigger < 40 * 60_000L) return false
        settings.lastAutoTrigger = System.currentTimeMillis()
        return runCatching { triggerRun() }.isSuccess
    }

    /** Comprueba token, repo y rama data. Devuelve un texto de diagnóstico. */
    suspend fun diagnose(): String = withContext(Dispatchers.IO) {
        val s = settings.current
        val sb = StringBuilder()
        if (s.ghToken.isNotBlank()) {
            val (c, _) = call(gh("").get().build())
            sb.append(if (c == 200) "✅ Token válido y con acceso al repositorio\n" else "❌ El token no accede al repositorio ($c)\n")
        } else sb.append("ℹ️ Sin token: solo lectura (no se puede subir la configuración)\n")
        try {
            val out = fetch()
            sb.append("✅ Análisis descargado y descifrado (generado ${out.generatedAt?.take(16)?.replace('T', ' ')} UTC)\n")
            out.llm?.let { l ->
                sb.append("IAs con clave: ${l.available.joinToString().ifBlank { "ninguna" }}\n")
            }
        } catch (e: Exception) {
            sb.append("❌ ${e.message}\n")
        }
        sb.toString().trim()
    }
}
