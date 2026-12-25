package com.lclash.app.ui.screens

import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Rule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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

@Composable
fun ProfilesScreen(
    onOpenScripts: () -> Unit,
    onOpenRules: () -> Unit,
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
    var addMenu by remember { mutableStateOf(false) }
    var moreMenu by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    var editingProfile by remember { mutableStateOf<Profile?>(null) }
    var deletingProfile by remember { mutableStateOf<Profile?>(null) }
    var scriptProfile by remember { mutableStateOf<Profile?>(null) }
    var qrProfile by remember { mutableStateOf<Profile?>(null) }
    var updatingId by remember { mutableStateOf<Long?>(null) }

    fun reloadCoreIfNeeded() {
        scope.launch { controller.reloadConfig() }
    }

    fun importLinkOrYaml(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) {
            repository.postMessage(strings["profiles.contentRequired"])
            return
        }
        scope.launch {
            if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
                val host = runCatching { Uri.parse(trimmed).host }.getOrNull().orEmpty()
                repository.importProfileFromUrl(host.ifBlank { "订阅" }, trimmed)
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

    Column(modifier = Modifier.fillMaxSize()) {
        ScreenHeader(
            title = strings["profiles.title"],
            actions = {
                IconButton(onClick = {
                    val index = profiles.indexOfFirst { it.id == activeId }
                    if (index >= 0) scope.launch { listState.animateScrollToItem(index) }
                }) { Icon(Icons.Rounded.MyLocation, strings["profiles.locate"]) }
                IconButton(onClick = { addMenu = true }) {
                    Icon(Icons.Rounded.Add, contentDescription = strings["profiles.add"])
                }
                Box {
                    IconButton(onClick = { moreMenu = true }) { Icon(Icons.Rounded.MoreVert, strings["tools.more"]) }
                    DropdownMenu(moreMenu, { moreMenu = false }) {
                        DropdownMenuItem(text = { Text(strings["profiles.menu.scripts"]) }, onClick = { moreMenu = false; onOpenScripts() })
                        DropdownMenuItem(text = { Text(strings["profiles.menu.rules"]) }, onClick = { moreMenu = false; onOpenRules() })
                    }
                }
            },
        )

        if (addMenu) AlertDialog(onDismissRequest = { addMenu = false }, title = { Text(strings["profiles.add"]) },
            confirmButton = { TextButton(onClick = { addMenu = false }) { Text(strings["common.cancel"]) } }, text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
            TextButton(onClick = { addMenu = false; showAddDialog = true }) { Text("URL / YAML") }
            TextButton(
                onClick = {
                    addMenu = false
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    val text = clipboard?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
                    if (text.isNullOrBlank()) {
                        repository.postMessage(strings["profiles.contentRequired"])
                    } else {
                        importLinkOrYaml(text)
                    }
                },
            ) { Text(strings["profiles.fromClipboard"]) }
            TextButton(onClick = { addMenu = false; fileLauncher.launch(arrayOf("*/*")) }) { Text(strings["profiles.fromFile"]) }
            TextButton(onClick = { addMenu = false; qrLauncher.launch(arrayOf("image/*")) }) { Text(strings["profiles.scanQr"]) }
            }
        })

        if (profiles.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = strings["profiles.noProfiles"],
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(profiles, key = { it.id }) { profile ->
                    val isActive = profile.id == activeId
                    ProfileCard(
                        profile = profile,
                        isActive = isActive,
                        isUpdating = updatingId == profile.id,
                        scriptLabel = scripts.firstOrNull { it.id == profile.scriptId }?.label,
                        onActivate = {
                            if (!isActive) {
                                scope.launch {
                                    repository.setActiveProfile(profile.id)
                                    reloadCoreIfNeeded()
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
                        onScript = { scriptProfile = profile },
                        onQr = { qrProfile = profile },
                    )
                }
            }
        }
    }

    if (showAddDialog) {
        AddProfileDialog(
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
) {
    val strings = LocalStrings.current
    val info = profile.subscription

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
                if (isActive) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.primary,
                    ) {
                        Text(
                            text = strings["profiles.inUse"],
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
            }

            val source = if (profile.url.isNotBlank()) {
                runCatching { Uri.parse(profile.url).host }.getOrNull() ?: profile.url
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

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (profile.url.isNotBlank()) {
                    OutlinedButton(onClick = onUpdate, enabled = !isUpdating) {
                        if (isUpdating) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text(strings["profiles.updating"])
                        } else {
                            Text(strings["profiles.update"])
                        }
                    }
                    Spacer(Modifier.width(4.dp))
                    TextButton(onClick = onQr) {
                        Icon(Icons.Rounded.QrCode2, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onScript) {
                    Icon(Icons.Rounded.Code, contentDescription = strings["profiles.assignScript"])
                }
                IconButton(onClick = onEdit) {
                    Icon(Icons.Rounded.Edit, contentDescription = strings["common.edit"])
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Rounded.Delete, contentDescription = strings["common.delete"])
                }
            }
        }
    }
}

@Composable
private fun AddProfileDialog(
    onDismiss: () -> Unit,
    onImported: () -> Unit,
) {
    val strings = LocalStrings.current
    val repository = AppGraph.repository
    val scope = rememberCoroutineScope()

    var urlMode by remember { mutableStateOf(true) }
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
                repository.importProfileFromUrl(name.ifBlank { "订阅" }, url.trim())
            } else {
                repository.importProfileFromText(name, content)
            }
            importing = false
            result.onSuccess { onImported() }
                .onFailure { repository.postMessage(strings.format("profiles.importFailed", it.message ?: "error")) }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!importing) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.padding(horizontal = 16.dp),
        title = { Text(strings["profiles.add"]) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = urlMode,
                        onClick = { urlMode = true },
                        label = { Text(strings["profiles.addUrl"]) },
                    )
                    FilterChip(
                        selected = !urlMode,
                        onClick = { urlMode = false },
                        label = { Text(strings["profiles.addLocal"]) },
                    )
                }
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text(strings["profiles.label"]) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (urlMode) {
                    OutlinedTextField(
                        value = url,
                        onValueChange = { url = it },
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
    var intervalHours by remember {
        mutableStateOf(
            if (profile.autoUpdateDurationMillis > 0) {
                (profile.autoUpdateDurationMillis / 3_600_000L).toString()
            } else {
                "24"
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
                        value = intervalHours,
                        onValueChange = { input -> intervalHours = input.filter { it.isDigit() }.take(4) },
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
                    val hours = intervalHours.toLongOrNull()?.coerceIn(1L, 24L * 30L) ?: 24L
                    saving = true
                    scope.launch {
                        repository.updateProfileDetails(
                            profile.copy(
                                label = newLabel,
                                url = url.trim(),
                                autoUpdate = autoUpdate,
                                autoUpdateDurationMillis = hours * 3_600_000L,
                            ),
                        )
                        saving = false
                        onSaved()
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
