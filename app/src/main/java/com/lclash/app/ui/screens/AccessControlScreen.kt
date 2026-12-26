@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.lclash.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Adjust
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Sort
import androidx.compose.material.icons.rounded.SortByAlpha
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Timeline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lclash.app.AppGraph
import com.lclash.app.data.AppSettings
import com.lclash.app.ui.LocalStrings
import com.lclash.app.ui.components.ScreenHeader
import com.lclash.service.AccessControlMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.roundToInt

private const val ACCESS_SORT_NONE = "none"
private const val ACCESS_SORT_NAME = "name"
private const val ACCESS_SORT_TIME = "time"

private data class InstalledApp(
    val packageName: String,
    val label: String,
    val icon: ImageBitmap?,
    val system: Boolean,
    val internet: Boolean,
    val lastUpdateTime: Long,
    /** Lowercase ASCII pinyin used for search/sort; empty when unavailable. */
    val pinyin: String,
)

private data class AccessDraft(
    val enable: Boolean,
    val mode: AccessControlMode,
    val acceptList: List<String>,
    val rejectList: List<String>,
    val sort: String,
    val isFilterSystemApp: Boolean,
    val isFilterNonInternetApp: Boolean,
) {
    val currentList: List<String>
        get() = if (mode == AccessControlMode.ACCEPT_SELECTED) acceptList else rejectList

    fun withList(list: List<String>): AccessDraft =
        if (mode == AccessControlMode.ACCEPT_SELECTED) copy(acceptList = list) else copy(rejectList = list)
}

private fun AppSettings.toAccessDraft(): AccessDraft = AccessDraft(
    enable = accessControlEnable,
    mode = AccessControlMode.fromWire(accessControlMode),
    acceptList = acceptList,
    rejectList = rejectList,
    sort = accessControlSort.takeIf { it == ACCESS_SORT_NONE || it == ACCESS_SORT_NAME || it == ACCESS_SORT_TIME }
        ?: ACCESS_SORT_NONE,
    isFilterSystemApp = accessControlFilterSystem,
    isFilterNonInternetApp = accessControlFilterNonInternet,
)

/**
 * Mirrors FlClash's `_getRealAccessControlProps`: keeps only apps visible under
 * the current source filters and stores the active list in a stable sorted order.
 */
private fun AccessDraft.realized(apps: List<InstalledApp>): AccessDraft {
    if (apps.isEmpty()) return this
    val visibleNames = apps.asSequence()
        .filter { (!isFilterSystemApp || !it.system) && (!isFilterNonInternetApp || it.internet) }
        .map { it.packageName }
        .toSet()
    return withList(currentList.filter { it in visibleNames }.distinct().sorted())
}

private fun buildPinyin(label: String): String {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return ""
    return runCatching {
        val transliterator = android.icu.text.Transliterator.getInstance("Han-Latin; Latin-ASCII")
        transliterator.transliterate(label)
            .lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9]+"), "")
    }.getOrDefault("")
}

private fun compareAppNames(a: InstalledApp, b: InstalledApp): Int {
    val left = a.pinyin.ifEmpty { a.label.lowercase(Locale.ROOT) }
    val right = b.pinyin.ifEmpty { b.label.lowercase(Locale.ROOT) }
    val byName = left.compareTo(right)
    return if (byName != 0) byName else a.packageName.compareTo(b.packageName)
}

private fun matchesQuery(app: InstalledApp, query: String, compactQuery: String): Boolean {
    if (query.isEmpty()) return true
    if (app.label.lowercase(Locale.ROOT).contains(query)) return true
    if (app.packageName.lowercase(Locale.ROOT).contains(query)) return true
    return app.pinyin.isNotEmpty() && compactQuery.isNotEmpty() && app.pinyin.contains(compactQuery)
}

private val CHINA_PACKAGE_PREFIXES = listOf(
    "com.tencent", "com.alibaba", "com.taobao", "com.tmall", "com.jd.", "com.jingdong",
    "com.baidu", "com.sina", "com.weibo", "com.zhihu", "com.bilibili", "com.netease",
    "com.xiaomi", "com.miui.", "com.huawei", "com.hihonor", "com.oppo", "com.coloros",
    "com.vivo", "com.bbk.", "com.meizu", "com.unionpay", "com.eg.android.AlipayGphone",
    "com.antgroup", "com.ss.android", "com.bytedance", "com.smile.gifmaker", "com.kuaishou",
    "com.dianping", "com.meituan", "com.sankuai", "com.ctrip", "com.elong",
    "com.qiyi", "com.youku", "com.sohu", "com.ifeng", "com.icbc", "com.cmb.",
    "com.chinamworld", "com.bankcomm", "com.pingan", "com.xingin", "com.pinduoduo",
    "com.achievo.vipshop", "com.cainiao", "com.taobao.idlefish", "com.evernote",
)

private fun isChinaApp(app: InstalledApp): Boolean {
    val pkg = app.packageName
    if (CHINA_PACKAGE_PREFIXES.any { pkg.startsWith(it) }) return true
    return app.label.any { ch -> ch.code in 0x4E00..0x9FFF }
}

@Composable
fun AccessControlScreen(onBack: () -> Unit) {
    val strings = LocalStrings.current
    val context = LocalContext.current
    val repository = AppGraph.repository
    val settings by repository.settings.collectAsStateWithLifecycle()

    var apps by remember { mutableStateOf<List<InstalledApp>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var actionMenu by remember { mutableStateOf(false) }
    var showPanel by remember { mutableStateOf(false) }
    var showLeaveConfirm by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf(settings.toAccessDraft()) }
    var pinnedList by remember { mutableStateOf<Set<String>?>(draft.currentList.toSet()) }

    LaunchedEffect(Unit) {
        apps = withContext(Dispatchers.IO) {
            loadInstalledApps(context, context.packageName)
        }
        loading = false
    }

    val savedRealized = remember(
        apps,
        settings.accessControlEnable,
        settings.accessControlMode,
        settings.acceptList,
        settings.rejectList,
        settings.accessControlSort,
        settings.accessControlFilterSystem,
        settings.accessControlFilterNonInternet,
    ) {
        settings.toAccessDraft().realized(apps)
    }
    val draftRealized = remember(draft, apps) { draft.realized(apps) }
    val dirty = draftRealized != savedRealized

    val normalizedQuery = query.trim().lowercase(Locale.ROOT)
    val compactQuery = normalizedQuery.filter { it.isLetterOrDigit() }
    val baseView = remember(apps, draft.sort, draft.isFilterSystemApp, draft.isFilterNonInternetApp, pinnedList) {
        val pinned = pinnedList
        apps.asSequence()
            .filter { (!draft.isFilterSystemApp || !it.system) && (!draft.isFilterNonInternetApp || it.internet) }
            .sortedWith { a, b ->
                val pinA = pinned?.contains(a.packageName) == true
                val pinB = pinned?.contains(b.packageName) == true
                if (pinA != pinB) {
                    if (pinA) -1 else 1
                } else {
                    when (draft.sort) {
                        ACCESS_SORT_NAME -> compareAppNames(a, b)
                        ACCESS_SORT_TIME -> b.lastUpdateTime.compareTo(a.lastUpdateTime)
                        else -> 0
                    }
                }
            }
            .toList()
    }
    val viewApps = remember(baseView, normalizedQuery, compactQuery) {
        if (normalizedQuery.isEmpty()) baseView else baseView.filter { matchesQuery(it, normalizedQuery, compactQuery) }
    }

    val selectedSet = draft.currentList.toSet()
    val viewNames = viewApps.map { it.packageName }
    val visibleSelectedCount = viewApps.count { it.packageName in selectedSet }
    val allVisibleSelected = viewApps.isNotEmpty() && viewNames.all { it in selectedSet }

    fun saveDraft() {
        val real = draft.realized(apps)
        repository.updateSettings { current: AppSettings ->
            current.copy(
                accessControlEnable = real.enable,
                accessControlMode = real.mode.wireValue,
                acceptList = real.acceptList,
                rejectList = real.rejectList,
                accessControlSort = real.sort,
                accessControlFilterSystem = real.isFilterSystemApp,
                accessControlFilterNonInternet = real.isFilterNonInternetApp,
            )
        }
        draft = real
        pinnedList = real.currentList.toSet()
    }

    val requestBack: () -> Unit = {
        if (dirty) showLeaveConfirm = true else onBack()
    }
    BackHandler { requestBack() }

    fun toggle(packageName: String) {
        if (!draft.enable) return
        val newSet = selectedSet.toMutableSet()
        if (!newSet.add(packageName)) newSet.remove(packageName)
        draft = draft.withList(newSet.toList())
    }

    fun toggleSelectAll() {
        val newSet = selectedSet.toMutableSet()
        if (allVisibleSelected) newSet.removeAll(viewNames.toSet()) else newSet.addAll(viewNames)
        draft = draft.withList(newSet.toList())
    }

    fun changeMode(mode: AccessControlMode) {
        if (draft.mode == mode) return
        draft = draft.copy(mode = mode)
        pinnedList = draft.currentList.toSet()
    }

    fun exportToClipboard() {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val text = draft.currentList.joinToString("\n")
        clipboard?.setPrimaryClip(ClipData.newPlainText("access-control", text))
        repository.postMessage(strings["access.exported"])
    }

    fun importFromClipboard() {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val text = clipboard?.primaryClip?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
        if (text.isBlank()) {
            repository.postMessage(strings["profiles.contentRequired"])
            return
        }
        val list = text.lines().map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        draft = draft.withList(list)
        pinnedList = null
        repository.postMessage(strings["access.imported"])
    }

    fun intelligentSelect() {
        val packageNames = apps.map { it.packageName }
        val china = apps.filter { isChinaApp(it) }.map { it.packageName }.toSet()
        draft = draft.copy(
            acceptList = packageNames.filter { it !in china },
            rejectList = packageNames.filter { it in china },
        )
        pinnedList = null
    }

    fun description(): String =
        if (draft.mode == AccessControlMode.ACCEPT_SELECTED) strings["access.allowDesc"]
        else strings["access.notAllowDesc"]

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(
            title = strings["access.appTitle"],
            onBack = requestBack,
            actions = {
                if (dirty) {
                    TextButton(onClick = ::saveDraft) { Text(strings["common.save"]) }
                }
                IconButton(onClick = {
                    searching = !searching
                    if (!searching) {
                        query = ""
                        pinnedList = null
                    }
                }) {
                    Icon(
                        imageVector = if (searching) Icons.Rounded.Close else Icons.Rounded.Search,
                        contentDescription = strings["access.search"],
                    )
                }
                Box {
                    IconButton(onClick = { menu = true; actionMenu = false }) {
                        Icon(Icons.Rounded.MoreVert, strings["common.more"])
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false; actionMenu = false }) {
                        if (!actionMenu) {
                            DropdownMenuItem(
                                text = { Text(if (draft.enable) strings["access.turnOff"] else strings["access.turnOn"]) },
                                leadingIcon = { Icon(Icons.Rounded.SwapHoriz, null) },
                                onClick = {
                                    menu = false
                                    draft = draft.copy(enable = !draft.enable)
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(strings["access.settings"]) },
                                leadingIcon = { Icon(Icons.Rounded.Settings, null) },
                                onClick = {
                                    menu = false
                                    showPanel = true
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(strings["access.action"]) },
                                leadingIcon = { Icon(Icons.Rounded.Bolt, null) },
                                trailingIcon = { Icon(Icons.Rounded.ChevronRight, null) },
                                onClick = { actionMenu = true },
                            )
                        } else {
                            DropdownMenuItem(
                                text = { Text(strings["access.action"]) },
                                leadingIcon = { Icon(Icons.Rounded.ChevronLeft, null) },
                                onClick = { actionMenu = false },
                            )
                            DropdownMenuItem(
                                text = { Text(strings["access.intelligent"]) },
                                leadingIcon = { Icon(Icons.Rounded.AutoAwesome, null) },
                                onClick = {
                                    menu = false
                                    actionMenu = false
                                    intelligentSelect()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(strings["access.exportClipboard"]) },
                                leadingIcon = { Icon(Icons.Rounded.ContentCopy, null) },
                                onClick = {
                                    menu = false
                                    actionMenu = false
                                    exportToClipboard()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(strings["access.importClipboard"]) },
                                leadingIcon = { Icon(Icons.Rounded.ContentPaste, null) },
                                onClick = {
                                    menu = false
                                    actionMenu = false
                                    importFromClipboard()
                                },
                            )
                        }
                    }
                }
            },
        )

        if (searching) {
            OutlinedTextField(
                value = query,
                onValueChange = {
                    query = it
                    pinnedList = null
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                singleLine = true,
                shape = MaterialTheme.shapes.extraLarge,
                placeholder = { Text(strings["access.search"]) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = {
                            query = ""
                            pinnedList = null
                        }) {
                            Icon(Icons.Rounded.Close, strings["common.close"])
                        }
                    }
                },
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    // DisabledMask dims banner + list together, like FlClash.
                    .alpha(if (draft.enable) 1f else 0.45f),
            ) {
                Spacer(Modifier.height(6.dp))

                // Banner: mode description + selected count badge.
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = description(),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(8.dp))
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(strings["access.selected"], style = MaterialTheme.typography.labelLarge)
                                Spacer(Modifier.width(4.dp))
                                Text("$visibleSelectedCount", style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }

                Spacer(Modifier.height(4.dp))

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                ) {
                    when {
                        loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 3.dp)
                        }
                        viewApps.isEmpty() -> Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = strings[if (apps.isEmpty()) "access.noData" else "access.noApps"],
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        else -> LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(top = 4.dp, bottom = 104.dp),
                        ) {
                            items(viewApps, key = { it.packageName }) { app ->
                                PackageRow(
                                    app = app,
                                    checked = app.packageName in selectedSet,
                                    enabled = draft.enable,
                                    onToggle = { toggle(app.packageName) },
                                )
                            }
                        }
                    }
                }
            }
            if (!draft.enable && !loading) {
                // DisabledMask: swallow pointer events while access control is off.
                val blockerSource = remember { MutableInteractionSource() }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(
                            interactionSource = blockerSource,
                            indication = null,
                            onClick = {},
                        ),
                )
            }
            if (!loading) {
                ExtendedFloatingActionButton(
                    onClick = ::toggleSelectAll,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(16.dp),
                    icon = {
                        Icon(
                            imageVector = if (allVisibleSelected) Icons.Rounded.Clear else Icons.Rounded.SelectAll,
                            contentDescription = null,
                        )
                    },
                    text = {
                        Text(strings[if (allVisibleSelected) "access.cancelSelectAll" else "access.selectAll"])
                    },
                )
            }
        }
    }

    if (showPanel) {
        ModalBottomSheet(
            onDismissRequest = { showPanel = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            AccessControlPanel(
                draft = draft,
                onDraftChange = { draft = it },
                onModeChange = ::changeMode,
            )
        }
    }

    if (showLeaveConfirm) {
        AlertDialog(
            onDismissRequest = { showLeaveConfirm = false },
            title = { Text(strings["access.tip"]) },
            text = { Text(strings["access.saveChanges"]) },
            confirmButton = {
                TextButton(onClick = {
                    showLeaveConfirm = false
                    saveDraft()
                    onBack()
                }) { Text(strings["common.save"]) }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        showLeaveConfirm = false
                        onBack()
                    }) { Text(strings["access.discard"]) }
                    TextButton(onClick = { showLeaveConfirm = false }) { Text(strings["common.cancel"]) }
                }
            },
        )
    }
}

@Composable
private fun PackageRow(
    app: InstalledApp,
    checked: Boolean,
    enabled: Boolean,
    onToggle: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(72.dp)
            .clickable(enabled = enabled, onClick = onToggle)
            .padding(start = 16.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.size(48.dp), contentAlignment = Alignment.Center) {
            val icon = app.icon
            if (icon != null) {
                Image(
                    bitmap = icon,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit,
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.Android,
                    contentDescription = null,
                    modifier = Modifier.size(32.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = app.label,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = app.packageName,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Checkbox(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled,
        )
    }
}

@Composable
private fun AccessControlPanel(
    draft: AccessDraft,
    onDraftChange: (AccessDraft) -> Unit,
    onModeChange: (AccessControlMode) -> Unit,
) {
    val strings = LocalStrings.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 32.dp),
    ) {
        Text(
            text = strings["access.settingsTitle"],
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )

        AccessPanelSection(strings["access.mode"]) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AccessInfoCard(
                    icon = Icons.Rounded.Adjust,
                    label = strings["access.whitelist"],
                    selected = draft.mode == AccessControlMode.ACCEPT_SELECTED,
                    onClick = { onModeChange(AccessControlMode.ACCEPT_SELECTED) },
                )
                AccessInfoCard(
                    icon = Icons.Rounded.Block,
                    label = strings["access.blacklist"],
                    selected = draft.mode == AccessControlMode.REJECT_SELECTED,
                    onClick = { onModeChange(AccessControlMode.REJECT_SELECTED) },
                )
            }
        }

        AccessPanelSection(strings["access.sort"]) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AccessInfoCard(
                    icon = Icons.Rounded.Sort,
                    label = strings["access.sortDefault"],
                    selected = draft.sort == ACCESS_SORT_NONE,
                    onClick = { onDraftChange(draft.copy(sort = ACCESS_SORT_NONE)) },
                )
                AccessInfoCard(
                    icon = Icons.Rounded.SortByAlpha,
                    label = strings["access.sortName"],
                    selected = draft.sort == ACCESS_SORT_NAME,
                    onClick = { onDraftChange(draft.copy(sort = ACCESS_SORT_NAME)) },
                )
                AccessInfoCard(
                    icon = Icons.Rounded.Timeline,
                    label = strings["access.sortTime"],
                    selected = draft.sort == ACCESS_SORT_TIME,
                    onClick = { onDraftChange(draft.copy(sort = ACCESS_SORT_TIME)) },
                )
            }
        }

        AccessPanelSection(strings["access.source"]) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AccessTextCard(
                    label = strings["access.systemApp"],
                    selected = !draft.isFilterSystemApp,
                    onClick = { onDraftChange(draft.copy(isFilterSystemApp = !draft.isFilterSystemApp)) },
                )
                AccessTextCard(
                    label = strings["access.noNetworkApp"],
                    selected = !draft.isFilterNonInternetApp,
                    onClick = { onDraftChange(draft.copy(isFilterNonInternetApp = !draft.isFilterNonInternetApp)) },
                )
            }
        }
    }
}

@Composable
private fun AccessPanelSection(title: String, content: @Composable () -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().padding(top = 16.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
        content()
    }
}

@Composable
private fun AccessInfoCard(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    val background = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh
    val contentColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
    val borderColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
    Column(
        modifier = Modifier
            .width(132.dp)
            .clip(shape)
            .background(background)
            .border(BorderStroke(if (selected) 1.5.dp else 1.dp, borderColor), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
    ) {
        Icon(icon, contentDescription = null, tint = contentColor, modifier = Modifier.size(24.dp))
        Spacer(Modifier.height(10.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = contentColor,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun AccessTextCard(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    val background = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh
    val contentColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
    val borderColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
    Box(
        modifier = Modifier
            .clip(shape)
            .background(background)
            .border(BorderStroke(if (selected) 1.5.dp else 1.dp, borderColor), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = contentColor,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
        )
    }
}

private fun loadInstalledApps(
    context: Context,
    selfPackage: String,
): List<InstalledApp> {
    val pm = context.packageManager
    val density = context.resources.displayMetrics.density
    val iconSize = (48f * density).roundToInt().coerceAtLeast(1)
    val infos = runCatching {
        pm.getInstalledApplications(PackageManager.GET_META_DATA)
    }.getOrDefault(emptyList())
    return infos
        .asSequence()
        .filter { it.packageName != selfPackage }
        .distinctBy { it.packageName }
        .map { info ->
            val label = runCatching {
                pm.getApplicationLabel(info).toString()
            }.getOrDefault(info.packageName)
            val icon = runCatching {
                pm.getApplicationIcon(info).toBitmap(iconSize, iconSize).asImageBitmap()
            }.getOrNull()
            val system = (info.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0
            val internet = runCatching {
                pm.checkPermission(android.Manifest.permission.INTERNET, info.packageName) ==
                    PackageManager.PERMISSION_GRANTED
            }.getOrDefault(false)
            val lastUpdateTime = runCatching {
                pm.getPackageInfo(info.packageName, 0).lastUpdateTime
            }.getOrDefault(0L)
            InstalledApp(
                packageName = info.packageName,
                label = label,
                icon = icon,
                system = system,
                internet = internet,
                lastUpdateTime = lastUpdateTime,
                pinyin = buildPinyin(label),
            )
        }
        .toList()
}
