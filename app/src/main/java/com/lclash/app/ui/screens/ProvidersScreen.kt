package com.lclash.app.ui.screens

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.DataUsage
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lclash.app.AppGraph
import com.lclash.app.data.ConfigPipeline
import com.lclash.app.data.Profile
import com.lclash.app.ui.theme.LocalAppFontScale
import com.lclash.app.ui.LocalStrings
import com.lclash.app.ui.Strings
import com.lclash.app.ui.components.AppCard
import com.lclash.app.ui.components.AppMenu
import com.lclash.app.ui.components.AppMenuItem
import com.lclash.app.ui.components.ScreenHeader
import com.lclash.app.ui.components.formatBytes
import com.lclash.app.ui.components.formatDateTime
import com.lclash.core.CoreBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.time.OffsetDateTime

private enum class ProviderKind(val yamlKey: String) {
    PROXY("proxy-providers"),
    RULE("rule-providers"),
}

private enum class ProviderFileState { NONE, MISSING, TEXT, BINARY }

private data class ProviderDefinition(
    val kind: ProviderKind,
    val name: String,
    val raw: Map<String, Any?>,
    val isOverride: Boolean,
)

private data class ExternalProviderUi(
    val name: String,
    val type: String,
    val vehicleType: String,
    val count: Int,
    val path: String,
    val resolvedPath: String?,
    val fileState: ProviderFileState,
    val updateAt: Long,
    val upload: Long = 0L,
    val download: Long = 0L,
    val total: Long = 0L,
    val expire: Long = 0L,
) {
    val used: Long get() = upload + download
    val kind: ProviderKind get() = if (type.equals("Proxy", ignoreCase = true)) ProviderKind.PROXY else ProviderKind.RULE
    val isHttp: Boolean get() = vehicleType.equals("HTTP", ignoreCase = true)
    val expireAtMillis: Long get() = if (expire > 0L) expire * 1000L else 0L
    val hasSubscriptionInfo: Boolean get() = upload > 0L || download > 0L || total > 0L || expire > 0L
}

private data class ProviderEntry(
    val kind: ProviderKind,
    val name: String,
    val definition: ProviderDefinition?,
    val runtime: ExternalProviderUi?,
) {
    val key: String get() = "${kind.yamlKey}:$name"
    val isOverride: Boolean get() = definition?.isOverride == true
    val httpSyncable: Boolean get() = runtime?.isHttp == true
    val contentFile: String?
        get() {
            val rt = runtime ?: return null
            if (rt.vehicleType.equals("Inline", ignoreCase = true)) return null
            if (rt.fileState != ProviderFileState.TEXT) return null
            return rt.resolvedPath
        }
    val uploadFile: String?
        get() {
            val rt = runtime ?: return null
            if (rt.vehicleType.equals("Inline", ignoreCase = true)) return null
            return rt.resolvedPath
        }
    val canEditContent: Boolean get() = contentFile != null
    val canUpload: Boolean get() = uploadFile != null
    val canEditDefinition: Boolean get() = definition != null
    val canDelete: Boolean get() = definition?.isOverride == true
}

private data class ProviderEditorTarget(
    val kind: ProviderKind? = null,
    val name: String? = null,
    val raw: Map<String, Any?> = emptyMap(),
    val isNew: Boolean = true,
    val isOverride: Boolean = false,
)

private data class ProviderLoadResult(
    val items: List<ExternalProviderUi>,
    val error: String?,
)

private data class DefinitionLoadResult(
    val items: List<ProviderDefinition>,
    val error: String?,
)

private val MANAGED_PROVIDER_KEYS = setOf(
    "type", "url", "path", "interval", "proxy", "filter", "exclude-filter",
    "behavior", "format", "payload",
)

@Composable
fun ProvidersScreen(onBack: () -> Unit) {
    val strings = LocalStrings.current
    val context = LocalContext.current
    val repository = AppGraph.repository
    val controller = AppGraph.controller
    val scope = rememberCoroutineScope()

    val profiles by repository.profiles.collectAsStateWithLifecycle()
    val settings by repository.settings.collectAsStateWithLifecycle()
    val activeProfile = profiles.firstOrNull { it.id == settings.activeProfileId } ?: profiles.firstOrNull()

    var definitions by remember { mutableStateOf<List<ProviderDefinition>>(emptyList()) }
    var runtimeItems by remember { mutableStateOf<List<ExternalProviderUi>>(emptyList()) }
    var defsError by remember { mutableStateOf<String?>(null) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    val working = remember { mutableStateMapOf<String, Boolean>() }
    var updatingAll by remember { mutableStateOf(false) }

    var editorTarget by remember { mutableStateOf<ProviderEditorTarget?>(null) }
    var editorSaving by remember { mutableStateOf(false) }
    var editorError by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<ProviderEntry?>(null) }
    var subscriptionTarget by remember { mutableStateOf<ProviderEntry?>(null) }
    var contentTarget by remember { mutableStateOf<ProviderEntry?>(null) }
    var uploadTarget by remember { mutableStateOf<ProviderEntry?>(null) }

    val entries = remember(definitions, runtimeItems) { mergeProviders(definitions, runtimeItems) }
    val httpEntries = remember(entries) { entries.filter { it.httpSyncable } }

    fun latestActiveProfile(): Profile? {
        val currentSettings = repository.settings.value
        val currentProfiles = repository.profiles.value
        return currentProfiles.firstOrNull { it.id == currentSettings.activeProfileId } ?: currentProfiles.firstOrNull()
    }

    suspend fun refresh() {
        loading = true
        val profile = latestActiveProfile()
        val runtimeResult = loadRuntimeProviders(context.filesDir.absolutePath)
        val definitionsResult = loadDefinitions(profile)
        runtimeItems = runtimeResult.items
        loadError = runtimeResult.error
        definitions = definitionsResult.items
        defsError = definitionsResult.error
        loading = false
    }

    LaunchedEffect(activeProfile?.id) {
        refresh()
    }

    fun updateOne(entry: ProviderEntry, onDone: (() -> Unit)? = null) {
        if (working[entry.key] == true || entry.runtime == null) {
            onDone?.invoke()
            return
        }
        working[entry.key] = true
        scope.launch {
            val error = updateProvider(entry.name)
            working.remove(entry.key)
            if (error.isNullOrBlank()) {
                repository.postMessage(strings.format("providers.updated", entry.name))
            } else {
                repository.postMessage(strings.format("providers.updateFailed", entry.name, error))
            }
            refresh()
            onDone?.invoke()
        }
    }

    fun updateAll() {
        if (updatingAll) return
        val targets = entries.filter { it.httpSyncable }
        if (targets.isEmpty()) return
        updatingAll = true
        scope.launch {
            targets.forEach { working[it.key] = true }
            var failed = 0
            var succeeded = 0
            targets.forEach { entry ->
                val error = updateProvider(entry.name)
                working.remove(entry.key)
                if (error.isNullOrBlank()) succeeded++ else failed++
            }
            refresh()
            updatingAll = false
            repository.postMessage(strings.format("providers.updateAllDone", succeeded, failed))
        }
    }

    fun submitDefinition(kind: ProviderKind, name: String, definition: Map<String, Any?>) {
        if (editorSaving) return
        val profile = latestActiveProfile()
        if (profile == null) {
            editorError = strings["providers.noProfile"]
            return
        }
        editorSaving = true
        editorError = null
        scope.launch {
            val result = repository.saveProviderDefinition(profile.id, kind.yamlKey, name, definition)
            val failure = result.exceptionOrNull()
            if (failure != null) {
                editorError = strings.format("providers.saveFailed", failure.message ?: failure.javaClass.simpleName)
                editorSaving = false
                return@launch
            }
            editorTarget = null
            repository.postMessage(strings.format("providers.saved", name))
            loading = true
            controller.reloadConfig()
            editorSaving = false
            refresh()
        }
    }

    fun deleteOverride(entry: ProviderEntry) {
        if (working[entry.key] == true) return
        val profile = latestActiveProfile()
        if (profile == null) {
            repository.postMessage(strings["providers.noProfile"])
            return
        }
        working[entry.key] = true
        scope.launch {
            val result = repository.saveProviderDefinition(profile.id, entry.kind.yamlKey, entry.name, null)
            val failure = result.exceptionOrNull()
            if (failure != null) {
                working.remove(entry.key)
                repository.postMessage(strings.format("providers.saveFailed", failure.message ?: failure.javaClass.simpleName))
                return@launch
            }
            repository.postMessage(strings.format("providers.deleted", entry.name))
            loading = true
            controller.reloadConfig()
            working.remove(entry.key)
            refresh()
        }
    }

    val uploadLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val target = uploadTarget
        uploadTarget = null
        if (uri == null || target == null) return@rememberLauncherForActivityResult
        val file = target.uploadFile?.let(::File)
        if (file == null) return@rememberLauncherForActivityResult
        if (working[target.key] == true) return@rememberLauncherForActivityResult
        working[target.key] = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: error(strings["providers.contentSaveFailed"].format("io"))
                    // Binary rule sets (.mrs) are applied by writing the file and reloading the config.
                    applyProviderContent(target.name, file, bytes, decodeUtf8Text(bytes))
                }.getOrElse { it.message ?: it.javaClass.simpleName }
            }
            working.remove(target.key)
            if (result == null) {
                repository.postMessage(strings.format("providers.contentSaved", target.name))
                refresh()
            } else {
                repository.postMessage(strings.format("providers.contentSaveFailed", result))
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        ScreenHeader(
            title = strings["providers.title"],
            subtitle = activeProfile?.let { strings.format("providers.appliesTo", it.label) }
                ?: strings["providers.noProfile"],
            onBack = onBack,
            actions = {
                if (loading) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                }
                if (httpEntries.size > 1) {
                    OutlinedButton(
                        enabled = !updatingAll && !loading,
                        onClick = { updateAll() },
                        contentPadding = PaddingValues(horizontal = 10.dp),
                    ) {
                        Text(strings["providers.updateAll"])
                    }
                    Spacer(Modifier.width(4.dp))
                }
                IconButton(
                    enabled = activeProfile != null && !loading,
                    onClick = {
                        editorError = null
                        editorTarget = ProviderEditorTarget()
                    },
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = strings["providers.add"])
                }
                IconButton(enabled = !loading, onClick = { scope.launch { refresh() } }) {
                    Icon(Icons.Rounded.Refresh, contentDescription = strings["common.refresh"])
                }
            },
        )
        Text(
            text = strings["providers.hint"],
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
        )

        when {
            entries.isEmpty() && !loading -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        modifier = Modifier.padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CloudDownload,
                            contentDescription = null,
                            modifier = Modifier.size(44.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = strings["providers.empty"],
                            style = MaterialTheme.typography.titleMedium,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            text = strings["providers.emptyHint"],
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                        if (activeProfile == null) {
                            Text(
                                text = strings["providers.noProfile"],
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                        }
                        val message = loadError?.takeIf { it.isNotBlank() }
                        if (message != null) {
                            Text(
                                text = strings.format("providers.coreNotReady", message),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                        }
                        val defMessage = defsError?.takeIf { it.isNotBlank() }
                        if (defMessage != null) {
                            Text(
                                text = strings.format("providers.defsError", defMessage),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                        }
                        Button(
                            enabled = activeProfile != null,
                            onClick = {
                                editorError = null
                                editorTarget = ProviderEditorTarget()
                            },
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(strings["providers.add"])
                        }
                    }
                }
            }
            else -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    for (kind in ProviderKind.entries) {
                        val group = entries.filter { it.kind == kind }
                        if (group.isEmpty()) continue
                        item(key = "header-${kind.yamlKey}") {
                            Text(
                                text = strings[if (kind == ProviderKind.PROXY) "providers.kindProxy" else "providers.kindRule"],
                                modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 2.dp),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        items(group, key = { it.key }) { entry ->
                            ProviderCard(
                                entry = entry,
                                working = working[entry.key] == true,
                                coreError = loadError,
                                onUpdate = { updateOne(entry) },
                                onEditContent = { contentTarget = entry },
                                onUpload = {
                                    uploadTarget = entry
                                    uploadLauncher.launch(arrayOf("*/*"))
                                },
                                onSubscription = { subscriptionTarget = entry },
                                onEditConfig = {
                                    editorError = null
                                    editorTarget = ProviderEditorTarget(
                                        kind = entry.kind,
                                        name = entry.name,
                                        raw = entry.definition?.raw.orEmpty(),
                                        isNew = false,
                                        isOverride = entry.isOverride,
                                    )
                                },
                                onDelete = { deleting = entry },
                            )
                        }
                    }
                }
            }
        }
    }

    editorTarget?.let { target ->
        val reserved = definitions
            .filter { target.isNew || it.kind != target.kind || it.name != target.name }
            .map { it.kind to it.name }
        ProviderDefinitionDialog(
            target = target,
            reservedNames = reserved,
            saving = editorSaving,
            serverError = editorError,
            onDismiss = {
                if (!editorSaving) {
                    editorTarget = null
                    editorError = null
                }
            },
            onSave = { kind, name, definition -> submitDefinition(kind, name, definition) },
        )
    }

    deleting?.let { entry ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(strings["providers.deleteConfirm"]) },
            text = { Text(strings.format("providers.deleteConfirmMessage", entry.name)) },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    deleteOverride(entry)
                }) {
                    Text(strings["common.delete"], color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) { Text(strings["common.cancel"]) }
            },
        )
    }

    subscriptionTarget?.let { entry ->
        val runtime = entry.runtime
        if (runtime != null) {
            ProviderSubscriptionDialog(entry = entry, runtime = runtime, onDismiss = { subscriptionTarget = null })
        }
    }

    contentTarget?.let { entry ->
        val file = entry.contentFile?.let(::File)
        if (file != null) {
            ProviderContentDialog(
                providerName = entry.name,
                file = file,
                onDismiss = { contentTarget = null },
                onApplied = {
                    contentTarget = null
                    scope.launch { refresh() }
                },
            )
        }
    }
}

@Composable
private fun ProviderCard(
    entry: ProviderEntry,
    working: Boolean,
    coreError: String?,
    onUpdate: () -> Unit,
    onEditContent: () -> Unit,
    onUpload: () -> Unit,
    onSubscription: () -> Unit,
    onEditConfig: () -> Unit,
    onDelete: () -> Unit,
) {
    val strings = LocalStrings.current
    val runtime = entry.runtime
    val definition = entry.definition
    var menu by remember(entry.key) { mutableStateOf(false) }

    AppCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = entry.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val colors = MaterialTheme.colorScheme
                        ProviderBadge(
                            label = strings[if (entry.kind == ProviderKind.PROXY) "providers.kindProxy" else "providers.kindRule"],
                            container = colors.primaryContainer,
                            content = colors.onPrimaryContainer,
                        )
                        val vehicle = runtime?.vehicleType?.takeIf { it.isNotBlank() }
                            ?: vehicleLabelFromType(definition?.raw?.get("type")?.toString().orEmpty())
                        if (vehicle.isNotBlank()) {
                            ProviderBadge(
                                label = vehicleLabel(vehicle, strings),
                                container = colors.surfaceContainerHigh,
                                content = colors.onSurfaceVariant,
                            )
                        }
                        if (entry.isOverride) {
                            ProviderBadge(
                                label = strings["providers.sourceOverride"],
                                container = colors.tertiaryContainer,
                                content = colors.onTertiaryContainer,
                            )
                        }
                    }
                }
                if (entry.httpSyncable) {
                    OutlinedButton(
                        onClick = onUpdate,
                        enabled = !working,
                        contentPadding = PaddingValues(horizontal = 12.dp),
                    ) {
                        if (working) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(6.dp))
                            Text(strings["providers.updating"])
                        } else {
                            Text(strings["providers.update"])
                        }
                    }
                }
                Box {
                    IconButton(onClick = { menu = true }, enabled = !working) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = strings["common.more"],
                            modifier = Modifier.size(20.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                    AppMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        fun close(action: () -> Unit) {
                            menu = false
                            action()
                        }
                        if (entry.httpSyncable) {
                            AppMenuItem(strings["providers.update"], Icons.Rounded.Sync) { close(onUpdate) }
                        }
                        if (entry.canEditContent) {
                            AppMenuItem(strings["providers.menuContent"], Icons.Rounded.Edit) { close(onEditContent) }
                        }
                        if (entry.canUpload) {
                            AppMenuItem(strings["providers.menuUpload"], Icons.Rounded.UploadFile) { close(onUpload) }
                        }
                        if (runtime?.hasSubscriptionInfo == true) {
                            AppMenuItem(strings["providers.menuSubscription"], Icons.Rounded.DataUsage) { close(onSubscription) }
                        }
                        if (entry.canEditDefinition) {
                            AppMenuItem(strings["providers.menuEditConfig"], Icons.Rounded.Tune) { close(onEditConfig) }
                        }
                        if (entry.canDelete) {
                            AppMenuItem(strings["providers.menuDelete"], Icons.Rounded.Delete, destructive = true) { close(onDelete) }
                        }
                    }
                }
            }

            val meta = buildList {
                if (runtime != null) {
                    val countKey = if (entry.kind == ProviderKind.PROXY) "providers.proxyCount" else "providers.ruleCount"
                    add(strings.format(countKey, runtime.count))
                    add(
                        if (runtime.updateAt > 0L) {
                            strings.format("providers.updatedAt", formatDateTime(runtime.updateAt))
                        } else {
                            strings["providers.never"]
                        },
                    )
                } else {
                    add(strings["providers.notLoaded"])
                }
            }.joinToString(" · ")
            Text(
                text = meta,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            val raw = definition?.raw
            val source = when {
                raw == null -> null
                raw["url"]?.toString()?.isNotBlank() == true ->
                    strings.format("providers.sourceUrl", raw["url"].toString())
                raw["path"]?.toString()?.isNotBlank() == true ->
                    strings.format("providers.sourcePath", raw["path"].toString())
                raw["type"]?.toString().equals("inline", ignoreCase = true) ->
                    strings["providers.sourceInline"]
                else -> null
            }
            if (source != null) {
                Text(
                    text = source,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (runtime == null) {
                val note = coreError?.takeIf { it.isNotBlank() }?.let {
                    strings.format("providers.coreNotReady", it)
                } ?: strings["providers.notLoadedHint"]
                Text(
                    text = note,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (runtime != null && runtime.total > 0L) {
                LinearProgressIndicator(
                    progress = { (runtime.used.toFloat() / runtime.total).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(5.dp).clip(CircleShape),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = strings.format(
                            "providers.traffic",
                            formatBytes(runtime.used),
                            formatBytes(runtime.total),
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = if (runtime.expireAtMillis > 0L) {
                            strings.format("providers.expire", formatDateTime(runtime.expireAtMillis))
                        } else {
                            strings["providers.expireNever"]
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else if (runtime != null && runtime.hasSubscriptionInfo) {
                val summary = buildList {
                    add(strings.format("providers.usedTraffic", formatBytes(runtime.used)))
                    add(
                        if (runtime.expireAtMillis > 0L) {
                            strings.format("providers.expire", formatDateTime(runtime.expireAtMillis))
                        } else {
                            strings["providers.expireNever"]
                        },
                    )
                }.joinToString(" · ")
                Text(
                    text = summary,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ProviderBadge(label: String, container: Color, content: Color) {
    Surface(shape = RoundedCornerShape(6.dp), color = container) {
        Text(
            text = label,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall,
            color = content,
            maxLines = 1,
        )
    }
}

@Composable
private fun ProviderSubscriptionDialog(
    entry: ProviderEntry,
    runtime: ExternalProviderUi,
    onDismiss: () -> Unit,
) {
    val strings = LocalStrings.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(strings["providers.menuSubscription"]) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = entry.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                if (runtime.total > 0L) {
                    LinearProgressIndicator(
                        progress = { (runtime.used.toFloat() / runtime.total).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(5.dp).clip(CircleShape),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f),
                    )
                }
                SubscriptionRow(strings["providers.subscriptionUpload"], formatBytes(runtime.upload))
                SubscriptionRow(strings["providers.subscriptionDownload"], formatBytes(runtime.download))
                SubscriptionRow(strings["providers.subscriptionUsed"], formatBytes(runtime.used))
                SubscriptionRow(
                    strings["providers.subscriptionTotal"],
                    if (runtime.total > 0L) formatBytes(runtime.total) else "-",
                )
                SubscriptionRow(
                    strings["providers.subscriptionExpire"],
                    if (runtime.expireAtMillis > 0L) formatDateTime(runtime.expireAtMillis) else strings["providers.expireNever"],
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(strings["common.close"]) }
        },
    )
}

@Composable
private fun SubscriptionRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(16.dp))
        Text(value, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun ProviderDefinitionDialog(
    target: ProviderEditorTarget,
    reservedNames: List<Pair<ProviderKind, String>>,
    saving: Boolean,
    serverError: String?,
    onDismiss: () -> Unit,
    onSave: (ProviderKind, String, Map<String, Any?>) -> Unit,
) {
    val s = LocalStrings.current
    var kind by remember(target) { mutableStateOf(target.kind ?: ProviderKind.PROXY) }
    var name by remember(target) { mutableStateOf(target.name.orEmpty()) }
    var type by remember(target) {
        val rawType = target.raw["type"]?.toString().orEmpty()
        mutableStateOf(rawType.takeIf { it in setOf("http", "file", "inline") } ?: "http")
    }
    var url by remember(target) { mutableStateOf(target.raw["url"]?.toString().orEmpty()) }
    var path by remember(target) { mutableStateOf(target.raw["path"]?.toString().orEmpty()) }
    var interval by remember(target) {
        val existing = target.raw["interval"]?.toString().orEmpty()
        mutableStateOf(existing.ifBlank { if (target.isNew) "3600" else "" })
    }
    var proxy by remember(target) { mutableStateOf(target.raw["proxy"]?.toString().orEmpty()) }
    var filter by remember(target) { mutableStateOf(target.raw["filter"]?.toString().orEmpty()) }
    var excludeFilter by remember(target) { mutableStateOf(target.raw["exclude-filter"]?.toString().orEmpty()) }
    var behavior by remember(target) {
        val existing = target.raw["behavior"]?.toString().orEmpty()
        mutableStateOf(existing.ifBlank { "classical" })
    }
    var format by remember(target) {
        val existing = target.raw["format"]?.toString().orEmpty()
        mutableStateOf(existing.ifBlank { "yaml" })
    }
    var payload by remember(target) {
        val existing = (target.raw["payload"] as? List<*>)?.let(::formatInlinePayload).orEmpty()
        mutableStateOf(existing)
    }
    var error by remember(target) { mutableStateOf<String?>(null) }

    fun submit() {
        if (saving) return
        error = null
        val trimmedName = name.trim()
        if (trimmedName.isEmpty()) {
            error = s["providers.errName"]
            return
        }
        if (reservedNames.any { it.first == kind && it.second == trimmedName }) {
            error = s.format("providers.errDuplicate", trimmedName)
            return
        }
        val safeUrl = url.trim()
        val safePath = path.trim()
        val safeInterval = interval.trim()
        when (type) {
            "http" -> {
                if (!safeUrl.startsWith("http://", ignoreCase = true) &&
                    !safeUrl.startsWith("https://", ignoreCase = true)
                ) {
                    error = s["providers.errUrl"]
                    return
                }
                if (safeInterval.isNotEmpty() && (safeInterval.toIntOrNull() ?: 0) <= 0) {
                    error = s["providers.errInterval"]
                    return
                }
            }
            "file" -> if (safePath.isEmpty()) {
                error = s["providers.errPath"]
                return
            }
            "inline" -> if (payload.trim().isEmpty()) {
                error = s["providers.errPayload"]
                return
            }
        }
        val inlinePayload = if (type == "inline") parseInlinePayload(kind, payload) else null
        if (type == "inline" && inlinePayload == null) {
            error = s[if (kind == ProviderKind.PROXY) "providers.errPayloadYaml" else "providers.errPayload"]
            return
        }
        val definition = buildProviderDefinition(
            kind = kind,
            type = type,
            url = safeUrl,
            path = safePath,
            interval = safeInterval,
            proxy = proxy.trim(),
            filter = filter.trim(),
            excludeFilter = excludeFilter.trim(),
            behavior = behavior,
            format = format,
            payload = inlinePayload,
            preserved = target.raw,
        )
        onSave(kind, trimmedName, definition)
    }

    ProfilePage(
        title = s[if (target.isNew) "providers.add" else "providers.edit"],
        back = { if (!saving) onDismiss() },
        actions = {
            if (saving) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            } else {
                TextButton(onClick = { submit() }) { Text(s["common.save"]) }
            }
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = if (target.isNew) s["providers.editConfigHint"]
                else if (!target.isOverride) s["providers.overrideNote"]
                else s["providers.editConfigHint"],
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = s["providers.usageNote"],
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Text(
                text = s["providers.kind"],
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (option in ProviderKind.entries) {
                    FilterChip(
                        selected = kind == option,
                        onClick = { if (target.isNew && !saving) kind = option },
                        enabled = target.isNew && !saving,
                        label = {
                            Text(s[if (option == ProviderKind.PROXY) "providers.kindProxy" else "providers.kindRule"])
                        },
                    )
                }
            }

            OutlinedTextField(
                value = name,
                onValueChange = { name = it; error = null },
                modifier = Modifier.fillMaxWidth(),
                enabled = !saving && target.isNew,
                singleLine = true,
                label = { Text(s["providers.name"]) },
                placeholder = { Text(s["providers.nameHint"]) },
            )

            Text(
                text = s["providers.type"],
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (option in listOf("http", "file", "inline")) {
                    val label = when (option) {
                        "file" -> s["providers.typeFile"]
                        "inline" -> s["providers.typeInline"]
                        else -> "HTTP"
                    }
                    FilterChip(
                        selected = type == option,
                        onClick = {
                            if (!saving) {
                                type = option
                                if (option == "inline" && format == "mrs") format = "yaml"
                                error = null
                            }
                        },
                        enabled = !saving,
                        label = { Text(label) },
                    )
                }
            }

            when (type) {
                "http" -> {
                    OutlinedTextField(
                        value = url,
                        onValueChange = { url = it; error = null },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !saving,
                        singleLine = true,
                        label = { Text(s["providers.url"]) },
                        placeholder = { Text(s["providers.urlHint"]) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    )
                    OutlinedTextField(
                        value = path,
                        onValueChange = { path = it; error = null },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !saving,
                        singleLine = true,
                        label = { Text(s["providers.path"]) },
                        supportingText = { Text(s["providers.pathOptional"]) },
                    )
                    OutlinedTextField(
                        value = interval,
                        onValueChange = { interval = it; error = null },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !saving,
                        singleLine = true,
                        label = { Text(s["providers.interval"]) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                    OutlinedTextField(
                        value = proxy,
                        onValueChange = { proxy = it },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !saving,
                        singleLine = true,
                        label = { Text(s["providers.proxy"]) },
                        placeholder = { Text(s["providers.proxyHint"]) },
                    )
                }
                "file" -> {
                    OutlinedTextField(
                        value = path,
                        onValueChange = { path = it; error = null },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !saving,
                        singleLine = true,
                        label = { Text(s["providers.pathRequired"]) },
                        placeholder = { Text(s["providers.pathHint"]) },
                    )
                }
                else -> {
                    OutlinedTextField(
                        value = payload,
                        onValueChange = { payload = it; error = null },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !saving,
                        minLines = 5,
                        label = { Text(s["providers.payload"]) },
                        placeholder = {
                            Text(
                                s[if (kind == ProviderKind.PROXY) "providers.payloadProxyHint"
                                else "providers.payloadRuleHint"],
                            )
                        },
                    )
                }
            }

            if (kind == ProviderKind.PROXY) {
                OutlinedTextField(
                    value = filter,
                    onValueChange = { filter = it },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !saving,
                    singleLine = true,
                    label = { Text(s["providers.filter"]) },
                )
                OutlinedTextField(
                    value = excludeFilter,
                    onValueChange = { excludeFilter = it },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !saving,
                    singleLine = true,
                    label = { Text(s["providers.excludeFilter"]) },
                )
            }

            if (kind == ProviderKind.RULE) {
                Text(
                    text = s["providers.behavior"],
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    for (option in listOf("domain", "ipcidr", "classical")) {
                        FilterChip(
                            selected = behavior == option,
                            onClick = { if (!saving) behavior = option },
                            enabled = !saving,
                            label = { Text(option) },
                        )
                    }
                }
                Text(
                    text = s["providers.format"],
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    for (option in if (type == "inline") listOf("yaml", "text") else listOf("yaml", "text", "mrs")) {
                        FilterChip(
                            selected = format == option,
                            onClick = { if (!saving) format = option },
                            enabled = !saving,
                            label = { Text(option) },
                        )
                    }
                }
            }

            val message = error ?: serverError
            if (!message.isNullOrBlank()) {
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun ProviderContentDialog(
    providerName: String,
    file: File,
    onDismiss: () -> Unit,
    onApplied: () -> Unit,
) {
    val s = LocalStrings.current
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf<String?>(null) }
    var original by remember { mutableStateOf("") }
    var dirty by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var view by remember { mutableStateOf<YamlCodeView?>(null) }

    LaunchedEffect(file.absolutePath) {
        val outcome = withContext(Dispatchers.IO) {
            runCatching { if (file.exists()) file.readText() else "" }
        }
        val loaded = outcome.getOrElse {
            error = s.format("providers.contentSaveFailed", it.message ?: it.javaClass.simpleName)
            ""
        }
        text = loaded
        original = loaded
        dirty = false
    }

    fun save() {
        if (saving) return
        view?.flushChanges()
        val value = text ?: return
        val bytes = value.toByteArray(Charsets.UTF_8)
        saving = true
        error = null
        scope.launch {
            val failure = applyProviderContent(providerName, file, bytes, value)
            saving = false
            if (failure == null) {
                AppGraph.repository.postMessage(s.format("providers.contentSaved", providerName))
                onApplied()
            } else {
                error = s.format("providers.contentSaveFailed", failure)
            }
        }
    }

    ProfilePage(
        title = providerName,
        back = { if (!saving) onDismiss() },
        actions = {
            if (saving) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            } else {
                TextButton(enabled = text != null && dirty, onClick = { save() }) {
                    Text(s["common.save"])
                }
            }
        },
    ) {
        if (!error.isNullOrBlank()) {
            Text(
                text = error.orEmpty(),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        if (text == null) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        } else {
            val c = MaterialTheme.colorScheme
            val palette = EditorColors(
                c.onSurface.toArgb(), c.onSurfaceVariant.toArgb(), c.primary.toArgb(),
                c.tertiary.toArgb(), c.surfaceContainer.toArgb(), c.surfaceContainerHigh.toArgb(),
                c.tertiary.copy(alpha = .18f).toArgb(), c.primary.copy(alpha = .38f).toArgb(),
                c.primary.copy(alpha = .16f).toArgb(),
            )
            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                val appFontScale = LocalAppFontScale.current
                AndroidView(
                    factory = { ctx ->
                        YamlCodeView(ctx, true, text.orEmpty()) { value ->
                            text = value
                            dirty = value != original
                            error = null
                        }.also { view = it }
                    },
                    modifier = Modifier.fillMaxSize(),
                    update = { v ->
                        v.isEnabled = !saving
                        v.setWrapEnabled(true)
                        v.setFontScale(appFontScale)
                        v.applyStyle(palette, emptyList(), -1)
                    },
                )
            }
            Text(
                text = s.format("providers.filePath", file.absolutePath),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private fun vehicleLabelFromType(type: String): String = when (type.lowercase()) {
    "http" -> "HTTP"
    "file" -> "file"
    "inline" -> "inline"
    else -> ""
}

private fun vehicleLabel(vehicle: String, strings: Strings): String = when (vehicle.lowercase()) {
    "http" -> "HTTP"
    "file" -> strings["providers.vehicleFile"]
    "inline" -> strings["providers.vehicleInline"]
    else -> vehicle
}

private fun mergeProviders(
    definitions: List<ProviderDefinition>,
    runtimeItems: List<ExternalProviderUi>,
): List<ProviderEntry> {
    val runtimeByKey = runtimeItems.associateBy { "${it.kind.yamlKey}:${it.name}" }
    val definitionKeys = definitions.mapTo(mutableSetOf()) { "${it.kind.yamlKey}:${it.name}" }
    val merged = buildList {
        definitions.forEach { definition ->
            val key = "${definition.kind.yamlKey}:${definition.name}"
            add(
                ProviderEntry(
                    kind = definition.kind,
                    name = definition.name,
                    definition = definition,
                    runtime = runtimeByKey[key],
                ),
            )
        }
        runtimeItems.forEach { runtime ->
            val key = "${runtime.kind.yamlKey}:${runtime.name}"
            if (key !in definitionKeys) {
                add(
                    ProviderEntry(
                        kind = runtime.kind,
                        name = runtime.name,
                        definition = null,
                        runtime = runtime,
                    ),
                )
            }
        }
    }
    return merged.sortedWith(
        compareBy<ProviderEntry>({ it.kind.ordinal }, { it.name.lowercase() }),
    )
}

private suspend fun loadRuntimeProviders(filesDirPath: String): ProviderLoadResult = withContext(Dispatchers.IO) {
    runCatching {
        val raw = CoreBridge.invoke("getExternalProviders") ?: return@runCatching ProviderLoadResult(emptyList(), null)
        val json = JSONObject(raw)
        json.optJSONObject("error")?.let {
            return@runCatching ProviderLoadResult(emptyList(), it.optString("message", "core error"))
        }
        val array = json.optJSONArray("result")
            ?: return@runCatching ProviderLoadResult(emptyList(), null)
        val filesDir = File(filesDirPath)
        val items = buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val name = item.optString("name")
                if (name.isBlank()) continue
                val info = item.optJSONObject("subscription-info")
                val upload = info?.optLongAny("Upload", "upload") ?: 0L
                val download = info?.optLongAny("Download", "download") ?: 0L
                val total = info?.optLongAny("Total", "total") ?: 0L
                val expire = info?.optLongAny("Expire", "expire") ?: 0L
                val path = item.optString("path")
                val resolved = resolveProviderFile(path, filesDir)
                val state = when {
                    resolved == null -> ProviderFileState.NONE
                    !resolved.exists() -> ProviderFileState.MISSING
                    probeProviderFile(resolved) -> ProviderFileState.TEXT
                    else -> ProviderFileState.BINARY
                }
                add(
                    ExternalProviderUi(
                        name = name,
                        type = item.optString("type"),
                        vehicleType = item.optString("vehicle-type"),
                        count = item.optInt("count", 0),
                        path = path,
                        resolvedPath = resolved?.absolutePath,
                        fileState = state,
                        updateAt = parseUpdateAt(item.optString("update-at")),
                        upload = upload,
                        download = download,
                        total = total,
                        expire = expire,
                    ),
                )
            }
        }
        ProviderLoadResult(items, null)
    }.getOrElse { error ->
        ProviderLoadResult(emptyList(), error.message ?: error.javaClass.simpleName)
    }
}

private suspend fun loadDefinitions(profile: Profile?): DefinitionLoadResult = withContext(Dispatchers.IO) {
    if (profile == null) return@withContext DefinitionLoadResult(emptyList(), null)
    runCatching {
        val effective = AppGraph.repository.buildEffectiveConfig(profile.id, preview = true)
        val config = if (effective.isBlank()) emptyMap() else ConfigPipeline.parseYaml(effective)
        val overrideKeys = mutableSetOf<String>()
        if (profile.overwriteType == "custom" && profile.customPatch.isNotBlank()) {
            val patch = runCatching { ConfigPipeline.parseYaml(profile.customPatch) }.getOrNull().orEmpty()
            for (kind in ProviderKind.entries) {
                toStringKeyMap(patch[kind.yamlKey]).keys.forEach { overrideKeys += "${kind.yamlKey}:$it" }
            }
        }
        val items = buildList {
            for (kind in ProviderKind.entries) {
                val providers = toStringKeyMap(config[kind.yamlKey])
                for ((name, value) in providers) {
                    if (name.isBlank()) continue
                    add(
                        ProviderDefinition(
                            kind = kind,
                            name = name,
                            raw = toStringKeyMap(value),
                            isOverride = "${kind.yamlKey}:$name" in overrideKeys,
                        ),
                    )
                }
            }
        }
        DefinitionLoadResult(items, null)
    }.getOrElse { error ->
        DefinitionLoadResult(emptyList(), error.message ?: error.javaClass.simpleName)
    }
}

private fun toStringKeyMap(value: Any?): Map<String, Any?> {
    val map = value as? Map<*, *> ?: return emptyMap()
    val result = LinkedHashMap<String, Any?>(map.size)
    map.forEach { (key, item) -> result[key.toString()] = item }
    return result
}

private fun resolveProviderFile(path: String, filesDir: File): File? {
    if (path.isBlank()) return null
    val file = File(path)
    return if (file.isAbsolute) file else File(filesDir, path)
}

/** Returns true when the cached provider file looks like UTF-8 text rather than a binary rule set. */
private fun probeProviderFile(file: File): Boolean = runCatching {
    val head = ByteArray(512)
    val read = file.inputStream().use { it.read(head) }
    if (read <= 0) return@runCatching true
    if (read >= 4 && head[0] == 0x28.toByte() && head[1] == 0xB5.toByte() &&
        head[2] == 0x2F.toByte() && head[3] == 0xFD.toByte()
    ) {
        return@runCatching false
    }
    for (index in 0 until read) if (head[index] == 0.toByte()) return@runCatching false
    true
}.getOrDefault(false)

private fun decodeUtf8Text(bytes: ByteArray): String? = runCatching {
    val text = Charsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
        .decode(ByteBuffer.wrap(bytes))
        .toString()
    if (text.indexOf('\u0000') >= 0) null else text
}.getOrNull()

private suspend fun applyProviderContent(
    providerName: String,
    file: File,
    bytes: ByteArray,
    text: String?,
): String? = withContext(Dispatchers.IO) {
    val previous = runCatching { if (file.exists()) file.readBytes() else null }.getOrNull()
    runCatching {
        file.parentFile?.mkdirs()
        file.writeBytes(bytes)
        // Update the in-memory provider when the payload is text; binary rule sets
        // (.mrs) and native builds without working side-load are applied by reload.
        if (text != null) runCatching { sideLoadProvider(providerName, text) }
        val reloaded = AppGraph.controller.reloadConfig()
        if (reloaded) return@withContext null
        runCatching {
            if (previous != null) file.writeBytes(previous) else file.delete()
            AppGraph.controller.reloadConfig()
        }
        "配置重载失败"
    }.getOrElse { error ->
        runCatching {
            if (previous != null) file.writeBytes(previous) else file.delete()
        }
        error.message ?: error.javaClass.simpleName
    }
}

private suspend fun updateProvider(name: String): String? = withContext(Dispatchers.IO) {
    runCatching {
        val raw = withTimeoutOrNull(30_000L) {
            CoreBridge.invoke("updateExternalProvider", name)
        } ?: return@runCatching "timeout"
        val json = JSONObject(raw)
        json.optJSONObject("error")?.let { return@runCatching it.optString("message", "error") }
        json.optString("result").takeIf { it.isNotBlank() }
    }.getOrElse { error ->
        error.message ?: error.javaClass.simpleName
    }
}

private suspend fun sideLoadProvider(name: String, text: String): String? = withContext(Dispatchers.IO) {
    runCatching {
        val raw = withTimeoutOrNull(60_000L) {
            CoreBridge.invoke(
                "sideLoadExternalProvider",
                mapOf("providerName" to name, "data" to text),
            )
        } ?: return@runCatching "timeout"
        val json = JSONObject(raw)
        json.optJSONObject("error")?.let { return@runCatching it.optString("message", "error") }
        json.optString("result").takeIf { it.isNotBlank() }
    }.getOrElse { error ->
        error.message ?: error.javaClass.simpleName
    }
}

private fun parseInlinePayload(kind: ProviderKind, text: String): List<Any?>? {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return null
    val indented = trimmed.lines().joinToString("\n") { "  $it" }
    val parsed = runCatching {
        val map = ConfigPipeline.parseYaml("payload:\n$indented")
        (map["payload"] as? List<*>)?.map { it }
    }.getOrNull()
    if (kind == ProviderKind.RULE) {
        if (parsed != null && parsed.isNotEmpty() && parsed.all { it is String }) return parsed
        val lines = trimmed.lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { line ->
                if (line.startsWith("- ")) line.removePrefix("- ").trim().trim('"', '\'') else line
            }
            .filter { it.isNotEmpty() }
        return lines.takeIf { it.isNotEmpty() }
    }
    return parsed?.takeIf { list -> list.isNotEmpty() && list.all { it is Map<*, *> } }
}

private fun formatInlinePayload(items: List<*>): String = runCatching {
    val dumped = ConfigPipeline.dumpYaml(mapOf<String, Any?>("payload" to items))
    dumped.lineSequence().drop(1).joinToString("\n").trimEnd()
}.getOrElse { items.joinToString("\n") { it.toString() } }

private fun buildProviderDefinition(
    kind: ProviderKind,
    type: String,
    url: String,
    path: String,
    interval: String,
    proxy: String,
    filter: String,
    excludeFilter: String,
    behavior: String,
    format: String,
    payload: List<Any?>?,
    preserved: Map<String, Any?>,
): Map<String, Any?> {
    val definition = LinkedHashMap<String, Any?>()
    definition["type"] = type
    when (type) {
        "http" -> {
            definition["url"] = url
            if (path.isNotBlank()) definition["path"] = path
            interval.toIntOrNull()?.let { definition["interval"] = it }
            if (proxy.isNotBlank()) definition["proxy"] = proxy
        }
        "file" -> definition["path"] = path
        "inline" -> if (payload != null) definition["payload"] = payload
    }
    if (kind == ProviderKind.PROXY) {
        if (filter.isNotBlank()) definition["filter"] = filter
        if (excludeFilter.isNotBlank()) definition["exclude-filter"] = excludeFilter
    }
    if (kind == ProviderKind.RULE) {
        definition["behavior"] = behavior
        if (format.isNotBlank()) definition["format"] = format
    }
    preserved.forEach { (key, value) ->
        if (key !in MANAGED_PROVIDER_KEYS) definition[key] = value
    }
    return definition
}

private fun JSONObject.optLongAny(vararg keys: String): Long? {
    keys.forEach { key ->
        if (has(key) && !isNull(key)) {
            val value = optLong(key, Long.MIN_VALUE)
            if (value != Long.MIN_VALUE) return value
        }
    }
    return null
}

private fun parseUpdateAt(value: String): Long {
    if (value.isBlank()) return 0L
    return runCatching {
        val millis = OffsetDateTime.parse(value).toInstant().toEpochMilli()
        if (millis <= 0L) 0L else millis
    }.getOrDefault(0L)
}
