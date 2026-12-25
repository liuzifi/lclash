package com.lclash.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sort
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lclash.app.AppGraph
import com.lclash.app.data.ConnectionUi
import com.lclash.app.service.RunState
import com.lclash.app.ui.LocalStrings
import com.lclash.app.ui.components.ScreenHeader
import com.lclash.app.ui.components.SectionCard
import com.lclash.app.ui.components.formatBytes
import com.lclash.app.ui.components.formatDuration
import com.lclash.core.CoreBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.time.OffsetDateTime

private data class ConnectionSnapshotUi(
    val uploadTotal: Long = 0L,
    val downloadTotal: Long = 0L,
    val connections: List<ConnectionUi> = emptyList(),
)

@Composable
fun ConnectionsScreen(
    runState: RunState,
    onStart: () -> Unit,
    onBack: (() -> Unit)? = null,
) {
    val strings = LocalStrings.current
    val repository = AppGraph.repository
    val scope = rememberCoroutineScope()
    val started = runState == RunState.STARTED

    var snapshot by remember { mutableStateOf(ConnectionSnapshotUi()) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var actionBusy by remember { mutableStateOf(false) }
    var search by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var byTraffic by rememberSaveable { mutableStateOf(false) }

    suspend fun refresh() {
        val next = withContext(Dispatchers.IO) { loadConnections() }
        snapshot = next
        now = System.currentTimeMillis()
    }

    LaunchedEffect(runState) {
        if (!started) {
            snapshot = ConnectionSnapshotUi()
            return@LaunchedEffect
        }
        while (isActive) {
            runCatching { refresh() }
            delay(1000L)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        ScreenHeader(
            title = strings["connections.title"],
            subtitle = if (started) {
                strings.format("connections.count", snapshot.connections.size)
            } else {
                null
            },
            onBack = onBack,
            actions = {
                if (started) {
                    IconButton(onClick = { search = !search; query = "" }) { Icon(Icons.Rounded.Search, strings["common.search"]) }
                    IconButton(onClick = { byTraffic = !byTraffic }) {
                        Icon(Icons.Rounded.Sort, strings["dash.total"], tint = if (byTraffic) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(enabled = !actionBusy, onClick = {
                        actionBusy = true
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) { callCoreNoArgs("closeConnections") }
                            actionBusy = false
                            if (ok) {
                                repository.postMessage(strings["connections.closedAll"])
                                runCatching { refresh() }
                            }
                        }
                    }) {
                        Icon(Icons.Rounded.DeleteSweep, contentDescription = strings["connections.closeAll"])
                    }
                    IconButton(enabled = !actionBusy, onClick = {
                        actionBusy = true
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) { callCoreNoArgs("resetConnections") }
                            actionBusy = false
                            if (ok) repository.postMessage(strings["connections.resetDone"])
                        }
                    }) {
                        Icon(Icons.Rounded.Refresh, contentDescription = strings["connections.reset"])
                    }
                }
            },
        )

        if (!started) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    modifier = Modifier.padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = strings["connections.empty"],
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = strings["connections.warmHint"],
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Button(onClick = onStart) {
                        Text(strings["dash.start"])
                    }
                }
            }
            return@Column
        }

        if (search) OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            singleLine = true, placeholder = { Text(strings["common.search"]) }, shape = MaterialTheme.shapes.extraLarge)
        val visible = remember(snapshot, query, byTraffic) {
            val filtered = snapshot.connections.filter { c ->
                query.isBlank() || listOf(c.destination, c.source, c.rule, c.chains, c.network).any { it.contains(query.trim(), true) }
            }
            if (byTraffic) filtered.sortedByDescending { it.upload + it.download } else filtered
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "summary") {
                SectionCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = strings["connections.upload"],
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = formatBytes(snapshot.uploadTotal),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = strings["connections.download"],
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = formatBytes(snapshot.downloadTotal),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }

            if (visible.isEmpty()) {
                item(key = "empty") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 48.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = strings[if (query.isBlank()) "connections.empty" else "common.noneFound"],
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            items(visible, key = { it.id }) { connection ->
                ConnectionCard(
                    connection = connection,
                    now = now,
                    onClose = {
                        scope.launch {
                            val closed = withContext(Dispatchers.IO) {
                                runCatching {
                                    val raw = CoreBridge.invoke("closeConnection", connection.id)
                                    val json = JSONObject(raw.orEmpty())
                                    json.optJSONObject("error") == null && json.optBoolean("result", true)
                                }.getOrDefault(false)
                            }
                            if (closed) runCatching { refresh() }
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun ConnectionCard(
    connection: ConnectionUi,
    now: Long,
    onClose: () -> Unit,
) {
    val strings = LocalStrings.current
    val durationMillis = if (connection.startMillis > 0L) (now - connection.startMillis).coerceAtLeast(0L) else 0L

    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = connection.destination.ifBlank { strings["common.unknown"] },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${connection.network.uppercase()} · ${connection.source.ifBlank { "-" }}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = onClose) {
                    Icon(Icons.Rounded.Close, contentDescription = strings["connections.close"])
                }
            }
            if (connection.chains.isNotBlank()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = strings["connections.chains"] + ": ",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = connection.chains,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (connection.rule.isNotBlank()) {
                Text(
                    text = strings["connections.rule"] + ": " + connection.rule,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "↑ ${formatBytes(connection.upload)}  ↓ ${formatBytes(connection.download)}",
                    style = MaterialTheme.typography.labelMedium,
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    text = "${strings["connections.duration"]} ${if (durationMillis > 0L) formatDuration(durationMillis) else "-"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private suspend fun callCoreNoArgs(method: String): Boolean = runCatching {
    val raw = CoreBridge.invoke(method) ?: return@runCatching false
    val json = JSONObject(raw)
    json.optJSONObject("error") == null && json.optBoolean("result", true)
}.getOrDefault(false)

private suspend fun loadConnections(): ConnectionSnapshotUi = runCatching {
    val raw = CoreBridge.invoke("getConnections") ?: return@runCatching ConnectionSnapshotUi()
    val root = JSONObject(raw)
    if (root.optJSONObject("error") != null) return@runCatching ConnectionSnapshotUi()
    val snapshot = root.optJSONObject("result") ?: return@runCatching ConnectionSnapshotUi()
    val array = snapshot.optJSONArray("connections") ?: snapshot.optJSONArray("Connections")
    ConnectionSnapshotUi(
        uploadTotal = firstLong(snapshot, "uploadTotal", "UploadTotal"),
        downloadTotal = firstLong(snapshot, "downloadTotal", "DownloadTotal"),
        connections = parseConnections(array),
    )
}.getOrDefault(ConnectionSnapshotUi())

private fun parseConnections(array: JSONArray?): List<ConnectionUi> {
    if (array == null) return emptyList()
    return buildList {
        for (index in 0 until array.length()) {
            val obj = array.optJSONObject(index) ?: continue
            val id = obj.optString("id").ifBlank { obj.optString("ID") }
            if (id.isBlank()) continue
            val metadata = obj.optJSONObject("metadata") ?: obj.optJSONObject("Metadata")
            val host = metadata?.optString("host").orEmpty()
            val destinationIp = metadata?.optString("destinationIP").orEmpty()
            val port = metadata?.optInt("destinationPort", 0) ?: 0
            val destination = when {
                host.isNotBlank() && port > 0 -> "$host:$port"
                host.isNotBlank() -> host
                destinationIp.isNotBlank() && port > 0 -> "$destinationIp:$port"
                else -> destinationIp.ifBlank { "?" }
            }
            val sourceIp = metadata?.optString("sourceIP").orEmpty()
            val sourcePort = metadata?.optInt("sourcePort", 0) ?: 0
            val source = when {
                sourceIp.isNotBlank() && sourcePort > 0 -> "$sourceIp:$sourcePort"
                else -> sourceIp
            }
            val chains = obj.optJSONArray("chains")?.let { list ->
                buildList {
                    for (i in 0 until list.length()) {
                        val value = list.optString(i)
                        if (value.isNotBlank()) add(value)
                    }
                }
            }.orEmpty().joinToString(" → ")
            val ruleType = obj.optString("rule")
            val rulePayload = obj.optString("rulePayload")
            val rule = listOf(ruleType, rulePayload)
                .filter { it.isNotBlank() }
                .joinToString(" ")
            add(
                ConnectionUi(
                    id = id,
                    host = host,
                    destination = destination,
                    network = metadata?.optString("network").orEmpty().ifBlank { "tcp" },
                    source = source,
                    rule = rule,
                    chains = chains,
                    upload = obj.optLong("upload"),
                    download = obj.optLong("download"),
                    start = obj.optString("start"),
                    startMillis = parseStartMillis(obj.optString("start")),
                ),
            )
        }
    }
}

private fun firstLong(json: JSONObject, vararg keys: String): Long {
    for (key in keys) {
        if (json.has(key)) return json.optLong(key)
    }
    return 0L
}

private fun parseStartMillis(raw: String): Long {
    if (raw.isBlank()) return 0L
    return runCatching { OffsetDateTime.parse(raw).toInstant().toEpochMilli() }
        .getOrElse { runCatching { java.time.Instant.parse(raw).toEpochMilli() }.getOrDefault(0L) }
}
