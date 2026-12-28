package com.javier.finanzas.work

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.javier.finanzas.R
import com.javier.finanzas.container
import com.javier.finanzas.data.BackendOutput
import com.javier.finanzas.data.WidgetSnapshot
import com.javier.finanzas.domain.Finance
import com.javier.finanzas.ui.MainActivity
import com.javier.finanzas.widget.Widgets
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.floor

/** Lógica común de actualización (la usan el worker periódico, la sesión activa y la app). */
object Refresher {
    suspend fun run(ctx: Context, fetchBackend: Boolean = true): Pair<WidgetSnapshot, BackendOutput?> {
        val c = ctx.container
        val s = c.settings.current
        var backend: BackendOutput? = c.backend.cached()
        if (fetchBackend && s.backendConfigured) {
            backend = runCatching { c.backend.fetch() }.getOrNull() ?: backend
            if (s.canWriteGithub) {
                runCatching { c.backend.uploadConfig(c.backend.buildConfig(c.db.assets().all(), s.defaultThresholdPct)) }
                c.backend.triggerIfStale(backend)
            }
        }
        // consultas del buscador que ya tienen análisis
        for (a in c.db.assets().all().filter { it.isLookup && !it.lookupExpired }) {
            val id = "lookup-${a.id}-${a.createdAt}"
            if (backend?.assets?.containsKey(a.backendSymbol) != true || c.settings.wasNotified(id)) continue
            c.settings.markNotified(id)
            Notifier.show(ctx, Notifier.CH_TECH, id.hashCode(), "🔎 Análisis de ${a.name} listo", "Toca para ver si tiene buena pinta.", route = "buy/${a.id}")
        }
        val snap = c.portfolio.buildSnapshot(backend)
        notify(ctx, snap, backend)
        Widgets.updateAll(ctx)
        return snap to backend
    }

    private fun notify(ctx: Context, snap: WidgetSnapshot, backend: BackendOutput?) {
        val c = ctx.container
        val s = c.settings.current
        val today = Finance.today().toString()
        if (s.notifyMoves) {
            val all = (snap.stocks?.top.orEmpty() + snap.funds?.top.orEmpty())
            for (p in all) {
                val pct = p.dayPct ?: continue
                if (abs(pct) < s.sharpMovePct) continue
                val bucket = floor(abs(pct) / s.sharpMovePct).toInt()
                val id = "move-${p.symbol}-$today-${if (pct > 0) "up" else "dn"}-$bucket"
                if (c.settings.wasNotified(id)) continue
                c.settings.markNotified(id)
                Notifier.show(ctx, Notifier.CH_MOVES, id.hashCode(),
                    "${if (pct > 0) "🚀" else "⚡"} ${p.name} ${"%+.2f".format(pct)}%",
                    if (s.hideOutside) "Movimiento brusco hoy." else "Movimiento brusco hoy. Valor de tu posición: ${"%.2f".format(p.value)} €", p.id)
            }
        }
        // domingo por la tarde: qué viene la semana que empieza
        val now = java.time.ZonedDateTime.now(java.time.ZoneId.of("Europe/Madrid"))
        val weekId = "week-$today"
        if (s.notifyWeek && now.dayOfWeek == java.time.DayOfWeek.SUNDAY && now.hour in 17..22 &&
            !backend?.week?.texto.isNullOrBlank() && !c.settings.wasNotified(weekId)) {
            c.settings.markNotified(weekId)
            Notifier.show(ctx, Notifier.CH_MORNING, weekId.hashCode(), "🗓️ Tu próxima semana", backend!!.week!!.texto, route = "week")
        }
        backend?.alerts?.forEach { a ->
            val enabled = when {
                a.id.startsWith("news-") -> s.notifyNews
                a.id.startsWith("morning-") -> s.notifyMorning
                else -> s.notifyTechnical
            }
            // en modo sencillo no se avisa de soportes ni patrones técnicos
            val tooTechnical = !s.analysisMode && (a.id.startsWith("lvl-") || a.id.startsWith("pat-"))
            if (!enabled || tooTechnical || c.settings.wasNotified(a.id)) return@forEach
            c.settings.markNotified(a.id)
            val ch = when {
                a.id.startsWith("news-") -> Notifier.CH_NEWS
                a.id.startsWith("morning-") -> Notifier.CH_MORNING
                else -> Notifier.CH_TECH
            }
            Notifier.show(ctx, ch, a.id.hashCode(), a.title, a.body, null, a.ticker)
        }
    }
}

class RefreshWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result = try {
        Refresher.run(applicationContext)
        Result.success()
    } catch (e: Exception) {
        Result.retry()
    }
}

object Scheduler {
    private const val PERIODIC = "refresh-periodic"

    fun schedule(ctx: Context, minutes: Int) {
        val req = PeriodicWorkRequestBuilder<RefreshWorker>(minutes.coerceAtLeast(15).toLong(), TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.UPDATE, req)
    }

    fun now(ctx: Context) {
        val req = OneTimeWorkRequestBuilder<RefreshWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(ctx).enqueueUniqueWork("refresh-now", ExistingWorkPolicy.REPLACE, req)
    }
}

object Notifier {
    const val CH_MOVES = "moves"
    const val CH_NEWS = "news"
    const val CH_TECH = "technical"
    const val CH_MORNING = "morning"
    const val CH_SESSION = "session"

    fun createChannels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        listOf(
            NotificationChannel(CH_MOVES, "Movimientos bruscos", NotificationManager.IMPORTANCE_HIGH),
            NotificationChannel(CH_NEWS, "Noticias de alto impacto", NotificationManager.IMPORTANCE_HIGH),
            NotificationChannel(CH_TECH, "Señales técnicas y resultados", NotificationManager.IMPORTANCE_DEFAULT),
            NotificationChannel(CH_MORNING, "Resumen matinal y semanal", NotificationManager.IMPORTANCE_DEFAULT),
            NotificationChannel(CH_SESSION, "Sesión activa", NotificationManager.IMPORTANCE_LOW),
        ).forEach { nm.createNotificationChannel(it) }
    }

    fun canNotify(ctx: Context) = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun openAppIntent(ctx: Context, assetId: Long? = null, ticker: String? = null, route: String? = null): PendingIntent {
        val i = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            assetId?.let { putExtra("assetId", it) }
            ticker?.let { putExtra("ticker", it) }
            route?.let { putExtra("route", it) }
        }
        val code = (assetId?.toInt() ?: 0) * 31 + (ticker?.hashCode() ?: 0) + (route?.hashCode() ?: 0)
        return PendingIntent.getActivity(ctx, code, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    fun show(ctx: Context, channel: String, id: Int, title: String, body: String, assetId: Long? = null, ticker: String? = null,
        route: String? = null) {
        if (!canNotify(ctx)) return
        val n = NotificationCompat.Builder(ctx, channel)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(ctx, assetId, ticker, route ?: if (channel == CH_MORNING) "morning" else null))
            .build()
        try {
            NotificationManagerCompat.from(ctx).notify(id, n)
        } catch (_: SecurityException) {
        }
    }
}
