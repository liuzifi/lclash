package com.lclash.app.ui.screens

import android.Manifest
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat

import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lclash.app.AppGraph
import com.lclash.app.CoreEvents
import com.lclash.app.data.HttpClient
import com.lclash.app.data.ProxyGroupUi
import com.lclash.app.data.AppSettings
import com.lclash.app.service.RunState
import com.lclash.app.ui.LocalStrings
import com.lclash.app.ui.components.*
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.lclash.core.CoreBridge
import com.lclash.service.models.Traffic
import com.lclash.service.models.requestCoreTraffic
import kotlinx.coroutines.*
import org.json.JSONObject

@Composable
fun DashboardScreen(
    runState: RunState,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onOpenTab: (Int) -> Unit,
    onOpenConnections: () -> Unit,
) {
    val strings = LocalStrings.current
    val context = LocalContext.current
    val repository = AppGraph.repository
    val controller = AppGraph.controller
    val settings by repository.settings.collectAsStateWithLifecycle()
    val profiles by repository.profiles.collectAsStateWithLifecycle()
    val startedAt by controller.startedAt.collectAsStateWithLifecycle()
    val error by controller.lastError.collectAsStateWithLifecycle()
    val active = profiles.firstOrNull { it.id == settings.activeProfileId }
    val started = runState == RunState.STARTED
    val busy = runState == RunState.STARTING || runState == RunState.STOPPING
    val scope = rememberCoroutineScope()

    fun importText(raw: String, fallbackLabel: String) {
        val text = raw.trim()
        if (text.isBlank()) {
            repository.postMessage(strings["profiles.contentRequired"])
            return
        }
        val scheme = text.substringBefore("://").lowercase()
        val isDeepLink = "://" in text && scheme in setOf("lclash", "clash", "clashmeta", "flclash")
        val link = if (isDeepLink) android.net.Uri.parse(text).getQueryParameter("url").orEmpty().trim() else text
        if (isDeepLink && link.isBlank()) {
            repository.postMessage(strings.format("profiles.importFailed", "URL"))
            return
        }
        scope.launch {
            val result = when {
                link.startsWith("http://") || link.startsWith("https://") -> repository.importProfileFromUrl(link)
                isDeepLink -> Result.failure<com.lclash.app.data.Profile>(IllegalArgumentException("不支持的链接"))
                else -> repository.importProfileFromText(fallbackLabel, link)
            }
            result.onSuccess { controller.reloadConfig() }
                .onFailure { repository.postMessage(strings.format("profiles.importFailed", it.message ?: "error")) }
        }
    }

    fun scanOptions(): ScanOptions = ScanOptions().apply {
        setDesiredBarcodeFormats(ScanOptions.QR_CODE)
        setPrompt(strings["dash.scanQr"])
        setBeepEnabled(false)
        setOrientationLocked(false)
    }

    val scanLauncher = rememberLauncherForActivityResult(ScanContract()) { result ->
        val contents = result?.contents?.trim().orEmpty()
        if (contents.isNotEmpty()) importText(contents, strings["dash.scanQr"])
    }
    val cameraPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) scanLauncher.launch(scanOptions())
        else repository.postMessage(strings["dash.cameraDenied"])
    }
    fun launchScan() {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            scanLauncher.launch(scanOptions())
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    var changing by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var showUrlDialog by remember { mutableStateOf(false) }
    var history by remember(runState) { mutableStateOf(emptyList<Traffic>()) }
    var total by remember(runState) { mutableStateOf(Traffic()) }
    var memory by remember(runState) { mutableLongStateOf(0L) }
    var now by remember(runState) { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    val speed = history.lastOrNull() ?: Traffic()
    LaunchedEffect(runState, settings.onlyStatisticsProxy) {
        while (started && isActive) {
            now = SystemClock.elapsedRealtime()
            withContext(Dispatchers.IO) {
                val s = requestCoreTraffic(total = false, onlyStatisticsProxy = settings.onlyStatisticsProxy)
                val t = requestCoreTraffic(total = true, onlyStatisticsProxy = settings.onlyStatisticsProxy)
                val m = runCatching { withTimeoutOrNull(900) {
                    CoreBridge.invoke("getMemory")?.let { JSONObject(it).optLong("result") }
                } }.getOrNull() ?: 0L
                Triple(s, t, m)
            }.let { (s, t, m) ->
                history = history.takeLast(39) + s
                total = t
                memory = m
            }
            delay(1000)
        }
    }
    val ipRefreshKey = listOf<Any?>(runState, settings.activeProfileId, settings.outboundMode, settings.selectedMap)
    val titles = mapOf("profile" to strings["dash.currentProfile"], "speed" to strings["dash.speed"],
        "network" to strings["dash.network"], "lan" to strings["dash.lan"], "vpn" to "VPN",
        "add" to strings["dash.addNode"], "wideMode" to strings["dash.wideMode"], "favorites" to strings["dash.favorites"],
        "mode" to strings["dash.mode"], "traffic" to strings["dash.total"], "memory" to strings["dash.memory"], "quick" to strings["dash.quick"])
    Box(Modifier.fillMaxSize()) {
        Column {
            ScreenHeader(strings["dash.title"], actions = {
                IconButton(onClick = { editing = true }) { Icon(Icons.Rounded.Edit, strings["dash.edit"]) }
            })
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                val columns = when { maxWidth >= 840.dp -> 4; maxWidth >= 320.dp -> 2; else -> 1 }
                val rows = remember(columns, settings.dashboardCards) {
                    val result = mutableListOf<MutableList<Pair<String, Int>>>()
                    for (id in settings.dashboardCards) {
                        val span = if (id in listOf("profile", "speed", "add", "wideMode", "favorites")) minOf(columns, 2) else 1
                        if (result.isEmpty() || result.last().sumOf { it.second } + span > columns) result.add(mutableListOf())
                        result.last().add(id to span)
                    }
                    result
                }
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error, maxLines = 4, overflow = TextOverflow.Ellipsis) }
                    for (row in rows) {
                        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for ((id, span) in row) key(id) {
                                val icon = when (id) {
                                    "profile" -> Icons.Rounded.Article
                                    "speed" -> Icons.Rounded.ShowChart
                                    "mode", "wideMode" -> Icons.Rounded.CallSplit
                                    "network" -> Icons.Rounded.Public
                                    "lan" -> Icons.Rounded.Lan
                                    "vpn" -> Icons.Rounded.VpnKey
                                    "add" -> Icons.Rounded.Add
                                    "favorites" -> Icons.Rounded.Star
                                    "traffic" -> Icons.Rounded.DataUsage
                                    "memory" -> Icons.Rounded.Memory
                                    else -> Icons.Rounded.Tune
                                }
                                val tab = when (id) { "profile" -> 2; else -> null }
                                val clickModifier = when {
                                    tab != null -> Modifier.clickable { onOpenTab(tab) }
                                    id == "traffic" || id == "speed" -> Modifier.clickable { onOpenConnections() }
                                    else -> Modifier
                                }
                                DashboardTile(titles.getValue(id), icon, Modifier.weight(span.toFloat()).fillMaxHeight().then(clickModifier)) {
                                    when (id) {
                                        "profile" -> {
                                            Text(active?.label ?: strings["dash.noProfile"], style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(active?.url?.let { android.net.Uri.parse(it).host } ?: strings["profiles.local"], style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            active?.subscription?.takeIf { it.total > 0 }?.let {
                                                LinearProgressIndicator(progress = { (it.used.toFloat() / it.total).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                                                Text("${formatBytes(it.used)} / ${formatBytes(it.total)}", style = MaterialTheme.typography.labelSmall)
                                            }
                                        }
                                        "speed" -> {
                                            Text("↑ ${formatBytes(speed.up)}/s", color = MaterialTheme.colorScheme.tertiary)
                                            Text("↓ ${formatBytes(speed.down)}/s", color = MaterialTheme.colorScheme.primary)
                                            SpeedChart(history)
                                        }
                                        "mode", "wideMode" -> {
                                            val modes = listOf("rule", "global", "direct")
                                            val selected = settings.outboundMode.takeIf { it in modes } ?: "rule"
                                            fun switch(mode: String) {
                                                if (selected == mode || changing || busy) return
                                                changing = true
                                                scope.launch {
                                                    val old = selected
                                                    try {
                                                        repository.updateSettings { it.copy(outboundMode = mode) }
                                                        if (controller.reloadConfig()) {
                                                            controller.cleanupConnections()
                                                        } else {
                                                            repository.updateSettings { it.copy(outboundMode = old) }
                                                            controller.reloadConfig()
                                                        }
                                                    } finally { changing = false }
                                                }
                                            }
                                            if (id == "wideMode") Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                for (mode in modes) FilterChip(selected == mode, { switch(mode) }, { Text(strings["dash.$mode"]) }, enabled = !changing && !busy)
                                            } else for (mode in modes) {
                                                Row(Modifier.fillMaxWidth().clickable(enabled = !changing && !busy) { switch(mode) }.heightIn(min = 36.dp), verticalAlignment = Alignment.CenterVertically) {
                                                    RadioButton(selected == mode, null)
                                                    Text(strings["dash.$mode"], Modifier.padding(start = 8.dp))
                                                }
                                            }
                                        }
                                        "network" -> NetworkTile(local = false, refreshKey = ipRefreshKey)
                                        "lan" -> NetworkTile(local = true, refreshKey = ipRefreshKey)
                                        "vpn" -> {
                                            Text(strings["dash.state.${runState.name.lowercase()}"])
                                            Switch(started, { if (it) onStart() else onStop() }, enabled = !busy)
                                        }
                                        "add" -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            DashboardImportAction(Icons.Rounded.QrCodeScanner, strings["dash.scanQr"], Modifier.weight(1f)) { launchScan() }
                                            DashboardImportAction(Icons.Rounded.ContentPaste, strings["dash.clipboard"], Modifier.weight(1f)) {
                                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                                val text = clipboard?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty().trim()
                                                if (text.isBlank()) repository.postMessage(strings["profiles.contentRequired"])
                                                else importText(text, strings["dash.clipboard"])
                                            }
                                            DashboardImportAction(Icons.Rounded.Link, strings["dash.subscriptionUrl"], Modifier.weight(1f)) { showUrlDialog = true }
                                        }
                                        "favorites" -> FavoriteNodes(settings, runState) { onOpenTab(1) }
                                        "traffic" -> {
                                            Text("↑ ${formatBytes(total.up)}", style = MaterialTheme.typography.titleMedium)
                                            Text("↓ ${formatBytes(total.down)}", style = MaterialTheme.typography.titleMedium)
                                            Spacer(Modifier.height(4.dp))
                                            Text(strings["dash.uptime"], style = MaterialTheme.typography.labelMedium)
                                            Text(formatDuration(if (started) (now - startedAt).coerceAtLeast(0L) else 0L))
                                        }
                                        "memory" -> {
                                            Text(if (memory > 0) formatBytes(memory) else "—", style = MaterialTheme.typography.titleLarge)
                                            Text(strings["dash.state.${runState.name.lowercase()}"], style = MaterialTheme.typography.bodySmall)
                                        }
                                        "quick" -> for (index in listOf(1, 3)) {
                                            TextButton(onClick = { onOpenTab(index) }) { Text(strings[if (index == 1) "tab.proxies" else "tab.settings"]) }
                                        }
                                    }
                                }
                            }
                            val remaining = columns - row.sumOf { it.second }
                            if (remaining > 0) Spacer(Modifier.weight(remaining.toFloat()))
                        }
                    }
                    Spacer(Modifier.height(88.dp))
                }
            }
        }
        FloatingActionButton(onClick = { if (!busy) { if (started) onStop() else onStart() } },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp)) {
            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                if (busy) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                else Icon(if (started) Icons.Rounded.Stop else Icons.Rounded.PlayArrow, strings[if (started) "dash.stop" else "dash.start"])
                if (started) Text(formatDuration((now - startedAt).coerceAtLeast(0L)), Modifier.padding(start = 8.dp))
            }
        }
    }
    if (editing) {
        var cards by remember { mutableStateOf(settings.dashboardCards) }
        AlertDialog(onDismissRequest = { editing = false }, title = { Text(strings["dash.edit"]) }, text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                for (id in cards + (titles.keys - cards.toSet())) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(id in cards, { cards = if (it) cards + id else cards - id })
                        Text(titles.getValue(id), Modifier.weight(1f))
                        IconButton(enabled = cards.indexOf(id) > 0, onClick = {
                            val index = cards.indexOf(id)
                            cards = cards.toMutableList().apply { add(index - 1, removeAt(index)) }
                        }) { Icon(Icons.Rounded.KeyboardArrowUp, strings["dash.move"]) }
                    }
                }
                TextButton(onClick = { cards = AppSettings().dashboardCards }) { Text(strings["common.default"]) }
            }
        }, confirmButton = { TextButton(enabled = cards.isNotEmpty(), onClick = {
            repository.updateSettings { it.copy(dashboardCards = cards) }; editing = false
        }) { Text(strings["common.save"]) } }, dismissButton = { TextButton(onClick = { editing = false }) { Text(strings["common.cancel"]) } })
    }
    if (showUrlDialog) {
        DashboardUrlDialog(
            onDismiss = { showUrlDialog = false },
            onImported = {
                showUrlDialog = false
                scope.launch { controller.reloadConfig() }
            },
        )
    }
}

@Composable
private fun NetworkTile(local: Boolean, refreshKey: Any?) {
    val strings = LocalStrings.current
    var request by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var value by remember { mutableStateOf("") }
    var meta by remember { mutableStateOf("") }

    // Re-detect public/local IP whenever the VPN connects, switches profile,
    // switches proxy node (selectedMap) or changes outbound mode.
    LaunchedEffect(refreshKey) {
        if (!local) delay(600)
        request++
    }

    LaunchedEffect(request) {
        if (request == 0) return@LaunchedEffect
        loading = true
        if (local) {
            value = withContext(Dispatchers.IO) {
                runCatching {
                    java.net.NetworkInterface.getNetworkInterfaces().toList()
                        .filter { it.isUp && !it.isLoopback && !it.isPointToPoint && !it.name.startsWith("tun") }
                        .flatMap { it.inetAddresses.toList() }.filterIsInstance<java.net.Inet4Address>()
                        .mapNotNull { it.hostAddress }.distinct().joinToString("\n")
                }.getOrDefault("")
            }
            meta = ""
        } else {
            val started = SystemClock.elapsedRealtime()
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val response = HttpClient.request("GET", "https://ipwho.is/", connectTimeoutMs = 5000, readTimeoutMs = 5000)
                    check(response.code in 200..299)
                    val info = JSONObject(String(response.body, Charsets.UTF_8))
                    val address = info.getString("ip")
                    val country = info.optString("country_code").uppercase()
                    val elapsed = SystemClock.elapsedRealtime() - started
                    val flag = if (country.length == 2 && country.all { it in 'A'..'Z' }) {
                        String(Character.toChars(0x1F1E6 + (country[0] - 'A'))) +
                            String(Character.toChars(0x1F1E6 + (country[1] - 'A')))
                    } else ""
                    Triple(address, flag, if (country.isBlank()) "$elapsed ms" else "$country · $elapsed ms")
                }.getOrNull()
            }
            if (result != null) {
                value = result.first
                meta = listOf(result.second, result.third).filter { it.isNotBlank() }.joinToString(" ")
            } else {
                value = strings["dash.offline"]
                meta = "ipwho.is"
            }
        }
        loading = false
    }

    val display = when {
        value.isNotBlank() -> value
        loading -> "—"
        else -> if (local) strings["dash.noNetwork"] else strings["dash.check"]
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = display,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.clickable(enabled = !loading) { request++ },
            )
            if (meta.isNotBlank()) {
                Text(
                    text = meta,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (loading) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(6.dp))
        } else {
            IconButton(onClick = { request++ }, modifier = Modifier.size(30.dp)) {
                Icon(Icons.Rounded.Refresh, strings["common.refresh"], Modifier.size(16.dp))
            }
        }
    }
}

@Composable
private fun DashboardUrlDialog(
    onDismiss: () -> Unit,
    onImported: () -> Unit,
) {
    val strings = LocalStrings.current
    val repository = AppGraph.repository
    val scope = rememberCoroutineScope()
    var url by remember { mutableStateOf("") }
    var importing by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf("") }

    fun submit() {
        if (importing) return
        if (url.isBlank()) {
            repository.postMessage(strings["profiles.urlRequired"])
            return
        }
        importing = true
        errorMessage = ""
        scope.launch {
            val result = repository.importProfileFromUrl(url.trim())
            importing = false
            result.onSuccess { onImported() }
                .onFailure { errorMessage = it.message ?: strings["profiles.invalid"] }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!importing) onDismiss() },
        icon = { Icon(Icons.Rounded.Link, null) },
        title = { Text(strings["profiles.addUrl"]) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (errorMessage.isNotBlank()) {
                    Text(errorMessage, color = MaterialTheme.colorScheme.error)
                }
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it; errorMessage = "" },
                    enabled = !importing,
                    label = { Text(strings["profiles.url"]) },
                    placeholder = { Text(strings["profiles.urlHint"]) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = ::submit, enabled = !importing) {
                if (importing) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(strings["profiles.importing"])
                } else {
                    Text(strings["profiles.import"])
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !importing) { Text(strings["common.cancel"]) }
        },
    )
}

@Composable
private fun FavoriteNodes(settings: AppSettings, state: RunState, openProxies: () -> Unit) {
    val s = LocalStrings.current
    val scope = rememberCoroutineScope()
    val delays by CoreEvents.delays.collectAsStateWithLifecycle()
    var groups by remember { mutableStateOf(emptyList<ProxyGroupUi>()) }
    LaunchedEffect(settings.favoriteNodes, settings.activeProfileId, state, settings.selectedMap) {
        groups = loadProxyGroups()
    }
    val favorites = settings.favoriteNodes.mapNotNull { key ->
        val split = key.indexOf("::")
        if (split <= 0) null else {
            val group = groups.firstOrNull { it.name == key.substring(0, split) } ?: return@mapNotNull null
            val node = group.options.firstOrNull { it.name == key.substring(split + 2) && !it.isGroup } ?: return@mapNotNull null
            group to node
        }
    }
    if (favorites.isEmpty()) TextButton(onClick = openProxies, contentPadding = PaddingValues(0.dp)) { Text(s["proxies.favorite"]) }
    for ((group, node) in favorites) key("${group.name}::${node.name}") {
        val selected = group.now == node.name
        OutlinedButton(
            onClick = {
                scope.launch {
                    selectProxyNode(group, node, s)
                    groups = loadProxyGroups()
                }
            },
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.Star, null, Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(node.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(group.name, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val delay = delays[node.name] ?: node.delay
            if (delay != null) Text(" ${delay}ms", style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun DashboardImportAction(icon: ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) {
    FilledTonalButton(onClick = onClick, modifier = modifier.heightIn(min = 42.dp), contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, null, Modifier.size(18.dp))
            Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun DashboardTile(title: String, icon: ImageVector, modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    Card(modifier, shape = MaterialTheme.shapes.large, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(icon, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                Text(title, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            content()
        }
    }
}

@Composable
private fun SpeedChart(history: List<Traffic>) {
    val colors = MaterialTheme.colorScheme
    Canvas(Modifier.fillMaxWidth().height(48.dp)) {
        val peak = (history.maxOfOrNull { maxOf(it.up, it.down) } ?: 0L).coerceAtLeast(1L)
        drawLine(colors.outlineVariant, Offset(0f, size.height), Offset(size.width, size.height))
        for (i in 1 until history.size) {
            fun point(index: Int, value: Long) = Offset(size.width * (40 - history.size + index) / 39f, size.height * (1f - value.toFloat() / peak))
            drawLine(colors.tertiary, point(i-1, history[i-1].up), point(i, history[i].up), 2.dp.toPx())
            drawLine(colors.primary, point(i-1, history[i-1].down), point(i, history[i].down), 2.dp.toPx())
        }
    }
}
