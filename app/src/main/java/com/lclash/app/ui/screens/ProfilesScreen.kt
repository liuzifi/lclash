package com.lclash.app.ui.screens

import android.content.ClipboardManager
import android.content.ClipData
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.LaunchedEffect
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lclash.app.AppGraph
import com.lclash.app.data.Profile
import com.lclash.app.data.ScriptItem
import com.lclash.app.ui.LocalStrings
import com.lclash.app.ui.components.ScreenHeader
import com.lclash.app.ui.components.formatBytes
import com.lclash.app.ui.components.formatDateTime
import com.lclash.app.util.QrUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfilesScreen(
    onOpenScripts: () -> Unit,
    openAdd: Boolean,
    onAddOpened: () -> Unit,
) {
    val strings = LocalStrings.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repository = AppGraph.repository
    val controller = AppGraph.controller

    val profiles by repository.profiles.collectAsStateWithLifecycle()
    val scripts by repository.scripts.collectAsStateWithLifecycle()
    val settings by repository.settings.collectAsStateWithLifecycle()
    val activeId = settings.activeProfileId

    var showAddDialog by remember { mutableStateOf(false) }
    var localEditor by remember { mutableStateOf(false) }
    var addMenu by remember { mutableStateOf(false) }
    val pager = rememberPagerState { 2 }
    LaunchedEffect(openAdd) {
        if (openAdd) { pager.scrollToPage(0); addMenu = true; onAddOpened() }
    }
    val nodesMode = pager.currentPage == 1
    var query by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var sorting by remember { mutableStateOf(false) }
    var managedSettings by remember { mutableStateOf(false) }
    var addNode by remember { mutableStateOf(false) }
    var targetId by rememberSaveable { mutableStateOf<Long?>(null) }
    var previewProfile by remember { mutableStateOf<Profile?>(null) }
    var fileProfile by remember { mutableStateOf<Profile?>(null) }
    var overwriteProfile by remember { mutableStateOf<Profile?>(null) }
    var exportId by rememberSaveable { mutableStateOf<Long?>(null) }
    var failures by remember { mutableStateOf(emptyList<String>()) }
    var updatingAll by remember { mutableStateOf(false) }
    val listState = rememberLazyGridState()
    val visible = profiles.filter { it.label.contains(query.trim(), true) }
    var locate by rememberSaveable { mutableStateOf(true) }
    LaunchedEffect(locate, activeId, profiles.size, query, nodesMode) {
        if (nodesMode) { searching = false; query = ""; return@LaunchedEffect }
        val index = profiles.indexOfFirst { it.id == activeId }
        if (locate && query.isEmpty() && index >= 0) {
            listState.animateScrollToItem(index)
            locate = false
        }
    }
    BackHandler(searching || nodesMode) {
        if (searching) { searching = false; query = "" } else scope.launch { pager.animateScrollToPage(0) }
    }
    val localProfiles = profiles.filter { !it.isRemote }
    val nodeTarget = localProfiles.firstOrNull { it.id == targetId }
        ?: localProfiles.firstOrNull { it.id == activeId } ?: localProfiles.firstOrNull()
    var editingProfile by remember { mutableStateOf<Profile?>(null) }
    var deletingProfile by remember { mutableStateOf<Profile?>(null) }
    var scriptProfile by remember { mutableStateOf<Profile?>(null) }
    var qrProfile by remember { mutableStateOf<Profile?>(null) }
    var updatingId by remember { mutableStateOf<Long?>(null) }

    fun reloadCoreIfNeeded() {
        scope.launch { controller.reloadConfig() }
    }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/yaml")) { uri ->
        val profile = profiles.firstOrNull { it.id == exportId }
        exportId = null
        if (uri != null && profile != null) scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val text = repository.profileContent(profile.id)
                    require(text.isNotBlank()) { strings["profiles.contentRequired"] }
                    context.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) }
                        ?: error("Cannot open output file")
                }
            }.onSuccess { repository.postMessage(strings["profiles.exported"]) }
                .onFailure { repository.postMessage(it.message ?: "error") }
        }
    }

    fun updateAll() {
        if (updatingAll || updatingId != null) return
        updatingAll = true
        scope.launch {
            var ok = 0
            val failed = mutableListOf<String>()
            var activeUpdated = false
            try {
                profiles.filter { it.isRemote }.forEach { profile ->
                    updatingId = profile.id
                    repository.updateProfile(profile.id).onSuccess {
                        ok++
                        if (profile.id == activeId) activeUpdated = true
                    }.onFailure { failed.add(profile.label) }
                }
                if (activeUpdated) controller.reloadConfig()
                failures = failed
                repository.postMessage(strings.format("profiles.updateSummary", ok, failed.size))
            } finally {
                updatingId = null
                updatingAll = false
            }
        }
    }

    fun importLinkOrYaml(text: String) {
        val source = text.trim()
        val trimmed = if (source.substringBefore("://").lowercase() in listOf("lclash", "clash", "clashmeta", "flclash")) {
            Uri.parse(source).getQueryParameter("url").orEmpty()
        } else source
        if (trimmed.isEmpty()) {
            repository.postMessage(strings["profiles.contentRequired"])
            return
        }
        scope.launch {
            if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
                repository.importProfileFromUrl(trimmed)
                    .onSuccess { reloadCoreIfNeeded() }
                    .onFailure { repository.postMessage(strings.format("profiles.importFailed", it.message ?: "error")) }
            } else {
                repository.importProfileFromText("剪贴板导入", trimmed)
                    .onSuccess { reloadCoreIfNeeded() }
                    .onFailure { repository.postMessage(strings.format("profiles.importFailed", it.message ?: "error")) }
            }
        }
    }

    val fileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                repository.importFromUri(uri)
                    .onSuccess {
                        repository.postMessage(it.message.ifBlank { strings["msg.imported"] })
                        reloadCoreIfNeeded()
                    }
                    .onFailure {
                        repository.postMessage(strings.format("profiles.importFailed", it.message ?: "error"))
                    }
            }
        }
    }

    val qrLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val text = withContext(Dispatchers.IO) { QrUtils.decodeImage(context, uri) }
                if (text.isNullOrBlank()) {
                    repository.postMessage(strings.format("profiles.importFailed", "QR"))
                } else {
                    importLinkOrYaml(text)
                }
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
    Column(modifier = Modifier.fillMaxSize()) {
        ScreenHeader(
            title = strings[if (nodesMode) "profiles.nodes" else "profiles.title"],
            actions = {
                if (!nodesMode) {
                    IconButton(onClick = { searching = !searching; query = "" }) {
                        Icon(Icons.Rounded.Search, strings["profiles.search"])
                    }
                    IconButton(onClick = {
                        query = ""
                        searching = false
                        locate = true
                    }) { Icon(Icons.Rounded.MyLocation, strings["profiles.locate"]) }
                }
                IconButton(onClick = { scope.launch { pager.animateScrollToPage(if (nodesMode) 0 else 1) } }) {
                    Icon(if (nodesMode) Icons.Rounded.Description else Icons.Rounded.Hive,
                        strings[if (nodesMode) "profiles.title" else "profiles.showNodes"])
                }
                if (nodesMode) {
                    IconButton(onClick = { addNode = true }) { Icon(Icons.Rounded.Add, strings["profiles.addNode"]) }
                    IconButton(onClick = { managedSettings = true }) { Icon(Icons.Rounded.Tune, strings["profiles.managed"]) }
                } else {
                    IconButton(onClick = ::updateAll, enabled = !updatingAll && updatingId == null) {
                        if (updatingAll) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        else Icon(Icons.Rounded.Sync, strings["profiles.updateAll"])
                    }
                    IconButton(onClick = { sorting = true }) {
                        Icon(Icons.Rounded.Sort, strings["profiles.sort"])
                    }
                }
            },
        )

        if (searching && !nodesMode) {
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                singleLine = true, shape = MaterialTheme.shapes.extraLarge,
                placeholder = { Text(strings["profiles.search"]) },
                trailingIcon = { IconButton(onClick = { query = ""; searching = false }) { Icon(Icons.Rounded.Close, strings["common.close"]) } })
        }

        if (addMenu) ModalBottomSheet(onDismissRequest = { addMenu = false }) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
                Text(strings["profiles.add"], Modifier.padding(16.dp), style = MaterialTheme.typography.titleLarge)
                val options = listOf("profiles.scanQr" to Icons.Rounded.QrCodeScanner, "profiles.fromFile" to Icons.Rounded.Folder,
                    "profiles.fromClipboard" to Icons.Rounded.ContentPaste, "profiles.addUrl" to Icons.Rounded.Link,
                    "profiles.addLocal" to Icons.Rounded.Code, "profiles.addNode" to Icons.Rounded.Hive)
                options.forEachIndexed { i, (label, icon) ->
                    val colors = MaterialTheme.colorScheme
                    ListItem(headlineContent = { Text(strings[label]) }, leadingContent = {
                        Surface(shape = RoundedCornerShape(14.dp), color = listOf(colors.primaryContainer, colors.secondaryContainer, colors.tertiaryContainer)[i % 3]) {
                            Icon(icon, null, Modifier.padding(11.dp).size(22.dp))
                        }
                    }, modifier = Modifier.clickable {
                        addMenu = false
                        when (label) {
                            "profiles.scanQr" -> qrLauncher.launch(arrayOf("image/*"))
                            "profiles.fromFile" -> fileLauncher.launch(arrayOf("*/*"))
                            "profiles.addNode" -> scope.launch { pager.animateScrollToPage(1); addNode = true }
                            "profiles.addUrl", "profiles.addLocal" -> { localEditor = label == "profiles.addLocal"; showAddDialog = true }
                            else -> {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    val text = clipboard?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
                    if (text.isNullOrBlank()) {
                        repository.postMessage(strings["profiles.contentRequired"])
                    } else {
                        importLinkOrYaml(text)
                    }
                            }
                        }
                    })
                }
            }
        }

        HorizontalPager(state = pager, modifier = Modifier.weight(1f).fillMaxWidth()) { page ->
        if (page == 1) {
            ProfileNodesBody(
                profile = nodeTarget, addNode = addNode,
                onAddConsumed = { addNode = false },
                onManage = { managedSettings = true },
                onSaved = { if (nodeTarget?.id == activeId) reloadCoreIfNeeded() },
            )
        } else if (visible.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = strings[if (query.isBlank()) "profiles.noProfiles" else "profiles.noMatch"],
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else BoxWithConstraints(Modifier.fillMaxSize()) {
            LazyVerticalGrid(
                columns = GridCells.Fixed((maxWidth.value / 280f).toInt().coerceAtLeast(1)),
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 100.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                items(visible, key = { it.id }) { profile ->
                    val isActive = profile.id == activeId
                    ProfileCard(
                        profile = profile,
                        isActive = isActive,
                        isUpdating = updatingId == profile.id,
                        scriptLabel = scripts.firstOrNull { it.id == profile.scriptId }?.label,
                        onActivate = {
                            if (!isActive) {
                                scope.launch {
                                    repository.setActiveProfile(profile.id).onSuccess {
                                        if (!controller.reloadConfig() && activeId > 0 && repository.settings.value.activeProfileId == profile.id) {
                                            repository.setActiveProfile(activeId)
                                            controller.reloadConfig()
                                        }
                                    }.onFailure { repository.postMessage(it.message ?: "error") }
                                }
                            }
                        },
                        onUpdate = {
                            if (updatingId == null) {
                                updatingId = profile.id
                                scope.launch {
                                    repository.updateProfile(profile.id)
                                        .onSuccess { if (isActive) reloadCoreIfNeeded() }
                                        .onFailure { repository.postMessage(it.message ?: "error") }
                                    updatingId = null
                                }
                            }
                        },
                        onEdit = { editingProfile = profile },
                        onDelete = { deletingProfile = profile },
                        onScript = { overwriteProfile = profile },
                        onQr = { qrProfile = profile },
                        onPreview = { previewProfile = profile },
                        onEditFile = { fileProfile = profile },
                        onCopyLink = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            clipboard.setPrimaryClip(ClipData.newPlainText("Subscription", profile.url))
                            repository.postMessage(strings["profiles.linkCopied"])
                        },
                        onExport = {
                            exportId = profile.id
                            exportLauncher.launch("${profile.label}.yaml")
                        },
                        onDuplicate = {
                            scope.launch {
                                runCatching {
                                    val content = withContext(Dispatchers.IO) { repository.profileContent(profile.id) }
                                    repository.importProfileFromText(strings.format("profiles.nameCopy", profile.label), content).getOrThrow()
                                }.onFailure { repository.postMessage(strings["profiles.invalid"]) }
                            }
                        },
                    )
                }
            }
        }
    }
    }
    ExtendedFloatingActionButton(
        onClick = { if (nodesMode) addNode = true else addMenu = true },
        modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
        icon = { Icon(Icons.Rounded.Add, null) },
        text = { Text(strings[if (nodesMode) "profiles.addNode" else "profiles.add"]) },
    )
    }

    if (failures.isNotEmpty()) AlertDialog(onDismissRequest = { failures = emptyList() },
        title = { Text(strings["profiles.failed"]) }, text = { Text(failures.joinToString("\n"), Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = { TextButton(onClick = { failures = emptyList() }) { Text(strings["common.close"]) } })

    if (sorting) ProfileSortDialog(profiles, onDismiss = { sorting = false }) { ids ->
        scope.launch {
            repository.reorderProfiles(ids).onSuccess { sorting = false }
                .onFailure { repository.postMessage(it.message ?: "error") }
        }
    }

    if (managedSettings) AlertDialog(
        onDismissRequest = { managedSettings = false },
        title = { Text(strings["profiles.managed"]) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(strings["profiles.nodeManagedHint"], style = MaterialTheme.typography.bodySmall)
                Text(strings["profiles.nodeTarget"], Modifier.padding(top = 16.dp))
                localProfiles.forEach { profile ->
                    Row(Modifier.fillMaxWidth().clickable { targetId = profile.id }.padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(profile.id == nodeTarget?.id, null)
                        Text(profile.label, Modifier.padding(start = 12.dp))
                    }
                }
                if (localProfiles.isEmpty()) Text(strings["profiles.localOnly"])
                TextButton(onClick = {
                    managedSettings = false
                    scope.launch {
                        val yaml = "proxies: []\nproxy-groups:\n  - {name: Managed, type: select, proxies: [DIRECT]}\nrules:\n  - MATCH,Managed\n"
                        repository.importProfileFromText(strings["profiles.nodes"], yaml)
                            .onSuccess { targetId = it.id; addNode = true }
                            .onFailure { repository.postMessage(strings["profiles.invalid"]) }
                    }
                }) { Text(strings["profiles.createLocal"]) }
            }
        },
        confirmButton = { TextButton(onClick = { managedSettings = false }) { Text(strings["common.ok"]) } },
    )

    previewProfile?.let { profile -> ProfileFileDialog(profile, false, { previewProfile = null }) {} }
    fileProfile?.let { profile -> ProfileFileDialog(profile, true, { fileProfile = null }) {
        fileProfile = null
        if (profile.id == activeId) reloadCoreIfNeeded()
    } }
    overwriteProfile?.let { profile -> ProfileOverwriteDialog(
        profile = profiles.firstOrNull { it.id == profile.id } ?: profile,
        scripts = scripts,
        onDismiss = { overwriteProfile = null },
        onPreview = { previewProfile = profile },
        onScript = { overwriteProfile = null; scriptProfile = profile },
        onSaved = { if (profile.id == activeId) reloadCoreIfNeeded() },
    ) }

    if (showAddDialog) {
        AddProfileDialog(
            urlMode = !localEditor,
            onDismiss = { showAddDialog = false },
            onImported = {
                showAddDialog = false
                reloadCoreIfNeeded()
            },
        )
    }

    editingProfile?.let { profile ->
        EditProfileDialog(
            profile = profile,
            onDismiss = { editingProfile = null },
            onSaved = {
                editingProfile = null
                reloadCoreIfNeeded()
            },
        )
    }

    deletingProfile?.let { profile ->
        AlertDialog(
            onDismissRequest = { deletingProfile = null },
            title = { Text(strings["profiles.deleteConfirm"]) },
            text = { Text(strings.format("profiles.deleteConfirmMessage", profile.label)) },
            confirmButton = {
                TextButton(onClick = {
                    deletingProfile = null
                    scope.launch {
                        repository.deleteProfile(profile.id)
                            .onSuccess { reloadCoreIfNeeded() }
                            .onFailure { repository.postMessage(it.message ?: "error") }
                    }
                }) {
                    Text(strings["common.delete"], color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingProfile = null }) { Text(strings["common.cancel"]) }
            },
        )
    }

    scriptProfile?.let { profile ->
        ScriptAssignDialog(
            profile = profile,
            scripts = scripts,
            onDismiss = { scriptProfile = null },
            onAssigned = {
                scriptProfile = null
                reloadCoreIfNeeded()
            },
            onOpenScripts = {
                scriptProfile = null
                onOpenScripts()
            },
        )
    }

    qrProfile?.let { profile ->
        QrCodeDialog(profile = profile, onDismiss = { qrProfile = null })
    }
}

@Composable
private fun ProfileCard(
    profile: Profile,
    isActive: Boolean,
    isUpdating: Boolean,
    scriptLabel: String?,
    onActivate: () -> Unit,
    onUpdate: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onScript: () -> Unit,
    onQr: () -> Unit,
    onPreview: () -> Unit,
    onEditFile: () -> Unit,
    onCopyLink: () -> Unit,
    onExport: () -> Unit,
    onDuplicate: () -> Unit,
) {
    val strings = LocalStrings.current
    val info = profile.subscription
    var menu by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }

    ElevatedCard(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !isActive, onClick = onActivate),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = if (isActive) MaterialTheme.colorScheme.primaryContainer
            else MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = profile.label,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (isUpdating) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                else Box {
                    IconButton(onClick = { more = false; menu = true }) { Icon(Icons.Rounded.MoreVert, strings["tools.more"]) }
                    DropdownMenu(menu, { menu = false }) {
                        fun close(action: () -> Unit) { menu = false; action() }
                        if (!more) {
                        DropdownMenuItem(text = { Text(strings["profiles.edit"]) }, leadingIcon = { Icon(Icons.Rounded.Edit, null) }, onClick = { close(onEdit) })
                        DropdownMenuItem(text = { Text(strings["profiles.editFile"]) }, leadingIcon = { Icon(Icons.Rounded.Description, null) }, onClick = { close(onEditFile) })
                        DropdownMenuItem(text = { Text(strings["profiles.preview"]) }, leadingIcon = { Icon(Icons.Rounded.Visibility, null) }, onClick = { close(onPreview) })
                        if (profile.isRemote) DropdownMenuItem(text = { Text(strings["profiles.update"]) }, leadingIcon = { Icon(Icons.Rounded.SyncAlt, null) }, onClick = { close(onUpdate) })
                        DropdownMenuItem(text = { Text(strings["tools.more"]) }, leadingIcon = { Icon(Icons.Rounded.MoreHoriz, null) }, trailingIcon = { Icon(Icons.Rounded.ChevronRight, null) }, onClick = { more = true })
                        DropdownMenuItem(text = { Text(strings["common.delete"], color = MaterialTheme.colorScheme.error) }, leadingIcon = { Icon(Icons.Rounded.Delete, null) }, onClick = { close(onDelete) })
                        } else {
                        DropdownMenuItem(text = { Text(profile.label, maxLines = 1) }, leadingIcon = { Icon(Icons.Rounded.ChevronLeft, null) }, onClick = { more = false })
                        DropdownMenuItem(text = { Text(strings["profiles.overwrite"]) }, leadingIcon = { Icon(Icons.Rounded.Tune, null) }, onClick = { close(onScript) })
                        if (profile.isRemote) {
                            DropdownMenuItem(text = { Text(strings["profiles.copyLink"]) }, leadingIcon = { Icon(Icons.Rounded.Link, null) }, onClick = { close(onCopyLink) })
                        }
                        DropdownMenuItem(text = { Text(strings["profiles.export"]) }, leadingIcon = { Icon(Icons.Rounded.FileDownload, null) }, onClick = { close(onExport) })
                        DropdownMenuItem(text = { Text(strings["profiles.duplicate"]) }, leadingIcon = { Icon(Icons.Rounded.ContentCopy, null) }, onClick = { close(onDuplicate) })
                        if (profile.isRemote) DropdownMenuItem(text = { Text("QR Code") }, leadingIcon = { Icon(Icons.Rounded.QrCode2, null) }, onClick = { close(onQr) })
                        }
                    }
                }
            }

            val source = if (profile.url.isNotBlank()) {
                runCatching { Uri.parse(profile.url).host }.getOrNull() ?: strings["profiles.title"]
            } else {
                strings["profiles.local"]
            }
            Text(
                text = source,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            val updatedAt = profile.lastUpdateDate?.let { formatDateTime(it) } ?: strings["profiles.neverUpdated"]
            Text(
                text = strings.format("profiles.updatedAt", updatedAt),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (profile.overwriteType == "script" && profile.scriptId != null) {
                Text(
                    text = "${strings["profiles.script"]}: ${scriptLabel ?: "#${profile.scriptId}"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (info != null && info.total > 0) {
                LinearProgressIndicator(progress = { (info.used.toFloat() / info.total).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp))
                Text(
                    text = strings.format("profiles.trafficUsed", formatBytes(info.used), formatBytes(info.total)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = if (info.expire > 0) {
                        strings.format("profiles.expireAt", formatDateTime(info.expireAtMillis))
                    } else {
                        strings["profiles.neverExpires"]
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

        }
    }
}

@Composable
private fun AddProfileDialog(
    urlMode: Boolean,
    onDismiss: () -> Unit,
    onImported: () -> Unit,
) {
    val strings = LocalStrings.current
    val repository = AppGraph.repository
    val scope = rememberCoroutineScope()

    var failed by remember { mutableStateOf(false) }
    var label by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var content by remember { mutableStateOf("") }
    var importing by remember { mutableStateOf(false) }

    fun submit() {
        if (importing) return
        val name = label.trim()
        if (urlMode) {
            if (url.isBlank()) {
                repository.postMessage(strings["profiles.urlRequired"])
                return
            }
        } else {
            if (content.isBlank()) {
                repository.postMessage(strings["profiles.contentRequired"])
                return
            }
            if (name.isBlank()) {
                repository.postMessage(strings["profiles.labelRequired"])
                return
            }
        }
        importing = true
        scope.launch {
            val result = if (urlMode) {
                repository.importProfileFromUrl(url.trim())
            } else {
                repository.importProfileFromText(name, content)
            }
            importing = false
            result.onSuccess { onImported() }
                .onFailure { failed = true }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!importing) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.padding(horizontal = 16.dp),
        icon = { Icon(if (urlMode) Icons.Rounded.Link else Icons.Rounded.Code, null) },
        title = { Text(strings[if (urlMode) "profiles.addUrl" else "profiles.addLocal"]) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (failed) Text(strings["profiles.invalid"], color = MaterialTheme.colorScheme.error)
                if (!urlMode) OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text(strings["profiles.label"]) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (urlMode) {
                    OutlinedTextField(
                        value = url,
                        onValueChange = { url = it; failed = false },
                        enabled = !importing,
                        label = { Text(strings["profiles.url"]) },
                        placeholder = { Text(strings["profiles.urlHint"]) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    OutlinedTextField(
                        value = content,
                        onValueChange = { content = it },
                        label = { Text(strings["profiles.content"]) },
                        placeholder = { Text(strings["profiles.contentHint"]) },
                        minLines = 8,
                        maxLines = 14,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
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
private fun EditProfileDialog(
    profile: Profile,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
) {
    val strings = LocalStrings.current
    val repository = AppGraph.repository
    val scope = rememberCoroutineScope()

    var label by remember { mutableStateOf(profile.label) }
    var url by remember { mutableStateOf(profile.url) }
    var autoUpdate by remember { mutableStateOf(profile.autoUpdate) }
    var intervalMinutes by remember {
        mutableStateOf(
            if (profile.autoUpdateDurationMillis > 0) {
                (profile.autoUpdateDurationMillis / 60_000L).toString()
            } else {
                "1440"
            },
        )
    }
    var saving by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text(strings["profiles.editTitle"]) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text(strings["profiles.label"]) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text(strings["profiles.url"]) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = strings["profiles.autoUpdate"],
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(checked = autoUpdate, onCheckedChange = { autoUpdate = it })
                }
                if (autoUpdate) {
                    OutlinedTextField(
                        value = intervalMinutes,
                        onValueChange = { input -> intervalMinutes = input.filter { it.isDigit() }.take(6) },
                        label = { Text(strings["profiles.autoUpdateInterval"]) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !saving,
                onClick = {
                    val newLabel = label.trim()
                    if (newLabel.isBlank()) {
                        repository.postMessage(strings["profiles.labelRequired"])
                        return@TextButton
                    }
                    val minutes = intervalMinutes.toLongOrNull()?.coerceAtLeast(1L) ?: 1440L
                    if (url.isNotBlank() && Uri.parse(url.trim()).scheme !in listOf("http", "https")) {
                        repository.postMessage(strings["profiles.urlRequired"]); return@TextButton
                    }
                    saving = true
                    scope.launch {
                        repository.updateProfileDetails(
                            profile.copy(
                                label = newLabel,
                                url = url.trim(),
                                autoUpdate = autoUpdate,
                                autoUpdateDurationMillis = minutes * 60_000L,
                            ),
                        ).onSuccess { onSaved() }.onFailure { repository.postMessage(it.message ?: "error") }
                        saving = false
                    }
                },
            ) { Text(strings["common.save"]) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !saving) { Text(strings["common.cancel"]) }
        },
    )
}

@Composable
private fun ScriptAssignDialog(
    profile: Profile,
    scripts: List<ScriptItem>,
    onDismiss: () -> Unit,
    onAssigned: () -> Unit,
    onOpenScripts: () -> Unit,
) {
    val strings = LocalStrings.current
    val repository = AppGraph.repository
    val scope = rememberCoroutineScope()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(strings["profiles.assignScript"]) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            scope.launch {
                                repository.assignScriptToProfile(profile.id, null)
                                onAssigned()
                            }
                        }
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = profile.scriptId == null, onClick = null)
                    Text(strings["profiles.scriptNone"])
                }
                scripts.forEach { script ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                scope.launch {
                                    repository.assignScriptToProfile(profile.id, script.id)
                                    onAssigned()
                                }
                            }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = profile.scriptId == script.id, onClick = null)
                        Text(script.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (scripts.isEmpty()) {
                    Text(
                        text = strings["scripts.empty"],
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(4.dp))
                TextButton(onClick = onOpenScripts) {
                    Text(strings["scripts.add"])
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(strings["common.close"]) }
        },
    )
}

@Composable
private fun QrCodeDialog(
    profile: Profile,
    onDismiss: () -> Unit,
) {
    val strings = LocalStrings.current
    val payload = remember(profile.id, profile.url) {
        if (profile.url.isNotBlank()) {
            "lclash://install-config?url=" + java.net.URLEncoder.encode(profile.url, "UTF-8")
        } else {
            profile.label
        }
    }
    val bitmap = remember(payload) { QrUtils.generate(payload, 640) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(profile.label) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = "QR",
                        modifier = Modifier.size(240.dp),
                    )
                }
                Text(
                    text = profile.url.ifBlank { profile.label },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = String.format(Locale.ROOT, "%s: %s", strings["profiles.url"], payload),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(strings["common.close"]) }
        },
    )
}
