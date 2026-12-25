package com.lclash.app.ui.screens

import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lclash.app.AppGraph
import com.lclash.app.data.AppSettings
import com.lclash.app.service.RunState
import com.lclash.app.ui.LocalStrings
import com.lclash.app.ui.components.*
import com.lclash.core.CoreBridge
import com.lclash.service.models.Traffic
import com.lclash.service.models.requestCoreTraffic
import kotlinx.coroutines.*
import org.json.JSONObject

@Composable
fun DashboardScreen(runState: RunState, onStart: () -> Unit, onStop: () -> Unit, onOpenTab: (Int) -> Unit) {
    val strings = LocalStrings.current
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
    var changing by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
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
    val titles = mapOf("profile" to strings["dash.currentProfile"], "speed" to strings["dash.speed"],
        "mode" to strings["dash.mode"], "traffic" to strings["dash.total"], "memory" to strings["dash.memory"], "quick" to strings["dash.quick"])
    Box(Modifier.fillMaxSize()) {
        Column {
            ScreenHeader(strings["dash.title"], actions = {
                IconButton(onClick = { editing = true }) { Icon(Icons.Rounded.Edit, strings["dash.edit"]) }
            })
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                val columns = when { maxWidth >= 840.dp -> 3; maxWidth >= 340.dp -> 2; else -> 1 }
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error, maxLines = 4, overflow = TextOverflow.Ellipsis) }
                    for (row in settings.dashboardCards.chunked(columns)) {
                        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            for (id in row) {
                                val icon = when (id) {
                                    "profile" -> Icons.Rounded.Article
                                    "speed" -> Icons.Rounded.ShowChart
                                    "mode" -> Icons.Rounded.CallSplit
                                    "traffic" -> Icons.Rounded.DataUsage
                                    "memory" -> Icons.Rounded.Memory
                                    else -> Icons.Rounded.Tune
                                }
                                val tab = when (id) { "profile" -> 2; "traffic", "speed" -> 3; else -> null }
                                DashboardTile(titles.getValue(id), icon, Modifier.weight(1f).fillMaxHeight()
                                    .then(if (tab != null) Modifier.clickable { onOpenTab(tab) } else Modifier)) {
                                    when (id) {
                                        "profile" -> {
                                            Text(active?.label ?: strings["dash.noProfile"], style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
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
                                        "mode" -> for (mode in listOf("", "rule", "global", "direct")) {
                                            Row(Modifier.fillMaxWidth().clickable(enabled = !changing && !busy) {
                                                if (settings.outboundMode == mode) return@clickable
                                                changing = true
                                                scope.launch {
                                                    val old = settings.outboundMode
                                                    try {
                                                        repository.updateSettings { it.copy(outboundMode = mode) }
                                                        if (!controller.reloadConfig()) repository.updateSettings { it.copy(outboundMode = old) }
                                                    } finally { changing = false }
                                                }
                                            }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                                                RadioButton(settings.outboundMode == mode, null)
                                                Spacer(Modifier.width(10.dp))
                                                Text(strings[if (mode.isEmpty()) "common.default" else "dash.$mode"])
                                            }
                                        }
                                        "traffic" -> {
                                            Text("↑ ${formatBytes(total.up)}", style = MaterialTheme.typography.titleMedium)
                                            Text("↓ ${formatBytes(total.down)}", style = MaterialTheme.typography.titleMedium)
                                            Spacer(Modifier.height(12.dp))
                                            Text(strings["dash.uptime"], style = MaterialTheme.typography.labelMedium)
                                            Text(formatDuration(if (started) (now - startedAt).coerceAtLeast(0L) else 0L))
                                        }
                                        "memory" -> {
                                            Text(if (memory > 0) formatBytes(memory) else "—", style = MaterialTheme.typography.titleLarge)
                                            Text(strings["dash.state.${runState.name.lowercase()}"], style = MaterialTheme.typography.bodySmall)
                                        }
                                        "quick" -> for (index in listOf(1, 4)) {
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
}

@Composable
private fun DashboardTile(title: String, icon: ImageVector, modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    Card(modifier, shape = MaterialTheme.shapes.large, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(icon, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                Text(title, style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(4.dp))
            content()
        }
    }
}

@Composable
private fun SpeedChart(history: List<Traffic>) {
    val colors = MaterialTheme.colorScheme
    Canvas(Modifier.fillMaxWidth().height(38.dp)) {
        val peak = (history.maxOfOrNull { maxOf(it.up, it.down) } ?: 0L).coerceAtLeast(1L)
        drawLine(colors.outlineVariant, Offset(0f, size.height), Offset(size.width, size.height))
        for (i in 1 until history.size) {
            fun point(index: Int, value: Long) = Offset(size.width * (40 - history.size + index) / 39f, size.height * (1f - value.toFloat() / peak))
            drawLine(colors.tertiary, point(i-1, history[i-1].up), point(i, history[i].up), 2.dp.toPx())
            drawLine(colors.primary, point(i-1, history[i-1].down), point(i, history[i].down), 2.dp.toPx())
        }
    }
}
