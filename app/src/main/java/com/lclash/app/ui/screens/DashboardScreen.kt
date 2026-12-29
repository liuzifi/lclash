package com.lclash.app.ui.screens

import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult

import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lclash.app.AppGraph
import com.lclash.app.CoreEvents
import com.lclash.app.QrScanContract
import com.lclash.app.data.HttpClient
import com.lclash.app.data.ProxyGroupUi
import com.lclash.app.data.ProxyNodeUi
import com.lclash.app.data.AppSettings
import com.lclash.app.service.RunState
import com.lclash.app.ui.LocalStrings
import com.lclash.app.ui.components.*
import com.lclash.core.CoreBridge
import com.lclash.service.models.Traffic
import com.lclash.service.models.requestCoreTraffic
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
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
        scope.launch {
            repository.importFromInput(text, fallbackLabel)
                .onSuccess { controller.reloadConfig() }
                .onFailure { repository.postMessage(strings.format("profiles.importFailed", it.message ?: "error")) }
        }
    }

    val scanLauncher = rememberLauncherForActivityResult(QrScanContract()) { contents ->
        if (!contents.isNullOrBlank()) importText(contents, strings["dash.scanQr"])
    }
    fun launchScan() { scanLauncher.launch(Unit) }

    val changing by controller.modeChanging.collectAsStateWithLifecycle()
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
                val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
                val panels = if (maxWidth >= 840.dp * fontScale) 2 else 1
                val paired = maxWidth >= 344.dp * fontScale
                val rows = remember(panels, paired, settings.dashboardCards) {
                    dashboardPanels(settings.dashboardCards, paired).chunked(panels)
                }
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = if (paired) 12.dp else 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error, maxLines = 4, overflow = TextOverflow.Ellipsis) }
                    for (row in rows) {
                        DashboardRow(row) { id, tileModifier, wide ->
                                if (id == "network" || id == "lan") {
                                    NetworkTile(id == "lan", ipRefreshKey, tileModifier)
                                } else if (id == "favorites") {
                                    FavoriteNodesTile(
                                        settings = settings,
                                        state = runState,
                                        modifier = tileModifier,
                                        openProxies = { onOpenTab(1) },
                                    )
                                } else {
                                val icon = when (id) {
                                    "profile" -> Icons.Rounded.Article
                                    "speed" -> Icons.Rounded.ShowChart
                                    "mode", "wideMode" -> Icons.Rounded.CallSplit
                                    "vpn" -> Icons.Rounded.VpnKey
                                    "add" -> Icons.Rounded.Add
                                    "favorites" -> Icons.Rounded.Star
                                    "traffic" -> Icons.Rounded.DataUsage
                                    "memory" -> Icons.Rounded.Memory
                                    else -> Icons.Rounded.Tune
                                }
                                val tab = when (id) { "profile" -> 2; else -> null }
                                val onTileClick: (() -> Unit)? = when {
                                    tab != null -> { { onOpenTab(tab) } }
                                    id == "traffic" || id == "speed" -> { { onOpenConnections() } }
                                    else -> null
                                }
                                DashboardTile(
                                    title = titles.getValue(id),
                                    icon = icon,
                                    modifier = tileModifier,
                                    compact = id in compactCards || id == "mode",
                                    onClick = onTileClick,
                                ) {
                                    when (id) {
                                        "profile" -> {
                                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                Text(active?.label ?: strings["dash.noProfile"], style = MaterialTheme.typography.titleMedium,
                                                    fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                                if (active != null) Text(active.url?.let { android.net.Uri.parse(it).host } ?: strings["profiles.local"],
                                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                            active?.subscription?.takeIf { it.total > 0 }?.let {
                                                val usage = (it.used.toFloat() / it.total).coerceIn(0f, 1f)
                                                LinearProgressIndicator(progress = { usage }, modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape))
                                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                    Text("${formatBytes(it.used)} / ${formatBytes(it.total)}", Modifier.weight(1f),
                                                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                    Text("${(usage * 100).roundToInt()}%", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                                }
                                            }
                                        }
                                        "speed" -> {
                                            TransferValues(speed, rate = true, horizontal = paired)
                                            SpeedChart(history)
                                        }
                                        "mode", "wideMode" -> {
                                            val modes = listOf("rule", "global", "direct")
                                            val selected = settings.outboundMode.takeIf { it in modes } ?: "rule"
                                            fun switch(mode: String) {
                                                if (selected == mode || changing || busy) return
                                                controller.switchOutboundMode(mode)
                                            }
                                            ModeSelector(modes, selected, wide && paired, !changing && !busy, ::switch)
                                        }
                                        "vpn" -> Row(
                                            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
                                                .toggleable(started, enabled = !busy, role = Role.Switch) { if (it) onStart() else onStop() }
                                                .heightIn(min = 48.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            Text(strings["dash.state.${runState.name.lowercase()}"], Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                                                color = if (started) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                                            Switch(started, null, enabled = !busy)
                                        }
                                        "add" -> Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            DashboardImportAction(Icons.Rounded.QrCodeScanner, strings["dash.scanQr"], Modifier.weight(1f)) { launchScan() }
                                            DashboardImportAction(Icons.Rounded.ContentPaste, strings["dash.clipboard"], Modifier.weight(1f)) {
                                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                                val text = clipboard?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty().trim()
                                                if (text.isBlank()) repository.postMessage(strings["profiles.contentRequired"])
                                                else importText(text, strings["dash.clipboard"])
                                            }
                                            DashboardImportAction(Icons.Rounded.Link, strings["dash.subscriptionUrl"], Modifier.weight(1f)) { showUrlDialog = true }
                                        }
                                        "traffic" -> {
                                            val uptime = formatDuration(if (started) (now - startedAt).coerceAtLeast(0L) else 0L)
                                            TrafficSummary(total, uptime, wide && paired)
                                        }
                                        "memory" -> {
                                            Text(if (memory > 0) formatBytes(memory) else "—", style = MaterialTheme.typography.titleMedium)
                                            Text(strings["dash.state.${runState.name.lowercase()}"], style = MaterialTheme.typography.labelMedium,
                                                color = if (started) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        "quick" -> for (index in listOf(1, 3)) {
                                            TextButton(onClick = { onOpenTab(index) }) { Text(strings[if (index == 1) "tab.proxies" else "tab.settings"]) }
                                        }
                                    }
                                }
                                }
                        }
                    }
                    Spacer(Modifier.height(88.dp))
                }
            }
        }
        FloatingActionButton(
            onClick = { if (!busy) { if (started) onStop() else onStart() } },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
            containerColor = when {
                busy -> MaterialTheme.colorScheme.surfaceContainerHigh
                started -> MaterialTheme.colorScheme.tertiaryContainer
                else -> MaterialTheme.colorScheme.primaryContainer
            },
            contentColor = when {
                busy -> MaterialTheme.colorScheme.onSurfaceVariant
                started -> MaterialTheme.colorScheme.onTertiaryContainer
                else -> MaterialTheme.colorScheme.onPrimaryContainer
            },
        ) {
            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                if (busy) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                else Icon(if (started) Icons.Rounded.Stop else Icons.Rounded.PlayArrow, strings[if (started) "dash.stop" else "dash.start"])
                if (started) Text(formatDuration((now - startedAt).coerceAtLeast(0L)), Modifier.padding(start = 8.dp))
            }
        }
    }
    if (editing) {
        val defaultCards = remember { AppSettings().dashboardCards }
        var order by remember {
            mutableStateOf(settings.dashboardCards + (titles.keys - settings.dashboardCards.toSet()))
        }
        var visible by remember { mutableStateOf(settings.dashboardCards.toSet()) }
        var draggingId by remember { mutableStateOf<String?>(null) }
        var dragOffsetY by remember { mutableFloatStateOf(0f) }
        var dragStartIndex by remember { mutableIntStateOf(-1) }
        val rowHeight = 56.dp
        val rowHeightPx = with(LocalDensity.current) { rowHeight.toPx() }
        fun moveCard(id: String, target: Int) {
            val from = order.indexOf(id)
            if (from < 0 || target !in order.indices || from == target) return
            order = order.toMutableList().apply { add(target, removeAt(from)) }
        }
        AlertDialog(
            onDismissRequest = {
                editing = false
                draggingId = null
            },
            title = { Text(strings["dash.edit"]) },
            text = {
                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    Text(
                        text = strings["dash.editHint"],
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 6.dp),
                    )
                    order.forEachIndexed { index, id ->
                        key(id) {
                            val dragging = draggingId == id
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(rowHeight)
                                    .zIndex(if (dragging) 1f else 0f)
                                    .graphicsLayer {
                                        translationY = if (dragging) dragOffsetY else 0f
                                        shadowElevation = if (dragging) 6.dp.toPx() else 0f
                                        shape = RoundedCornerShape(12.dp)
                                    }
                                    .background(
                                        color = if (dragging) MaterialTheme.colorScheme.surfaceContainerHighest else Color.Transparent,
                                        shape = RoundedCornerShape(12.dp),
                                    ),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .pointerInput(id, rowHeightPx) {
                                            detectDragGestures(
                                                onDragStart = {
                                                    draggingId = id
                                                    dragStartIndex = order.indexOf(id)
                                                    dragOffsetY = 0f
                                                },
                                                onDrag = { change, dragAmount ->
                                                    val activeId = draggingId
                                                    if (activeId != id) return@detectDragGestures
                                                    change.consume()
                                                    dragOffsetY += dragAmount.y
                                                    if (dragStartIndex >= 0 && rowHeightPx > 0f && order.isNotEmpty()) {
                                                        val target = (dragStartIndex + (dragOffsetY / rowHeightPx).roundToInt())
                                                            .coerceIn(0, order.lastIndex)
                                                        if (target != dragStartIndex) {
                                                            val from = order.indexOf(id)
                                                            if (from >= 0 && target in order.indices) {
                                                                order = order.toMutableList().apply {
                                                                    add(target, removeAt(from))
                                                                }
                                                                dragOffsetY -= (target - dragStartIndex) * rowHeightPx
                                                                dragStartIndex = target
                                                            }
                                                        }
                                                    }
                                                },
                                                onDragEnd = {
                                                    draggingId = null
                                                    dragOffsetY = 0f
                                                    dragStartIndex = -1
                                                },
                                                onDragCancel = {
                                                    draggingId = null
                                                    dragOffsetY = 0f
                                                    dragStartIndex = -1
                                                },
                                            )
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DragHandle,
                                        contentDescription = strings["dash.drag"],
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Text(
                                    text = titles.getValue(id),
                                    style = MaterialTheme.typography.bodyLarge,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Box(
                                    modifier = Modifier
                                        .size(30.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable(enabled = index > 0) { moveCard(id, index - 1) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.KeyboardArrowUp,
                                        contentDescription = strings["dash.moveUp"],
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(
                                            alpha = if (index > 0) 1f else 0.3f,
                                        ),
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .size(30.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable(enabled = index < order.lastIndex) { moveCard(id, index + 1) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.KeyboardArrowDown,
                                        contentDescription = strings["dash.moveDown"],
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(
                                            alpha = if (index < order.lastIndex) 1f else 0.3f,
                                        ),
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                                Checkbox(id in visible, {
                                    visible = if (it) visible + id else visible - id
                                })
                            }
                        }
                    }
                    TextButton(onClick = {
                        draggingId = null
                        order = defaultCards + (titles.keys - defaultCards.toSet())
                        visible = defaultCards.toSet()
                    }) { Text(strings["common.default"]) }
                }
            },
            confirmButton = {
                val selected = order.filter { it in visible }
                TextButton(enabled = selected.isNotEmpty(), onClick = {
                    repository.updateSettings { it.copy(dashboardCards = selected) }
                    draggingId = null
                    editing = false
                }) { Text(strings["common.save"]) }
            },
            dismissButton = {
                TextButton(onClick = {
                    draggingId = null
                    editing = false
                }) { Text(strings["common.cancel"]) }
            },
        )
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
private fun NetworkTile(local: Boolean, refreshKey: Any?, modifier: Modifier) {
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
    val colors = MaterialTheme.colorScheme
    val isAddress = value.isNotBlank() && value != strings["dash.offline"]
    AppCard(modifier = modifier, onClick = if (loading) null else ({ request++ })) {
        Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(if (local) Icons.Rounded.Lan else Icons.Rounded.Public, null, Modifier.size(18.dp), tint = colors.primary)
                Text(strings[if (local) "dash.lan" else "dash.network"], Modifier.weight(1f),
                    style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
                if (loading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                else Icon(Icons.Rounded.Refresh, strings["common.refresh"], Modifier.size(18.dp), tint = colors.primary)
            }
            Text(
                text = display,
                style = MaterialTheme.typography.titleMedium,
                softWrap = true,
                color = if (isAddress) colors.onSurface else colors.onSurfaceVariant,
            )
            if (meta.isNotBlank()) {
                Text(
                    text = meta,
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant,
                )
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
            val result = repository.importFromInput(url.trim(), strings["profiles.addUrl"])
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
private fun FavoriteNodesTile(
    settings: AppSettings,
    state: RunState,
    modifier: Modifier,
    openProxies: () -> Unit,
) {
    val s = LocalStrings.current
    val repository = AppGraph.repository
    val controller = AppGraph.controller
    val scope = rememberCoroutineScope()
    val delays by CoreEvents.delays.collectAsStateWithLifecycle()
    val historyCleared by CoreEvents.historyCleared.collectAsStateWithLifecycle()
    val configRevision by controller.configRevision.collectAsStateWithLifecycle()
    var groups by remember { mutableStateOf(emptyList<ProxyGroupUi>()) }
    var testingAll by remember { mutableStateOf(false) }
    val testing = remember { mutableStateMapOf<String, Boolean>() }
    LaunchedEffect(settings.favoriteNodes, settings.activeProfileId, state, settings.selectedMap, configRevision) {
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
    fun select(group: ProxyGroupUi, node: ProxyNodeUi) {
        scope.launch {
            if (selectProxyNode(group, node, s)) groups = loadProxyGroups()
        }
    }
    fun testNode(node: ProxyNodeUi) {
        if (testing[node.name] == true) return
        testing[node.name] = true
        scope.launch {
            try {
                measureDelay(node.name, settings.testUrl)
            } finally {
                testing[node.name] = false
            }
        }
    }
    fun testAll() {
        if (testingAll) return
        val targets = favorites.map { it.second }.filter { !it.isGroup }
        if (targets.isEmpty()) return
        testingAll = true
        scope.launch {
            try {
                val semaphore = Semaphore(6)
                coroutineScope {
                    targets.map { node ->
                        async {
                            semaphore.withPermit {
                                testing[node.name] = true
                                try {
                                    measureDelay(node.name, settings.testUrl)
                                } finally {
                                    testing[node.name] = false
                                }
                            }
                        }
                    }.awaitAll()
                }
            } finally {
                testingAll = false
            }
        }
    }
    fun removeFavorite(group: ProxyGroupUi, node: ProxyNodeUi) {
        repository.updateSettings { it.copy(favoriteNodes = it.favoriteNodes - "${group.name}::${node.name}") }
    }

    AppCard(modifier = modifier) {
        Column(
            Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 28.dp).padding(end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AppIconBadge(
                    icon = Icons.Rounded.StarBorder,
                    size = 26.dp,
                    containerColor = Color(0xFFF59E0B).copy(alpha = 0.18f),
                    contentColor = if (MaterialTheme.colorScheme.background.luminance() < 0.5f) Color(0xFFFBBF24) else Color(0xFFB45309),
                )
                Text(
                    text = s["dash.favorites"],
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (favorites.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f))
                            .clickable(enabled = !testingAll, onClick = { testAll() }),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (testingAll) CircularProgressIndicator(Modifier.size(15.dp), strokeWidth = 2.dp)
                        else Icon(Icons.Rounded.Bolt, s["proxies.testGroup"], Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }
            if (favorites.isEmpty()) {
                TextButton(onClick = openProxies, contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp)) {
                    Text(s["proxies.favorite"])
                }
            } else {
                favorites.forEach { (group, node) ->
                    key("${group.name}::${node.name}") {
                        val selected = group.now == node.name
                        val delay = if (delays.containsKey(node.name)) delays[node.name] else if (historyCleared) null else node.delay
                        val delayText = when {
                            delay == null -> null
                            delay <= 0 -> s["proxies.timeout"]
                            else -> "$delay ms"
                        }
                        val delayTint = delayColor(delay)
                        val flag = favoriteFlag(node.name)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                                    else Color.Transparent,
                                )
                                .clickable { select(group, node) }
                                .padding(horizontal = 6.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                                contentDescription = if (selected) s["proxies.selected"] else null,
                                modifier = Modifier.size(20.dp),
                                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    if (flag.isNotBlank()) Text(flag, style = MaterialTheme.typography.bodyMedium)
                                    Text(
                                        text = node.name,
                                        modifier = Modifier.weight(1f),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Text(
                                    text = group.name,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            val isTesting = testing[node.name] == true
                            Box(
                                modifier = Modifier
                                    .heightIn(min = 40.dp)
                                    .widthIn(min = 40.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable(onClick = { testNode(node) })
                                    .padding(horizontal = 4.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                when {
                                    isTesting -> CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                                    delayText != null -> Text(delayText, style = MaterialTheme.typography.labelSmall, color = delayTint, maxLines = 1)
                                    else -> Icon(Icons.Rounded.Bolt, s["proxies.delay"], Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            Spacer(Modifier.width(4.dp))
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .clickable { removeFavorite(group, node) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Rounded.Star, s["proxies.favorite"], Modifier.size(19.dp), tint = FavoriteStarColor)
                            }
                        }
                    }
                }
            }
        }
    }
}

private val FavoriteStarColor = Color(0xFFF59E0B)
private val FavoriteRegionFlags = mapOf(
    "hk" to "🇭🇰", "tw" to "🇹🇼", "mo" to "🇲🇴", "cn" to "🇨🇳",
    "jp" to "🇯🇵", "kr" to "🇰🇷", "sg" to "🇸🇬", "us" to "🇺🇸",
    "uk" to "🇬🇧", "gb" to "🇬🇧", "de" to "🇩🇪", "fr" to "🇫🇷",
    "nl" to "🇳🇱", "ca" to "🇨🇦", "au" to "🇦🇺", "ru" to "🇷🇺",
    "in" to "🇮🇳", "tr" to "🇹🇷", "br" to "🇧🇷", "my" to "🇲🇾",
    "th" to "🇹🇭", "vn" to "🇻🇳", "ph" to "🇵🇭", "id" to "🇮🇩",
    "it" to "🇮🇹", "es" to "🇪🇸", "ch" to "🇨🇭", "se" to "🇸🇪",
    "fi" to "🇫🇮", "no" to "🇳🇴", "pl" to "🇵🇱", "ua" to "🇺🇦",
    "ae" to "🇦🇪", "sa" to "🇸🇦", "il" to "🇮🇱", "ar" to "🇦🇷",
    "mx" to "🇲🇽", "nz" to "🇳🇿", "ie" to "🇮🇪", "be" to "🇧🇪",
)
private val FavoriteChineseRegions = mapOf(
    "香港" to "🇭🇰", "台湾" to "🇹🇼", "台灣" to "🇹🇼", "澳门" to "🇲🇴", "澳門" to "🇲🇴",
    "日本" to "🇯🇵", "韩国" to "🇰🇷", "韓國" to "🇰🇷", "新加坡" to "🇸🇬",
    "美国" to "🇺🇸", "美國" to "🇺🇸", "英国" to "🇬🇧", "英國" to "🇬🇧",
    "德国" to "🇩🇪", "德國" to "🇩🇪", "法国" to "🇫🇷", "法國" to "🇫🇷",
)

private fun containsFlagEmoji(text: String): Boolean {
    var index = 0
    while (index < text.length) {
        val codePoint = text.codePointAt(index)
        if (codePoint in 0x1F1E6..0x1F1FF) {
            val nextIndex = index + Character.charCount(codePoint)
            if (nextIndex < text.length) {
                val nextCodePoint = text.codePointAt(nextIndex)
                if (nextCodePoint in 0x1F1E6..0x1F1FF) return true
            }
        }
        index += Character.charCount(codePoint)
    }
    return false
}

private fun favoriteFlag(name: String): String {
    if (containsFlagEmoji(name)) return ""
    for (token in name.lowercase().split(Regex("[^a-z0-9]+"))) {
        FavoriteRegionFlags[token]?.let { return it }
    }
    for ((keyword, flag) in FavoriteChineseRegions) {
        if (name.contains(keyword)) return flag
    }
    return ""
}

@Composable
private fun DashboardImportAction(icon: ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier.fillMaxHeight().heightIn(min = 64.dp).clip(MaterialTheme.shapes.medium)
            .background(colors.surfaceContainerHigh).clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
    ) {
        Icon(icon, null, Modifier.size(20.dp), tint = colors.primary)
        Text(label, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
    }
}

@Composable
private fun ModeSelector(modes: List<String>, selected: String, horizontal: Boolean, enabled: Boolean, select: (String) -> Unit) {
    val strings = LocalStrings.current
    val colors = MaterialTheme.colorScheme
    if (!horizontal) {
        Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            for (mode in modes) {
                val active = selected == mode
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(MaterialTheme.shapes.small)
                        .background(if (active) colors.primaryContainer else Color.Transparent)
                        .selectable(active, enabled = enabled, role = Role.RadioButton) { select(mode) }
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    RadioButton(selected = active, onClick = null, enabled = enabled)
                    Text(strings["dash.$mode"], style = MaterialTheme.typography.titleSmall,
                        color = if (active) colors.onPrimaryContainer else colors.onSurface)
                }
            }
        }
        return
    }
    val group = Modifier.fillMaxWidth().selectableGroup().clip(MaterialTheme.shapes.medium)
        .background(colors.surfaceContainerHigh).padding(3.dp)
    val options: @Composable (Modifier) -> Unit = { cell ->
        for (mode in modes) {
            val active = selected == mode
            Box(
                cell.heightIn(min = 48.dp).clip(MaterialTheme.shapes.small)
                    .background(if (active) colors.primary else Color.Transparent)
                    .selectable(active, enabled = enabled, role = Role.RadioButton) { select(mode) }
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(strings["dash.$mode"], style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (active) colors.onPrimary else colors.onSurfaceVariant)
            }
        }
    }
    Row(group) { options(Modifier.weight(1f)) }
}

private val compactCards = setOf("network", "lan", "memory", "vpn")
private val wideCards = setOf("profile", "speed", "add", "wideMode", "favorites")

private data class DashboardPanel(val left: List<String>, val right: List<String> = emptyList())

// Wide cards delimit runs, so packing never moves a tile across a wide card.
private fun dashboardPanels(cards: List<String>, paired: Boolean): List<DashboardPanel> = buildList {
    val pending = cards.toMutableList()
    while (pending.isNotEmpty()) {
        val first = pending.removeAt(0)
        if (!paired || first in wideCards || pending.isEmpty() || pending.first() in wideCards) {
            add(DashboardPanel(listOf(first)))
            continue
        }
        val second = pending.removeAt(0)
        val left = mutableListOf(first)
        val right = mutableListOf(second)
        if ((first in compactCards) != (second in compactCards)) {
            val next = pending.takeWhile { it !in wideCards }.firstOrNull { it in compactCards }
            if (next != null) {
                (if (first in compactCards) left else right).add(next)
                pending.remove(next)
            } else {
                add(DashboardPanel(left))
                pending.add(0, second)
                continue
            }
        }
        add(DashboardPanel(left, right))
    }
}

@Composable
private fun DashboardRow(row: List<DashboardPanel>, tile: @Composable (String, Modifier, Boolean) -> Unit) {
    val gap = Arrangement.spacedBy(8.dp)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = gap) {
        for (panel in row) {
            Row(Modifier.weight(1f).height(IntrinsicSize.Min), horizontalArrangement = gap) {
                for (stack in listOf(panel.left, panel.right)) {
                    if (stack.isEmpty()) continue
                    val besideMode = panel.left.first() == "mode" || panel.right.firstOrNull() == "mode"
                    val weight = if (besideMode && stack.any { it == "network" || it == "lan" }) 1.5f else 1f
                    Column(Modifier.weight(weight).fillMaxHeight(), verticalArrangement = gap) {
                        for (id in stack) key(id) {
                            tile(id, Modifier.fillMaxWidth().weight(1f), panel.right.isEmpty())
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TransferValues(traffic: Traffic, rate: Boolean, horizontal: Boolean) {
    val strings = LocalStrings.current
    val colors = MaterialTheme.colorScheme
    val content: @Composable (Modifier) -> Unit = { part ->
        for (upload in listOf(true, false)) {
            val value = formatBytes(if (upload) traffic.up else traffic.down)
            val label = if (upload) "↑ ${strings["dash.upload"]}" else "↓ ${strings["dash.download"]}"
            Column(part) {
                Text(label, style = MaterialTheme.typography.labelMedium, color = if (upload) colors.tertiary else colors.primary)
                Text(if (rate) "$value/s" else value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
        }
    }
    if (horizontal) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { content(Modifier.weight(1f)) }
    else Column(verticalArrangement = Arrangement.spacedBy(4.dp)) { content(Modifier) }
}

@Composable
private fun TrafficSummary(total: Traffic, uptime: String, horizontal: Boolean) {
    TransferValues(total, rate = false, horizontal = horizontal)
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
    Text(LocalStrings.current["dash.uptime"], style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(uptime, style = MaterialTheme.typography.titleMedium)
}

@Composable
private fun DashboardTile(
    title: String,
    icon: ImageVector,
    modifier: Modifier,
    compact: Boolean,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    AppCard(modifier = modifier, onClick = onClick) {
        val inset = if (compact) 10.dp else 12.dp
        Column(Modifier.fillMaxSize().padding(inset), verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                AppIconBadge(
                    icon = icon,
                    size = if (compact) 22.dp else 26.dp,
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = title,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (onClick != null) Icon(Icons.Rounded.ChevronRight, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            content()
        }
    }
}

@Composable
private fun SpeedChart(history: List<Traffic>) {
    val colors = MaterialTheme.colorScheme
    Canvas(Modifier.fillMaxWidth().height(60.dp).padding(vertical = 2.dp)) {
        val peak = (history.maxOfOrNull { maxOf(it.up, it.down) } ?: 0L).coerceAtLeast(1L)
        for (line in 0..2) {
            val y = size.height * line / 2f
            drawLine(colors.outlineVariant.copy(alpha = 0.55f), Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
        }
        for (i in 1 until history.size) {
            fun point(index: Int, value: Long) = Offset(size.width * (40 - history.size + index) / 39f, size.height * (1f - value.toFloat() / peak))
            drawLine(colors.tertiary, point(i-1, history[i-1].up), point(i, history[i].up), 2.dp.toPx())
            drawLine(colors.primary, point(i-1, history[i-1].down), point(i, history[i].down), 2.dp.toPx())
        }
    }
}
