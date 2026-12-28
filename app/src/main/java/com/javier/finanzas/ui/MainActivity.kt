package com.javier.finanzas.ui

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Newspaper
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.PieChart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.javier.finanzas.container
import com.javier.finanzas.ui.screens.AddAssetScreen
import com.javier.finanzas.ui.screens.AssetDetailScreen
import com.javier.finanzas.ui.screens.BuyCheckScreen
import com.javier.finanzas.ui.screens.HomeActions
import com.javier.finanzas.ui.screens.HomeScreen
import com.javier.finanzas.ui.screens.WeekScreen
import com.javier.finanzas.ui.screens.MorningScreen
import com.javier.finanzas.ui.screens.NewsScreen
import com.javier.finanzas.ui.screens.PortfolioScreen
import com.javier.finanzas.ui.screens.SearchScreen
import com.javier.finanzas.ui.screens.SettingsScreen
import com.javier.finanzas.ui.theme.FinanzasTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class MainActivity : FragmentActivity() {
    private val pendingIntent = MutableStateFlow<Intent?>(null)
    private var unlocked = mutableStateOf(false)
    private var leftAt = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        pendingIntent.value = intent
        unlocked.value = !container.settings.current.biometricLock
        setContent {
            FinanzasTheme {
                if (!unlocked.value) LockScreen { authenticate() } else AppRoot(pendingIntent)
            }
        }
        if (!unlocked.value) authenticate()
        // con el bloqueo activado, la app no se ve en capturas ni en la lista de apps recientes
        lifecycleScope.launch {
            container.settings.state.collect { s ->
                if (s.biometricLock) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }
    }

    override fun onStop() {
        super.onStop()
        leftAt = SystemClock.elapsedRealtime()
    }

    override fun onStart() {
        super.onStart()
        // vuelve a pedir la huella tras 2 minutos fuera
        if (unlocked.value && leftAt > 0 && container.settings.current.biometricLock && SystemClock.elapsedRealtime() - leftAt > 120_000) {
            unlocked.value = false
            authenticate()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        pendingIntent.value = intent
    }

    private fun authenticate() {
        val auth = BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        if (BiometricManager.from(this).canAuthenticate(auth) != BiometricManager.BIOMETRIC_SUCCESS) {
            unlocked.value = true; return
        }
        val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) { unlocked.value = true }
        })
        prompt.authenticate(
            BiometricPrompt.PromptInfo.Builder().setTitle("Finanzas").setSubtitle("Desbloquea para ver tu cartera")
                .setAllowedAuthenticators(auth).build()
        )
    }
}

@Composable
private fun LockScreen(onUnlock: () -> Unit) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text("🔒 Cartera bloqueada")
        Button(onClick = onUnlock, modifier = Modifier.padding(16.dp)) { Text("Desbloquear") }
    }
}

/** Pantallas que pueden abrir los widgets y avisos; cualquier otra petición se ignora. */
private fun isKnownRoute(r: String) = r in setOf("news", "morning", "week", "search") || Regex("buy/\\d+").matches(r)

private data class Tab(val route: String, val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector)

private val TABS = listOf(
    Tab("home", "Inicio", Icons.Default.Home),
    Tab("portfolio", "Cartera", Icons.Default.PieChart),
    Tab("week", "Semana", Icons.Default.CalendarMonth),
    Tab("news", "Noticias", Icons.Default.Newspaper),
)

@Composable
private fun AppRoot(pending: MutableStateFlow<Intent?>) {
    val vm: AppViewModel = viewModel()
    val nav = rememberNavController()
    val snack = remember { SnackbarHostState() }
    val msg by vm.message.collectAsState()
    val settings by vm.settings.state.collectAsState()
    val intent by pending.collectAsState()
    val assets by vm.assets.collectAsState()

    val notifPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33) notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    LaunchedEffect(msg) { msg?.let { snack.showSnackbar(it); vm.clearMessage() } }
    // precios en vivo mientras la app está abierta
    LaunchedEffect(Unit) {
        var i = 0
        while (true) {
            delay(60_000)
            i++
            if (!vm.loading.value) vm.refresh(force = true, backend = i % 5 == 0)
        }
    }
    LaunchedEffect(intent, assets) {
        val i = intent ?: return@LaunchedEffect
        val id = i.getLongExtra("assetId", -1L)
        val ticker = i.getStringExtra("ticker")
        val route = i.getStringExtra("route")
        val tab = i.getIntExtra("tab", 0)
        when {
            id > 0 -> nav.navigate("asset/$id?tab=$tab")
            ticker != null -> assets.firstOrNull { it.backendSymbol == ticker || it.symbol == ticker }?.let { nav.navigate("asset/${it.id}") }
                ?: nav.navigate("news")
            route == "funds" || route == "portfolio" -> Unit // Inicio ya muestra fondos y acciones
            route != null && isKnownRoute(route) -> nav.navigate(route)
        }
        if (id > 0 || ticker != null || route != null) pending.value = null
    }

    if (!settings.disclaimerAccepted) {
        AlertDialog(
            onDismissRequest = {},
            confirmButton = { TextButton({ vm.settings.update { it.copy(disclaimerAccepted = true) } }) { Text("Entendido") } },
            title = { Text("Antes de empezar") },
            text = {
                Text("Esta app reúne datos públicos, análisis técnico automático y resúmenes generados por IAs gratuitas. " +
                    "No es asesoramiento financiero: las IAs pueden equivocarse y las noticias sin confirmar se marcan como tales. " +
                    "Comprueba siempre las fuentes y toma tú las decisiones.")
            },
        )
    }

    val back by nav.currentBackStackEntryAsState()
    val current = back?.destination?.route?.substringBefore("?")
    Scaffold(
        snackbarHost = { SnackbarHost(snack) },
        bottomBar = {
            if (current in TABS.map { it.route }) {
                NavigationBar {
                    TABS.forEach { t ->
                        NavigationBarItem(
                            selected = current == t.route,
                            onClick = {
                                nav.navigate(t.route) {
                                    popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true; restoreState = true
                                }
                            },
                            icon = { Icon(t.icon, t.label) }, label = { Text(t.label) },
                        )
                    }
                }
            }
        },
    ) { pad ->
        AppNav(nav, vm, Modifier.padding(pad).consumeWindowInsets(pad))
    }
}

@Composable
private fun AppNav(nav: NavHostController, vm: AppViewModel, modifier: Modifier) {
    NavHost(nav, startDestination = "home", modifier = modifier) {
        composable("home") {
            HomeScreen(vm, HomeActions(
                open = { id, tab -> nav.navigate("asset/$id?tab=$tab") },
                add = { kind, fav -> nav.navigate("add?kind=$kind&fav=$fav") },
                go = { r ->
                    if (TABS.any { it.route == r }) nav.navigate(r) {
                        popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                        launchSingleTop = true; restoreState = true
                    } else nav.navigate(r)
                },
                toggleHide = { vm.settings.update { it.copy(hideAmounts = !it.hideAmounts) }; vm.refreshWidgets() },
            ))
        }
        composable("portfolio?tab={tab}", arguments = listOf(navArgument("tab") { type = NavType.IntType; defaultValue = 0 })) {
            PortfolioScreen(vm, it.arguments?.getInt("tab") ?: 0, onOpen = { id -> nav.navigate("asset/$id") })
        }
        composable("search") {
            SearchScreen(vm, onBack = { nav.popBackStack() }, onOpen = { id -> nav.navigate("buy/$id") { popUpTo("search") { inclusive = true } } })
        }
        composable("week") { WeekScreen(vm) }
        composable("buy/{id}", arguments = listOf(navArgument("id") { type = NavType.LongType })) {
            val id = it.arguments!!.getLong("id")
            BuyCheckScreen(vm, id, onBack = { nav.popBackStack() }, onDetail = { nav.navigate("asset/$id") })
        }
        composable("news?ticker={ticker}", arguments = listOf(navArgument("ticker") { type = NavType.StringType; nullable = true; defaultValue = null })) {
            NewsScreen(vm, it.arguments?.getString("ticker"), onOpen = { id, tab -> nav.navigate("asset/$id?tab=$tab") })
        }
        composable("morning") { MorningScreen(vm, onBack = { nav.popBackStack() }, onOpen = { id -> nav.navigate("asset/$id") }) }
        composable("settings") { SettingsScreen(vm, onBack = { nav.popBackStack() }) }
        composable("asset/{id}?tab={tab}", arguments = listOf(
            navArgument("id") { type = NavType.LongType },
            navArgument("tab") { type = NavType.IntType; defaultValue = 0 },
        )) {
            AssetDetailScreen(vm, it.arguments!!.getLong("id"), it.arguments?.getInt("tab") ?: 0, onBack = { nav.popBackStack() },
                onEdit = { id -> nav.navigate("add?kind=EDIT&id=$id") }, onBuy = { id -> nav.navigate("buy/$id") })
        }
        composable(
            "add?kind={kind}&fav={fav}&id={id}",
            arguments = listOf(
                navArgument("kind") { type = NavType.StringType; defaultValue = "STOCK" },
                navArgument("fav") { type = NavType.BoolType; defaultValue = false },
                navArgument("id") { type = NavType.LongType; defaultValue = 0L },
            ),
        ) {
            AddAssetScreen(vm, it.arguments?.getString("kind") ?: "STOCK", it.arguments?.getBoolean("fav") ?: false,
                it.arguments?.getLong("id") ?: 0L, onDone = { id ->
                    nav.popBackStack()
                    if (id > 0) nav.navigate("asset/$id")
                }, onBack = { nav.popBackStack() })
        }
    }
}
