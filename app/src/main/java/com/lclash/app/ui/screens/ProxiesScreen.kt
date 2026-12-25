package com.lclash.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.key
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
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lclash.app.AppGraph
import com.lclash.app.CoreEvents
import com.lclash.app.data.ProxyGroupUi
import com.lclash.app.data.ProxyNodeUi
import com.lclash.app.service.RunState
import com.lclash.app.ui.LocalStrings
import com.lclash.app.ui.components.ScreenHeader
import com.lclash.core.CoreBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

@Composable
fun ProxiesScreen(
    runState: RunState,
    onOpenProfiles: () -> Unit,
    onProviders: () -> Unit,
) {
    val strings = LocalStrings.current
    val repository = AppGraph.repository
    val settings by repository.settings.collectAsStateWithLifecycle()
    val delays by CoreEvents.delays.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    var groups by remember { mutableStateOf<List<ProxyGroupUi>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    val testing = remember { mutableStateMapOf<String, Boolean>() }
    var tabbed by rememberSaveable { mutableStateOf(true) }
    var active by rememberSaveable(settings.activeProfileId) { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf("") }
    var search by rememberSaveable { mutableStateOf(false) }
    var sort by rememberSaveable { mutableStateOf("common.default") }
    var menu by remember { mutableStateOf(false) }

    suspend fun refresh() {
        loading = true
        groups = loadProxyGroups()
        loading = false
    }

    LaunchedEffect(runState) {
        // Core warm-up is asynchronous on cold start; retry briefly.
        repeat(3) {
            refresh()
            if (groups.isNotEmpty()) return@LaunchedEffect
            delay(1200L)
        }
    }

    fun select(group: ProxyGroupUi, node: ProxyNodeUi) {
        scope.launch {
            val error = changeProxyNode(group.name, node.name)
            if (error.isNullOrBlank()) {
                repository.saveProxySelection(group.name, node.name)
                groups = loadProxyGroups()
            } else {
                repository.postMessage(strings.format("proxies.changeFailed", error))
            }
        }
    }

    fun testGroup(group: ProxyGroupUi) {
        if (testing[group.name] == true) return
        testing[group.name] = true
        scope.launch {
            try {
                val candidates = group.options.filter { !it.isGroup }.ifEmpty { group.options }
                val semaphore = Semaphore(6)
                coroutineScope {
                    candidates.map { node ->
                        async {
                            semaphore.withPermit {
                                measureDelay(node.name, settings.testUrl)
                            }
                        }
                    }.awaitAll()
                }
            } finally {
                testing[group.name] = false
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        ScreenHeader(
            title = strings["proxies.title"],
            actions = {
                if (loading) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                }
                IconButton(onClick = { search = !search; query = "" }) { Icon(Icons.Rounded.Search, strings["common.search"]) }
                IconButton(onClick = { tabbed = !tabbed }) { Icon(if (tabbed) Icons.Rounded.ViewList else Icons.Rounded.GridView, strings["proxies.layout"]) }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, strings["tools.more"]) }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        for (option in listOf("common.default", "common.name", "proxies.delay")) {
                            DropdownMenuItem(text = { Text("${strings["common.sort"]} · ${strings[option]}") },
                                leadingIcon = { RadioButton(sort == option, null) }, onClick = { sort = option; menu = false })
                        }
                        DropdownMenuItem(text = { Text(strings["settings.providers"]) }, onClick = { menu = false; onProviders() })
                        DropdownMenuItem(text = { Text(strings["common.refresh"]) }, onClick = { menu = false; scope.launch { refresh() } })
                        DropdownMenuItem(text = { Text(strings["proxies.clearDelays"]) }, onClick = { menu = false; CoreEvents.clearDelays() })
                    }
                }
            },
        )

        if (search) OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            singleLine = true, placeholder = { Text(strings["common.search"]) }, shape = MaterialTheme.shapes.extraLarge)
        val visible = remember(groups, query, sort, delays) {
            groups.map { group ->
                val nodes = group.options.filter { it.name.contains(query.trim(), true) || it.type.contains(query.trim(), true) }
                group.copy(options = when (sort) {
                    "common.name" -> nodes.sortedBy { it.name.lowercase() }
                    "proxies.delay" -> nodes.sortedBy { (delays[it.name] ?: it.delay)?.takeIf { ms -> ms > 0 } ?: Int.MAX_VALUE }
                    else -> nodes
                })
            }
        }
        if (groups.isEmpty() && !loading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    modifier = Modifier.padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = strings["proxies.noGroups"],
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = strings["proxies.stoppedHint"],
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    OutlinedButton(onClick = onOpenProfiles) {
                        Text(strings["tab.profiles"])
                    }
                }
            }
        } else if (tabbed && visible.isNotEmpty()) {
            val current = visible.firstOrNull { it.name == active } ?: visible.first()
            LazyRow(contentPadding = PaddingValues(horizontal = 12.dp)) {
                items(visible, key = { it.name }) { group ->
                    Tab(selected = group.name == current.name, onClick = { active = group.name },
                        text = { Text(group.name, maxLines = 1) }, modifier = Modifier.width(132.dp))
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${current.type} · ${current.options.size} ${strings["proxies.nodes"]}\n${current.now}", Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                TextButton(onClick = { testGroup(current) }, enabled = current.options.isNotEmpty() && testing[current.name] != true) {
                    Text(strings[if (testing[current.name] == true) "proxies.testing" else "proxies.testGroup"])
                }
            }
            if (current.options.isEmpty()) Text(strings["common.noneFound"], Modifier.padding(24.dp))
            key(current.name, query) {
                LazyVerticalGrid(columns = GridCells.Adaptive(148.dp), contentPadding = PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(current.options) { node ->
                        val selected = node.name == current.now
                        val ms = delays[node.name] ?: node.delay
                        Card(onClick = { select(current, node) }, colors = CardDefaults.cardColors(containerColor =
                            if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer)) {
                            Column(Modifier.fillMaxWidth().padding(12.dp)) {
                                Text(node.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (selected) Icon(Icons.Rounded.Check, strings["proxies.selected"], Modifier.size(16.dp))
                                    Text(node.type, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall)
                                    TextButton(onClick = { scope.launch { measureDelay(node.name, settings.testUrl) } }, contentPadding = PaddingValues(0.dp)) {
                                        Text(when { ms == null -> strings["proxies.testGroup"]; ms <= 0 -> strings["proxies.timeout"]; else -> "$ms ms" }, style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp, top = 4.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (delays.isNotEmpty()) {
                    item(key = "delay-header") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = strings["proxies.testHint"],
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { CoreEvents.clearDelays() }) {
                                Text(strings["proxies.clearDelays"])
                            }
                        }
                    }
                } else {
                    item(key = "hint") {
                        Text(
                            text = strings["proxies.testHint"],
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                    }
                }
                items(visible, key = { it.name }) { group ->
                    ProxyGroupCard(
                        group = group,
                        delays = delays,
                        isTesting = testing[group.name] == true,
                        onSelect = { node -> select(group, node) },
                        onTest = { testGroup(group) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ProxyGroupCard(
    group: ProxyGroupUi,
    delays: Map<String, Int>,
    isTesting: Boolean,
    onSelect: (ProxyNodeUi) -> Unit,
    onTest: () -> Unit,
) {
    val strings = LocalStrings.current
    var expanded by remember(group.name) { mutableStateOf(true) }

    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = group.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val subtitle = buildString {
                        append(group.type.ifBlank { "Group" })
                        if (group.now.isNotBlank()) {
                            append(" · ")
                            append(strings["proxies.selected"])
                            append(": ")
                            append(group.now)
                        }
                        append(" · ")
                        append(group.options.size)
                        append(" ")
                        append(strings["proxies.nodes"])
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (expanded) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 12.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Spacer(Modifier.weight(1f))
                    OutlinedButton(onClick = onTest, enabled = !isTesting) {
                        if (isTesting) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text(strings["proxies.testing"])
                        } else {
                            Text(strings["proxies.testGroup"])
                        }
                    }
                }
                group.options.forEach { node ->
                    val selected = node.name == group.now
                    val delayValue = delays[node.name] ?: node.delay
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(node) }
                            .padding(start = 8.dp, end = 16.dp, top = 2.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = selected, onClick = null)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = node.name,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (node.type.isNotBlank()) {
                                Text(
                                    text = node.type,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        if (delayValue != null) {
                            val (text, color) = when {
                                delayValue < 0 -> strings["proxies.timeout"] to MaterialTheme.colorScheme.error
                                delayValue < 200 -> "$delayValue ms" to MaterialTheme.colorScheme.primary
                                delayValue < 500 -> "$delayValue ms" to MaterialTheme.colorScheme.tertiary
                                else -> "$delayValue ms" to MaterialTheme.colorScheme.error
                            }
                            Text(
                                text = text,
                                style = MaterialTheme.typography.labelMedium,
                                color = color,
                            )
                        }
                    }
                }
                Spacer(Modifier.size(8.dp))
            }
        }
    }
}

private suspend fun loadProxyGroups(): List<ProxyGroupUi> = withContext(Dispatchers.IO) {
    runCatching {
        val raw = CoreBridge.invoke("getProxies") ?: return@runCatching emptyList()
        val json = JSONObject(raw)
        val error = json.optJSONObject("error")
        if (error != null) error(error.optString("message", "core error"))
        val result = json.optJSONObject("result") ?: return@runCatching emptyList()
        val proxies = result.optJSONObject("proxies") ?: return@runCatching emptyList()
        val all = result.optJSONArray("all").toStringList()

        val groupNames = LinkedHashSet<String>()
        all.forEach { name ->
            if (proxies.optJSONObject(name)?.optJSONArray("all") != null) groupNames.add(name)
        }
        proxies.keys().forEach { name ->
            if (proxies.optJSONObject(name)?.optJSONArray("all") != null) groupNames.add(name)
        }

        groupNames.mapNotNull { name ->
            val obj = proxies.optJSONObject(name) ?: return@mapNotNull null
            val options = obj.optJSONArray("all").toStringList()
            ProxyGroupUi(
                name = name,
                type = obj.optString("type"),
                now = obj.optString("now"),
                options = options.map { nodeName ->
                    val p = proxies.optJSONObject(nodeName)
                    val isGroup = p?.optJSONArray("all") != null
                    ProxyNodeUi(
                        name = nodeName,
                        type = p?.optString("type").orEmpty().ifBlank { if (isGroup) "group" else "" },
                        delay = historyDelay(p),
                        alive = p?.optBoolean("alive", true) ?: true,
                        isGroup = isGroup,
                    )
                },
            )
        }
    }.getOrDefault(emptyList())
}

private suspend fun changeProxyNode(groupName: String, nodeName: String): String? = withContext(Dispatchers.IO) {
    runCatching {
        val args = JSONObject().apply {
            put("group-name", groupName)
            put("proxy-name", nodeName)
        }
        val raw = CoreBridge.invoke("changeProxy", args) ?: return@runCatching "no response"
        val json = JSONObject(raw)
        json.optJSONObject("error")?.let { return@runCatching it.optString("message", "error") }
        json.optString("result").ifBlank { null }
    }.getOrElse { it.message ?: it.javaClass.simpleName }
}

private suspend fun measureDelay(nodeName: String, testUrl: String): Int = withContext(Dispatchers.IO) {
    val value = runCatching {
        val args = JSONObject().apply {
            put("proxy-name", nodeName)
            put("test-url", testUrl)
            put("timeout", 5_000L)
        }
        val raw = CoreBridge.invoke("asyncTestDelay", args)
        val json = JSONObject(raw.orEmpty())
        json.optJSONObject("result")?.optInt("value", -1) ?: -1
    }.getOrDefault(-1)
    CoreEvents.setDelay(nodeName, value)
    value
}

private fun JSONArray?.toStringList(): List<String> {
    if (this == null) return emptyList()
    return buildList {
        for (index in 0 until length()) {
            val value = optString(index)
            if (value.isNotBlank()) add(value)
        }
    }
}

private fun historyDelay(proxy: JSONObject?): Int? {
    val history = proxy?.optJSONArray("history") ?: return null
    for (index in history.length() - 1 downTo 0) {
        val item = history.optJSONObject(index) ?: continue
        val delay = item.optInt("delay", 0)
        if (delay > 0) return delay
    }
    return null
}
