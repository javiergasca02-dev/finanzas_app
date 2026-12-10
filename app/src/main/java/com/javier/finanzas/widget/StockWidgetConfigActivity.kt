package com.javier.finanzas.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.updateAppWidgetState
import com.javier.finanzas.container
import com.javier.finanzas.ui.theme.FinanzasTheme
import kotlinx.coroutines.launch

/** Pantalla para elegir qué acción muestra el widget "Acción". */
class StockWidgetConfigActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val widgetId = intent?.extras?.getInt(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?: AppWidgetManager.INVALID_APPWIDGET_ID
        setResult(RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId))
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) { finish(); return }
        setContent {
            FinanzasTheme {
                val assets by container.db.assets().observeAll().collectAsState(initial = emptyList())
                val scope = rememberCoroutineScope()
                Column(Modifier.fillMaxSize().padding(16.dp)) {
                    Text("¿Qué acción quieres en el widget?")
                    LazyColumn {
                        items(assets.filter { !it.isFund }) { a ->
                            ListItem(
                                headlineContent = { Text(a.name) },
                                supportingContent = { Text(a.symbol + if (a.important) " · ⭐ importante" else "") },
                                modifier = Modifier.clickable {
                                    scope.launch {
                                        val mgr = GlanceAppWidgetManager(this@StockWidgetConfigActivity)
                                        val gid = mgr.getGlanceIdBy(widgetId)
                                        updateAppWidgetState(this@StockWidgetConfigActivity, gid) { it[StockWidget.KEY] = a.id }
                                        StockWidget().update(this@StockWidgetConfigActivity, gid)
                                        setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId))
                                        finish()
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}
