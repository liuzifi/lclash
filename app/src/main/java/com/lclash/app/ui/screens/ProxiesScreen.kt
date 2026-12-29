package com.lclash.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
import com.lclash.app.ui.PinyinSearch
import com.lclash.app.ui.Strings
import com.lclash.app.ui.components.AppCard
import com.lclash.app.ui.components.AppMenu
import com.lclash.app.ui.components.AppMenuItem
import com.lclash.app.ui.components.AppModalBottomSheet
import com.lclash.app.ui.components.SearchableHeader
import com.lclash.app.ui.components.delayColor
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProxiesScreen(
    runState: RunState,
    onOpenProfiles: () -> Unit,
    onProviders: () -> Unit,
) {
    val strings = LocalStrings.current
    val repository = AppGraph.repository
    val controller = AppGraph.controller
    val settings by repository.settings.collectAsStateWithLifecycle()
    val delays by CoreEvents.delays.collectAsStateWithLifecycle()
    val historyCleared by CoreEvents.historyCleared.collectAsStateWithLifecycle()
    val configRevision by controller.configRevision.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    var groups by remember { mutableStateOf<List<ProxyGroupUi>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    val testing = remember { mutableStateMapOf<String, Boolean>() }
    val tabbed = settings.proxyStyle != "list"
    var active by rememberSaveable(settings.activeProfileId) { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf("") }
    var search by rememberSaveable { mutableStateOf(false) }
    val sort = settings.proxySort
    var showSettings by remember { mutableStateOf(false) }
    var locate by remember { mutableStateOf(false) }
    val expanded = remember(settings.activeProfileId) { mutableStateMapOf<String, Boolean>() }
    var menu by remember { mutableStateOf(false) }

    suspend fun refresh() {
        loading = true
        try {
            groups = loadProxyGroups()
        } finally {
            loading = false
        }
    }

    LaunchedEffect(runState, settings.activeProfileId, configRevision) {
        // Core warm-up / profile reload is asynchronous; refresh again once a
        // config actually finishes applying, and retry briefly if empty.
        repeat(3) {
            refresh()
            if (groups.isNotEmpty()) return@LaunchedEffect
            delay(1200L)
        }
    }

    fun select(group: ProxyGroupUi, node: ProxyNodeUi) {
        scope.launch {
            if (selectProxyNode(group, node, strings)) {
                active = group.name
                groups = loadProxyGroups()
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

    val showGlobalGroup = settings.outboundMode.equals("global", ignoreCase = true)
    val availableGroups = remember(groups, showGlobalGroup) {
        if (showGlobalGroup) groups else groups.filterNot { it.name == "GLOBAL" }
    }

    if (showSettings) AppModalBottomSheet(onDismissRequest = { showSettings = false },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp)) {
            @Composable fun options(title: String, selected: String, values: List<String>, change: (String) -> Unit) {
                Text(strings[title], style = MaterialTheme.typography.titleSmall)
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (value in values) {
                        val label = if (value == "default" || value == "name") "common.$value" else "proxies.$value"
                        FilterChip(selected == value, { change(value) }, { Text(strings[label]) }, leadingIcon = {
                            val icon = when (value) {
                                "tab" -> Icons.Rounded.ViewCarousel
                                "list" -> Icons.Rounded.ViewList
                                "default" -> Icons.Rounded.Sort
                                "name" -> Icons.Rounded.SortByAlpha
                                "delay" -> Icons.Rounded.Speed
                                else -> null
                            }
                            if (icon != null) Icon(icon, null, Modifier.size(18.dp))
                            else if (selected == value) Icon(Icons.Rounded.Check, null, Modifier.size(18.dp))
                        })
                    }
                }
            }
            options("proxies.style", settings.proxyStyle, listOf("tab", "list")) { v -> repository.updateSettings { it.copy(proxyStyle = v) } }
            options("common.sort", sort, listOf("default", "delay", "name")) { v -> repository.updateSettings { it.copy(proxySort = v) } }
            options("proxies.layout", settings.proxyLayout, listOf("loose", "standard", "tight")) { v -> repository.updateSettings { it.copy(proxyLayout = v) } }
            options("proxies.size", settings.proxySize, listOf("expand", "shrink", "min")) { v -> repository.updateSettings { it.copy(proxySize = v) } }
            options("proxies.icons", settings.proxyIcons, listOf("none", "standard", "icon")) { v -> repository.updateSettings { it.copy(proxyIcons = v) } }
        }
    }
    Column(modifier = Modifier.fillMaxSize()) {
        SearchableHeader(
            title = strings["proxies.title"],
            searching = search,
            onSearchingChange = { search = it },
            query = query,
            onQueryChange = { query = it },
            actions = {
                IconButton(enabled = availableGroups.isNotEmpty(), onClick = { locate = true }) { Icon(Icons.Rounded.Adjust, strings["proxies.locate"]) }
                IconButton(onClick = { showSettings = true }) { Icon(Icons.Rounded.Tune, strings["settings.title"]) }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, strings["tools.more"], tint = MaterialTheme.colorScheme.primary) }
                    AppMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        AppMenuItem(strings["settings.providers"], Icons.Rounded.Poll) { menu = false; onProviders() }
                        AppMenuItem(strings["common.refresh"], Icons.Rounded.Refresh) {
                            menu = false
                            scope.launch {
                                refresh()
                                repository.postMessage(strings["proxies.refreshed"])
                            }
                        }
                        AppMenuItem(strings["proxies.clearDelays"], Icons.Rounded.ClearAll) {
                            menu = false
                            CoreEvents.clearDelays()
                            groups = groups.map { group ->
                                group.copy(options = group.options.map { it.copy(delay = null) })
                            }
                        }
                    }
                }
            },
        )

        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        val visible = remember(availableGroups, query, sort, delays, historyCleared) {
            availableGroups.map { group ->
                val nodes = group.options.filter { PinyinSearch.matches(it.name, query) || PinyinSearch.matches(it.type, query) }
                group.copy(options = when (sort) {
                    "name" -> nodes.sortedBy { it.name.lowercase() }
                    "delay" -> nodes.sortedBy {
                        val delay = if (delays.containsKey(it.name)) delays[it.name] else if (historyCleared) null else it.delay
                        delay?.takeIf { ms -> ms > 0 } ?: Int.MAX_VALUE
                    }
                    else -> nodes
                })
            }
        }
        if (availableGroups.isEmpty() && !loading) {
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
        } else if (visible.isNotEmpty()) Box(Modifier.fillMaxSize()) {
            val minWidth = when (settings.proxyLayout) {
                "tight" -> 116.dp
                "loose" -> 244.dp
                else -> 152.dp
            }
            // In single-line mode the latency badge shares space with the name and star.
            val cellWidth = if (settings.proxySize == "min") maxOf(minWidth, 164.dp) else minWidth
            val columns = GridCells.Adaptive(cellWidth * LocalDensity.current.fontScale.coerceAtLeast(1f))
            val currentIndex = visible.indexOfFirst { it.name == active }.coerceAtLeast(0)
            val current = visible[currentIndex]
            @Composable fun grid(rows: List<ProxyGroupUi>, focused: Boolean) {
                val state = rememberLazyGridState()
                fun open(g: ProxyGroupUi) = tabbed || query.isNotBlank() || expanded[g.name] == true
                LaunchedEffect(locate, focused, current.name, query) {
                    if (!focused) return@LaunchedEffect
                    if (!locate) { if (query.isNotBlank()) state.scrollToItem(0); return@LaunchedEffect }
                    expanded[current.name] = true
                    val offset = rows.takeWhile { it.name != current.name }.sumOf { 1 + if (open(it)) it.options.size else 0 }
                    val index = current.options.indexOfFirst { it.name == current.now }
                    androidx.compose.runtime.withFrameNanos { }
                    state.animateScrollToItem(offset + 1 + index)
                    if (index < 0) repository.postMessage(strings["common.noneFound"])
                    locate = false
                }
                LazyVerticalGrid(columns, state = state, modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(12.dp, 4.dp, 12.dp, 90.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (g in rows) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Row(
                                Modifier.fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(
                                        if (g.name == active) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                                        else Color.Transparent,
                                    )
                                    .clickable(enabled = !tabbed && query.isBlank()) {
                                        active = g.name; expanded[g.name] = !open(g)
                                    }
                                    .padding(horizontal = 6.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                val groupIcon = groupIcon(g)
                                if (!tabbed && settings.proxyIcons != "none" && groupIcon != null) Icon(groupIcon, g.name, Modifier.padding(end = 8.dp).size(20.dp), tint = MaterialTheme.colorScheme.primary)
                                Column(Modifier.weight(1f)) {
                                    if ((!tabbed && (settings.proxyIcons != "icon" || groupIcon == null)) || (tabbed && settings.proxyIcons == "icon" && groupIcon != null)) Text(g.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        text = "${g.type} (${g.options.size}) · ${g.now}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (!tabbed) {
                                    IconButton(enabled = testing[g.name] != true, onClick = { testGroup(g) }) { Icon(Icons.Rounded.Speed, strings["proxies.testGroup"]) }
                                    Icon(if (open(g)) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                        if (open(g)) items(g.options) { node ->
                            val nodeDelay = if (delays.containsKey(node.name)) delays[node.name] else if (historyCleared) null else node.delay
                            ProxyTile(node, node.name == g.now, nodeDelay, settings.proxySize,
                                { select(g, node) }, { scope.launch { measureDelay(node.name, settings.testUrl) } },
                                favorite = !node.isGroup && "${g.name}::${node.name}" in settings.favoriteNodes,
                                onFavorite = {
                                    val key = "${g.name}::${node.name}"
                                    repository.updateSettings { current ->
                                        current.copy(favoriteNodes = if (key in current.favoriteNodes) current.favoriteNodes - key else current.favoriteNodes + key)
                                    }
                                })
                        }
                    }
                }
            }
            if (!tabbed) grid(visible, true) else Column {
                val pager = rememberPagerState(initialPage = currentIndex) { visible.size }
                val tabs = rememberLazyListState()
                LaunchedEffect(pager.currentPage, visible.size) {
                    val index = pager.currentPage.coerceIn(visible.indices)
                    active = visible[index].name
                    tabs.animateScrollToItem(index)
                }
                LazyRow(state = tabs, contentPadding = PaddingValues(horizontal = 12.dp)) {
                    itemsIndexed(visible, key = { _, g -> g.name }) { index, g ->
                        val selected = current.name == g.name
                        val groupIcon = groupIcon(g)
                        val iconOnly = settings.proxyIcons == "icon" && groupIcon != null
                        Column(Modifier.width(if (iconOnly) 68.dp else 140.dp)) {
                            Tab(selected = selected, onClick = { scope.launch { pager.animateScrollToPage(index) } }, content = {
                                Row(Modifier.heightIn(min = 48.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    if (settings.proxyIcons != "none" && groupIcon != null) Icon(groupIcon, if (iconOnly) g.name else null, Modifier.size(20.dp))
                                    if (!iconOnly) Text(g.name, Modifier.padding(start = if (groupIcon != null && settings.proxyIcons != "none") 4.dp else 0.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            })
                            HorizontalDivider(color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant, thickness = 2.dp)
                        }
                    }
                }
                if (current.options.isEmpty()) Text(strings["common.noneFound"], Modifier.padding(16.dp))
                HorizontalPager(state = pager, modifier = Modifier.weight(1f)) { page -> grid(listOf(visible[page]), page == currentIndex) }
            }
            if (tabbed && current.options.isNotEmpty()) FloatingActionButton(onClick = { testGroup(current) }, modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp)) {
                if (testing[current.name] == true) CircularProgressIndicator(Modifier.size(22.dp)) else Icon(Icons.Rounded.Speed, strings["proxies.testGroup"])
            }
        }
    }
}

private fun groupIcon(group: ProxyGroupUi) = when (group.type.lowercase()) {
    "urltest", "url-test" -> Icons.Rounded.Speed
    "fallback" -> Icons.Rounded.SwapHoriz
    "loadbalance" -> Icons.Rounded.CallSplit
    else -> null
}

private val ProxyStarColor = Color(0xFFF59E0B)

@Composable
private fun ProxyTile(node: ProxyNodeUi, selected: Boolean, ms: Int?, size: String, select: () -> Unit, test: () -> Unit, favorite: Boolean, onFavorite: () -> Unit) {
    val s = LocalStrings.current
    val colors = MaterialTheme.colorScheme
    val delayLabel = when { ms == null -> s["proxies.delay"]; ms <= 0 -> s["proxies.timeout"]; else -> "$ms ms" }
    val delayTint = delayColor(ms)
    AppCard(
        onClick = select,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        containerColor = if (selected) colors.primaryContainer else colors.surfaceContainerLow,
        borderColor = if (selected) colors.primary else colors.outlineVariant.copy(alpha = 0.65f),
        borderWidth = if (selected) 1.5.dp else 1.dp,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 10.dp, vertical = if (size == "expand") 5.dp else 2.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Row(Modifier.fillMaxWidth().heightIn(min = 28.dp), verticalAlignment = Alignment.CenterVertically) {
                if (selected) Icon(Icons.Rounded.Check, s["proxies.selected"], Modifier.size(15.dp), tint = colors.primary)
                Text(
                    text = node.name,
                    modifier = Modifier.weight(1f).padding(start = if (selected) 3.dp else 0.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (selected) colors.onPrimaryContainer else colors.onSurface,
                    maxLines = if (size == "expand") 2 else 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!node.isGroup) Box(
                    modifier = Modifier.size(28.dp).clip(CircleShape).clickable(onClick = onFavorite),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (favorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                        contentDescription = s["proxies.favorite"],
                        modifier = Modifier.size(17.dp),
                        tint = if (favorite) ProxyStarColor else colors.onSurfaceVariant,
                    )
                }
                if (size == "min") Box(
                    modifier = Modifier.heightIn(min = 28.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = test).padding(horizontal = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (ms == null) Icon(Icons.Rounded.Bolt, s["proxies.delay"], Modifier.size(18.dp), tint = delayTint)
                    else Text(delayLabel, style = MaterialTheme.typography.labelSmall, color = delayTint, maxLines = 1)
                }
            }
            if (size != "min") Row(Modifier.fillMaxWidth().heightIn(min = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                if (size == "expand") Text(node.type, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                else Spacer(Modifier.weight(1f))
                Box(
                    modifier = Modifier
                        .heightIn(min = 20.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(onClick = test)
                        .padding(horizontal = if (ms == null) 4.dp else 5.dp, vertical = if (ms == null) 0.dp else 1.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (ms == null) {
                        Icon(Icons.Rounded.Bolt, s["proxies.delay"], Modifier.size(18.dp), tint = delayTint)
                    } else {
                        Text(delayLabel, color = delayTint, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
internal fun ProxyGroupCard(
    group: ProxyGroupUi,
    delays: Map<String, Int>,
    isTesting: Boolean,
    onSelect: (ProxyNodeUi) -> Unit,
    onTest: () -> Unit,
) {
    val strings = LocalStrings.current
    var expanded by remember(group.name) { mutableStateOf(true) }

    AppCard(modifier = Modifier.fillMaxWidth()) {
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
                    val delayValue = if (delays.containsKey(node.name)) delays[node.name] else node.delay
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
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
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
                            val text = if (delayValue <= 0) strings["proxies.timeout"] else "$delayValue ms"
                            val color = delayColor(delayValue)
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

internal suspend fun loadProxyGroups(): List<ProxyGroupUi> = withContext(Dispatchers.IO) {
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

/**
 * Applies FlClash's proxy selection semantics for both the proxies page and
 * dashboard favorites: only Selector and URLTest/Fallback groups are
 * selectable, and clicking the active node of a computed group clears the
 * manual override ("") so auto selection resumes. Successful switches
 * persist the selection and clean up live connections per app settings.
 */
internal suspend fun selectProxyNode(
    group: ProxyGroupUi,
    node: ProxyNodeUi,
    strings: Strings,
): Boolean {
    val type = group.type.lowercase()
    val computed = type == "urltest" || type == "url-test" || type == "fallback"
    val selector = type == "selector" || type == "select"
    if (!selector && !computed) {
        AppGraph.repository.postMessage(strings["proxies.notSelected"])
        return false
    }
    val target = if (computed && node.name == group.now) "" else node.name
    val error = changeProxyNode(group.name, target)
    if (!error.isNullOrBlank()) {
        AppGraph.repository.postMessage(strings.format("proxies.changeFailed", error))
        return false
    }
    AppGraph.repository.saveProxySelection(group.name, target)
    AppGraph.controller.cleanupConnections()
    return true
}

internal suspend fun changeProxyNode(groupName: String, nodeName: String): String? = withContext(Dispatchers.IO) {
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

internal suspend fun measureDelay(nodeName: String, testUrl: String): Int = withContext(Dispatchers.IO) {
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
