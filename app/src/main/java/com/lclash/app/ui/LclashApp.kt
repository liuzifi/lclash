package com.lclash.app.ui

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.net.VpnService as SystemVpnService
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Article
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lclash.app.AppGraph
import com.lclash.app.BuildConfig
import com.lclash.app.CoreEvents
import com.lclash.app.data.HttpClient
import com.lclash.app.service.RunState
import com.lclash.app.ui.screens.AccessControlScreen
import com.lclash.app.ui.screens.ConnectionsScreen
import com.lclash.app.ui.screens.DashboardScreen
import com.lclash.app.ui.screens.DnsScreen
import com.lclash.app.ui.screens.LogsScreen
import com.lclash.app.ui.screens.ProfilesScreen
import com.lclash.app.ui.screens.ProvidersScreen
import com.lclash.app.ui.screens.ProxiesScreen
import com.lclash.app.ui.screens.RulesScreen
import com.lclash.app.ui.screens.ScriptsScreen
import com.lclash.app.ui.screens.SettingsScreen
import com.lclash.app.ui.screens.ToolsScreen
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

private const val TabMotionMillis = 200

private data class TabSpec(
    val key: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val label: String,
    val titleKey: String,
)

@Composable
fun LclashApp(
    incomingLink: String? = null,
    onConsumeLink: () -> Unit = {},
    vpnRequestTick: Int = 0,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repository = AppGraph.repository
    val controller = AppGraph.controller

    val settings by repository.settings.collectAsStateWithLifecycle()
    val runState by controller.runState.collectAsStateWithLifecycle()
    val strings = remember(settings.language) { I18n.forLanguage(settings.language) }
    LaunchedEffect(settings.logcat) { CoreEvents.setLogsEnabled(settings.logcat) }
    LaunchedEffect(settings.autoCheckUpdate) {
        if (!settings.autoCheckUpdate) return@LaunchedEffect
        repository.awaitInitialized()
        val latest = withContext(Dispatchers.IO) {
            runCatching {
                val response = HttpClient.request(
                    "GET", "https://api.github.com/repos/liuzifi/lclash/releases/latest",
                    headers = mapOf("Accept" to "application/vnd.github+json", "User-Agent" to "Lclash/${BuildConfig.VERSION_NAME}"),
                    connectTimeoutMs = 5000, readTimeoutMs = 5000,
                )
                if (response.code !in 200..299) return@runCatching null
                JSONObject(String(response.body, Charsets.UTF_8)).optString("tag_name")
                    .removePrefix("v").takeIf { it.isNotBlank() }
            }.getOrNull()
        }
        fun version(value: String) = value.split('.', '-', '+').take(4).map { it.toIntOrNull() ?: 0 }
        val newest = latest?.let(::version)
        val current = version(BuildConfig.VERSION_NAME)
        var newer = false
        if (newest != null) for (index in 0..3) {
            val difference = newest.getOrElse(index) { 0 } - current.getOrElse(index) { 0 }
            if (difference != 0) { newer = difference > 0; break }
        }
        if (newer && latest != null) {
            repository.postMessage(strings.format("settings.updateAvailable", latest))
        }
    }

    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var subScreen by rememberSaveable { mutableStateOf<String?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }

    val vpnPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            scope.launch { controller.start() }
        } else {
            repository.postMessage(strings["msg.vpnPermissionDenied"])
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { /* Foreground service still runs if the user declines notifications. */ }

    val startVpn: () -> Unit = {
        if (repository.profiles.value.isEmpty()) {
            repository.postMessage(strings["dash.noProfile"])
        } else {
            val prepare = SystemVpnService.prepare(context)
            if (prepare != null) {
                vpnPermissionLauncher.launch(prepare)
            } else {
                scope.launch { controller.start() }
            }
        }
    }
    val stopVpn: () -> Unit = {
        scope.launch {
                            if (repository.settings.value.closeConnections && runState == RunState.STARTED) {
                withContext(kotlinx.coroutines.Dispatchers.IO) {
                    runCatching { com.lclash.core.CoreBridge.invoke("closeConnections") }
                }
            }
            controller.stop()
        }
    }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    LaunchedEffect(vpnRequestTick) {
        if (vpnRequestTick > 0) startVpn()
    }

    LaunchedEffect(Unit) {
        repository.awaitInitialized()
        val initial = repository.settings.value
        if ((initial.autoRun || initial.silentLaunch) &&
            repository.profiles.value.isNotEmpty() &&
            runState == RunState.STOPPED
        ) {
            startVpn()
        }
    }

    LaunchedEffect(incomingLink) {
        val link = incomingLink ?: return@LaunchedEffect
        onConsumeLink()
        val result = repository.importFromDeepLink(link)
        if (result.isSuccess) {
            controller.reloadConfig()
        } else {
            repository.postMessage(result.exceptionOrNull()?.message ?: strings["profiles.importFailed"])
        }
    }

    LaunchedEffect(Unit) {
        repository.events.collect { message ->
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(message)
        }
    }

    // Surface every core GEO event globally (like FlClash's notifier): the
    // "updating" notice when a download starts, and one completion notice per
    // resource, including scheduled geo-auto-update runs and updates that were
    // started from Settings before the user navigated away.
    LaunchedEffect(strings) {
        launch {
            repository.geo.updatingEvents.collect { resource ->
                repository.postMessage(strings.format("geo.updating", resource.coreType))
            }
        }
        launch {
            repository.geo.completedEvents.collect { event ->
                repository.postMessage(geoEventMessage(strings, event))
            }
        }
    }

    // Foreground subscription auto-update scheduler.
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000L)
            val now = System.currentTimeMillis()
            var updated = 0
            repository.profiles.value.forEach { profile ->
                if (!profile.autoUpdate || profile.url.isBlank()) return@forEach
                val interval = profile.autoUpdateDurationMillis.takeIf { it > 0 }
                    ?: (24L * 60 * 60 * 1000)
                val last = profile.lastUpdateDate ?: 0L
                if (now - last >= interval) {
                    val result = repository.updateProfile(profile.id)
                    if (result.isSuccess) updated++
                }
            }
            if (updated > 0) {
                runCatching { controller.reloadConfig() }
                repository.postMessage(strings.format("profiles.autoUpdated", updated))
            }
        }
    }

    val tabs = listOf(
        TabSpec("dashboard", Icons.Rounded.Dashboard, strings["tab.dashboard"], "dash.title"),
        TabSpec("proxies", Icons.Rounded.SwapHoriz, strings["tab.proxies"], "proxies.title"),
        TabSpec("profiles", Icons.Rounded.Article, strings["tab.profiles"], "profiles.title"),
        TabSpec("settings", Icons.Rounded.Settings, strings["tab.settings"], "settings.title"),
    )

    val pages = rememberSaveableStateHolder()
    var parentPage by rememberSaveable { mutableStateOf<String?>(null) }
    fun back() {
        subScreen = parentPage
        parentPage = null
    }
    fun child(route: String) {
        parentPage = subScreen
        subScreen = route
    }
    BackHandler(enabled = subScreen != null) { back() }

    CompositionLocalProvider(LocalStrings provides strings) {
        Scaffold(
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                if (subScreen == null) {
                    Column {
                        HorizontalDivider(
                            thickness = 1.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                        )
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            tonalElevation = 0.dp,
                        ) {
                            val position = animateFloatAsState(
                                targetValue = selectedTab.toFloat(),
                                animationSpec = tween(if (settings.tabAnimation) TabMotionMillis else 0),
                                label = "bottom-tab-position",
                            )
                            val accent = MaterialTheme.colorScheme.primary
                            Row(Modifier.fillMaxWidth().drawBehind {
                                val slot = size.width / tabs.size
                                val center = (position.value + 0.5f) * slot
                                val x = if (layoutDirection == LayoutDirection.Rtl) size.width - center else center
                                val width = minOf(32.dp.toPx(), slot * 0.5f)
                                drawRoundRect(
                                    color = accent,
                                    topLeft = Offset(x - width / 2, 0f),
                                    size = Size(width, 3.dp.toPx()),
                                    cornerRadius = CornerRadius(2.dp.toPx()),
                                )
                            }) {
                            tabs.forEachIndexed { index, tab ->
                                NavigationBarItem(
                                    selected = selectedTab == index,
                                    onClick = { if (selectedTab != index) selectedTab = index },
                                    icon = { Icon(tab.icon, contentDescription = null) },
                                    label = {
                                        Text(
                                            text = tab.label,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    ),
                                )
                            }
                            }
                        }
                    }
                }
            },
        ) { padding ->
            val destination = subScreen ?: "tab-$selectedTab"
            val isLtr = LocalLayoutDirection.current == LayoutDirection.Ltr
            val maxSlide = with(LocalDensity.current) { 24.dp.roundToPx() }
            Surface(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                color = MaterialTheme.colorScheme.background,
            ) {
                AnimatedContent(
                    targetState = destination,
                    transitionSpec = {
                        if (!settings.tabAnimation) {
                            EnterTransition.None togetherWith ExitTransition.None
                        } else if (initialState.startsWith("tab-") && targetState.startsWith("tab-")) {
                            val delta = targetState.removePrefix("tab-").toInt() - initialState.removePrefix("tab-").toInt()
                            val direction = if ((delta > 0) == isLtr) 1 else -1
                            // Keep only the incoming page visible to avoid overlapping list text.
                            (fadeIn(tween(150), initialAlpha = 0.68f) +
                                slideInHorizontally(tween(TabMotionMillis, easing = LinearOutSlowInEasing)) { width ->
                                    direction * minOf(width / 16, maxSlide)
                                }).togetherWith(ExitTransition.None)
                        } else {
                            (fadeIn(tween(140), initialAlpha = 0.86f) +
                                slideInHorizontally(tween(140)) { it / 36 }).togetherWith(ExitTransition.None)
                        }
                    },
                    label = "application-tab",
                ) { target ->
                    pages.SaveableStateProvider(target) {
                        val hash = target.indexOf('#')
                        val routeName = if (hash >= 0) target.substring(0, hash) else target
                        val focusAnchor = if (hash >= 0) {
                            target.substring(hash + 1).takeIf { it.isNotBlank() }
                        } else {
                            null
                        }
                        when (val route = routeName.takeUnless { it.startsWith("tab-") }) {
                            "scripts" -> ScriptsScreen(onBack = ::back)
                            "rules" -> RulesScreen(onBack = ::back)
                            "access" -> AccessControlScreen(onBack = ::back, focusAnchor = focusAnchor)
                            "logs" -> LogsScreen(onBack = ::back)
                            "dns" -> DnsScreen(onBack = ::back, focusAnchor = focusAnchor)
                            "providers" -> ProvidersScreen(onBack = ::back)
                            "connections" -> ConnectionsScreen(runState = runState, onStart = startVpn, onBack = ::back)
                            null -> when (target.removePrefix("tab-").toIntOrNull() ?: selectedTab) {
                                0 -> DashboardScreen(
                                    runState = runState,
                                    onStart = startVpn,
                                    onStop = stopVpn,
                                    onOpenTab = { selectedTab = it },
                                    onOpenConnections = { subScreen = "connections" },
                                )
                                1 -> ProxiesScreen(runState = runState, onOpenProfiles = { selectedTab = 2 }, onProviders = { subScreen = "providers" })
                                2 -> ProfilesScreen(
                                    onOpenScripts = { subScreen = "scripts" },
                                )
                                3 -> ToolsScreen { subScreen = it }
                                else -> Unit
                            }
                            else -> SettingsScreen(
                                page = route, focusAnchor = focusAnchor, onBack = ::back,
                                onOpen = ::child,
                            )
                        }
                    }
                }
            }
        }
    }
}
