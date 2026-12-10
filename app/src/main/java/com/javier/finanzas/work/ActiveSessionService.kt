package com.javier.finanzas.work

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.javier.finanzas.R
import com.javier.finanzas.container
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * "Sesión activa": actualiza precios y widgets cada pocos minutos mientras hay mercado
 * (lunes a viernes 7:30–23:00 hora de Madrid, horario de Trade Republic). Fuera de ese
 * horario se detiene sola. Muestra una notificación fija mientras está activa.
 */
class ActiveSessionService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var loop: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val n = NotificationCompat.Builder(this, Notifier.CH_SESSION)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("Sesión activa")
            .setContentText("Actualizando cartera y widgets cada ${container.settings.current.activeSessionMinutes} min")
            .setOngoing(true)
            .setContentIntent(Notifier.openAppIntent(this))
            .build()
        ServiceCompat.startForeground(this, 4242, n,
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0)
        if (loop?.isActive != true) {
            loop = scope.launch {
                var i = 0
                while (isActive) {
                    val s = container.settings.current
                    if (!s.activeSession || !marketHours()) break
                    // el análisis del servidor solo cambia cada ~15 min: no hace falta pedirlo siempre
                    runCatching { Refresher.run(this@ActiveSessionService, fetchBackend = i % 5 == 0) }
                    i++
                    delay(s.activeSessionMinutes.coerceIn(1, 30) * 60_000L)
                }
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        fun marketHours(): Boolean {
            val n = ZonedDateTime.now(ZoneId.of("Europe/Madrid"))
            if (n.dayOfWeek == DayOfWeek.SATURDAY || n.dayOfWeek == DayOfWeek.SUNDAY) return false
            val m = n.hour * 60 + n.minute
            return m in (7 * 60 + 30)..(23 * 60)
        }

        fun start(ctx: Context) {
            val i = Intent(ctx, ActiveSessionService::class.java)
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, ActiveSessionService::class.java))
        }
    }
}
