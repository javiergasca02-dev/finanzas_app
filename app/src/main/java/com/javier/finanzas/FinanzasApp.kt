package com.javier.finanzas

import android.app.Application
import android.content.Context
import com.javier.finanzas.data.AppDatabase
import com.javier.finanzas.data.BackendClient
import com.javier.finanzas.data.MarketRepository
import com.javier.finanzas.data.PortfolioRepository
import com.javier.finanzas.data.SettingsStore
import com.javier.finanzas.data.YahooClient
import com.javier.finanzas.work.Notifier
import com.javier.finanzas.work.Scheduler

/** Contenedor de dependencias (sin frameworks de inyección para mantenerlo simple). */
class AppContainer(ctx: Context) {
    val settings = SettingsStore(ctx)
    val db = AppDatabase.create(ctx)
    val yahoo = YahooClient()
    val market = MarketRepository(yahoo)
    val portfolio = PortfolioRepository(ctx, db, market, settings)
    val backend = BackendClient(ctx, settings)
}

class FinanzasApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        Notifier.createChannels(this)
        Scheduler.schedule(this, container.settings.current.refreshMinutes)
    }
}

val Context.container: AppContainer get() = (applicationContext as FinanzasApp).container
