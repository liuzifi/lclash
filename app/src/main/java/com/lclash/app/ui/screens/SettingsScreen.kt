package com.lclash.app.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lclash.app.AppGraph
import com.lclash.app.BuildConfig
import com.lclash.app.data.AppSettings
import com.lclash.app.data.UserAgentPresets
import com.lclash.app.data.effectiveUserAgent
import com.lclash.app.ui.LocalStrings
import com.lclash.app.ui.components.ClickRow
import com.lclash.app.ui.components.LabeledValue
import com.lclash.app.ui.components.ScreenHeader
import com.lclash.app.ui.components.SectionCard
import com.lclash.app.ui.components.SwitchRow
import com.lclash.service.AccessControlMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ToolsScreen(open: (String) -> Unit) {
    val strings = LocalStrings.current
    var query by rememberSaveable { mutableStateOf("") }
    val sections = listOf(
        "tools.more" to listOf(
            Triple("settings.geo", Icons.Rounded.Public, "settings.geo"),
            Triple("settings.logs", Icons.Rounded.ReceiptLong, "logs"),
            Triple("settings.providers", Icons.Rounded.CloudDownload, "providers"),
        ),
        "settings.title" to listOf(
            Triple("settings.general", Icons.Rounded.Palette, "settings.general"),
            Triple("settings.backup", Icons.Rounded.Backup, "settings.backup"),
            Triple("settings.accessControl", Icons.Rounded.Apps, "access"),
            Triple("settings.core", Icons.Rounded.Tune, "settings.core"),
            Triple("settings.network", Icons.Rounded.VpnKey, "settings.network"),
            Triple("settings.dnsSettings", Icons.Rounded.Dns, "dns"),
            Triple("settings.rules", Icons.Rounded.Rule, "rules"),
            Triple("settings.scripts", Icons.Rounded.Code, "scripts"),
            Triple("settings.advanced", Icons.Rounded.Settings, "settings.advanced"),
            Triple("settings.about", Icons.Rounded.Info, "settings.about"),
        ),
    )
    val aliases = mapOf("settings.general" to listOf("settings.theme", "settings.language"),
        "settings.core" to listOf("settings.customUserAgent", "settings.logLevel", "settings.customHosts", "settings.unifiedDelay", "settings.tcpConcurrent"),
        "settings.network" to listOf("settings.mixedPort", "settings.systemProxy", "settings.allowBypass", "settings.testUrl", "settings.bypassDomain"),
        "settings.backup" to listOf("settings.webdavUrl", "settings.undoRestore"),
        "settings.advanced" to listOf("settings.reloadCore"))
    Column(Modifier.fillMaxSize()) {
        ScreenHeader(strings["tools.title"])
        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            singleLine = true, shape = MaterialTheme.shapes.extraLarge, placeholder = { Text(strings["common.search"]) },
            leadingIcon = { Icon(Icons.Rounded.Search, null) })
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 20.dp)) {
            var found = false
            for ((heading, entries) in sections) {
                val matches = entries.filter { (key, _, _) ->
                    (aliases[key].orEmpty() + key).any { strings[it].contains(query.trim(), true) }
                }
                if (matches.isEmpty()) continue
                found = true
                Text(strings[heading], Modifier.padding(start = 18.dp, top = 20.dp, bottom = 6.dp),
                    style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                for ((key, icon, route) in matches) {
                    ListItem(headlineContent = { Text(strings[key]) }, leadingContent = { Icon(icon, null) },
                        trailingContent = { Icon(Icons.Rounded.ChevronRight, null) }, modifier = Modifier.clickable { open(route) })
                }
            }
            if (!found) Text(strings["common.noneFound"], Modifier.padding(24.dp))
        }
    }
}

@Composable
fun SettingsScreen(
    page: String,
    onBack: () -> Unit,
    onOpenScripts: () -> Unit,
    onOpenRules: () -> Unit,
    onOpenAccessControl: () -> Unit,
    onOpenLogs: () -> Unit,
    onOpenDns: () -> Unit,
    onOpenProviders: () -> Unit,
) {
    val strings = LocalStrings.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repository = AppGraph.repository
    val controller = AppGraph.controller
    val settings by repository.settings.collectAsStateWithLifecycle()
    val geoStatus by repository.geo.status.collectAsStateWithLifecycle()

    var editingPort by remember { mutableStateOf(false) }
    var editingTestUrl by remember { mutableStateOf(false) }
    var editingUserAgent by remember { mutableStateOf(false) }
    var editingHosts by remember { mutableStateOf(false) }
    var editingBypass by remember { mutableStateOf(false) }
    var pendingBackup by remember { mutableStateOf<ByteArray?>(null) }
    var exporting by remember { mutableStateOf(false) }
    var restoring by remember { mutableStateOf(false) }
    var undoing by remember { mutableStateOf(false) }
    var canUndo by remember { mutableStateOf(repository.hasUndoBackup()) }
    var webdavBusy by remember { mutableStateOf(false) }

    fun update(transform: (AppSettings) -> AppSettings) {
        repository.updateSettings(transform)
    }

    fun reloadCore() {
        scope.launch { controller.reloadConfig() }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri ->
        val data = pendingBackup
        pendingBackup = null
        exporting = false
        if (uri != null && data != null) {
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use { it.write(data) }
                            ?: error("cannot open output")
                    }
                }
                result.onSuccess { repository.postMessage(strings["msg.backupCreated"]) }
                    .onFailure {
                        repository.postMessage(strings.format("settings.saveFailed", it.message ?: "IO"))
                    }
            }
        }
    }

    val restoreLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            restoring = true
            scope.launch {
                repository.importFromUri(uri)
                    .onSuccess { summary ->
                        repository.postMessage(summary.message.ifBlank { strings["msg.backupRestored"] })
                        canUndo = repository.hasUndoBackup()
                        controller.reloadConfig()
                    }
                    .onFailure {
                        repository.postMessage(strings.format("settings.saveFailed", it.message ?: "error"))
                    }
                restoring = false
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 24.dp),
    ) {
        ScreenHeader(title = strings[page], onBack = onBack)

        Column(
            modifier = Modifier.padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // ----------------------------------------------------- general
            if (page == "settings.general") SectionCard {
                Text(
                    text = strings["settings.theme"],
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ChoiceChips(
                    options = listOf(
                        "system" to strings["settings.themeSystem"],
                        "light" to strings["settings.themeLight"],
                        "dark" to strings["settings.themeDark"],
                    ),
                    selected = settings.darkMode,
                    onSelect = { value -> update { it.copy(darkMode = value) } },
                )
                Text(
                    text = strings["settings.language"],
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ChoiceChips(
                    options = listOf(
                        "system" to strings["settings.langSystem"],
                        "zh" to strings["settings.langZh"],
                        "en" to strings["settings.langEn"],
                    ),
                    selected = settings.language,
                    onSelect = { value -> update { it.copy(language = value) } },
                )
            }

            // ----------------------------------------------------- network
            if (page == "settings.network") SectionCard {
                ClickRow(
                    title = strings["settings.mixedPort"],
                    subtitle = settings.mixedPort.toString(),
                    onClick = { editingPort = true },
                )
                SwitchRow(
                    title = strings["settings.allowLan"],
                    subtitle = strings["settings.allowLanHint"],
                    checked = settings.allowLan,
                    onCheckedChange = { value ->
                        update { it.copy(allowLan = value) }
                        reloadCore()
                    },
                )
                SwitchRow(
                    title = strings["settings.ipv6"],
                    checked = settings.ipv6,
                    onCheckedChange = { value -> update { it.copy(ipv6 = value) } },
                )
                SwitchRow(
                    title = strings["settings.systemProxy"],
                    subtitle = strings["settings.systemProxyHint"],
                    checked = settings.systemProxy,
                    onCheckedChange = { value ->
                        update { it.copy(systemProxy = value) }
                        reloadCore()
                    },
                )
                SwitchRow(
                    title = strings["settings.allowBypass"],
                    checked = settings.allowBypass,
                    onCheckedChange = { value ->
                        update { it.copy(allowBypass = value) }
                        reloadCore()
                    },
                )
                ClickRow(
                    title = strings["settings.bypassDomain"],
                    subtitle = strings.format("settings.bypassDomainCount", settings.bypassDomain.size),
                    onClick = { editingBypass = true },
                )
                SwitchRow(
                    title = strings["settings.dnsHijacking"],
                    checked = settings.dnsHijacking,
                    onCheckedChange = { value ->
                        update { it.copy(dnsHijacking = value) }
                        reloadCore()
                    },
                )
                Text(
                    text = strings["settings.stack"],
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ChoiceChips(
                    options = listOf(
                        "mixed" to strings["settings.stackMixed"],
                        "system" to strings["settings.stackSystem"],
                        "gvisor" to strings["settings.stackGvisor"],
                    ),
                    selected = settings.stack,
                    onSelect = { value -> update { it.copy(stack = value) } },
                )
                SwitchRow(
                    title = strings["settings.onlyStatisticsProxy"],
                    checked = settings.onlyStatisticsProxy,
                    onCheckedChange = { value -> update { it.copy(onlyStatisticsProxy = value) } },
                )
                ClickRow(
                    title = strings["settings.testUrl"],
                    subtitle = settings.testUrl,
                    onClick = { editingTestUrl = true },
                )
                ClickRow(
                    title = strings["settings.accessControl"],
                    subtitle = accessControlSummary(settings, strings),
                    onClick = onOpenAccessControl,
                )
                Text(
                    text = strings["settings.networkHint"],
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // ----------------------------------------------------- core config
            if (page == "settings.core") SectionCard {
                ClickRow(title = strings["settings.customUserAgent"], subtitle = settings.effectiveUserAgent(), onClick = { editingUserAgent = true })
                Text(
                    text = strings["settings.logLevel"],
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ChoiceChips(
                    options = listOf(
                        "debug" to "debug",
                        "info" to "info",
                        "warning" to "warning",
                        "error" to "error",
                        "silent" to "silent",
                    ),
                    selected = settings.logLevel,
                    onSelect = { value ->
                        update { it.copy(logLevel = value) }
                        reloadCore()
                    },
                )
                SwitchRow(
                    title = strings["settings.unifiedDelay"],
                    subtitle = strings["settings.unifiedDelayHint"],
                    checked = settings.unifiedDelay,
                    onCheckedChange = { value ->
                        update { it.copy(unifiedDelay = value) }
                        reloadCore()
                    },
                )
                SwitchRow(
                    title = strings["settings.tcpConcurrent"],
                    subtitle = strings["settings.tcpConcurrentHint"],
                    checked = settings.tcpConcurrent,
                    onCheckedChange = { value ->
                        update { it.copy(tcpConcurrent = value) }
                        reloadCore()
                    },
                )
                ClickRow(
                    title = strings["settings.dnsSettings"],
                    subtitle = if (settings.overrideDns) strings["common.enabled"] else strings["dns.notApplied"],
                    onClick = onOpenDns,
                )
                ClickRow(
                    title = strings["settings.customHosts"],
                    subtitle = if (settings.customHosts.isBlank()) {
                        strings["settings.customHostsNone"]
                    } else {
                        strings.format(
                            "settings.customHostsLines",
                            settings.customHosts.lineSequence().count { it.isNotBlank() },
                        )
                    },
                    onClick = { editingHosts = true },
                )
            }

            // ----------------------------------------------------- overrides
            if (page == "settings.advanced") SectionCard {
                ClickRow(
                    title = strings["settings.scripts"],
                    subtitle = strings["settings.scriptsHint"],
                    onClick = onOpenScripts,
                )
                ClickRow(
                    title = strings["settings.rules"],
                    subtitle = strings["settings.rulesHint"],
                    onClick = onOpenRules,
                )
                ClickRow(
                    title = strings["settings.providers"],
                    subtitle = strings["settings.providersHint"],
                    onClick = onOpenProviders,
                )
            }

            // ----------------------------------------------------- GEO
            if (page == "settings.geo") SectionCard {
                SwitchRow(
                    title = strings["settings.geoAuto"],
                    checked = settings.geoAutoDownload,
                    onCheckedChange = { value -> update { it.copy(geoAutoDownload = value) } },
                )
                PersistedTextField(
                    label = strings["settings.geoBaseUrl"],
                    value = settings.geoBaseUrl,
                    onValueChange = { value -> update { it.copy(geoBaseUrl = value.trim()) } },
                )
                val readyLabel = if (geoStatus.ready) strings["common.ready"] else strings["common.notReady"]
                Text(
                    text = strings.format("settings.geoReady", readyLabel) + "  ·  " +
                        strings.format("settings.geoOptionalStatus", geoStatus.optional.size, 2),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        modifier = Modifier.weight(1f),
                        enabled = !geoStatus.busy,
                        onClick = {
                            scope.launch {
                                repository.geo.ensure(autoDownload = false)
                                repository.postMessage(strings["settings.geoPrepared"])
                            }
                        },
                    ) { Text(strings["settings.geoUpdate"]) }
                    OutlinedButton(
                        modifier = Modifier.weight(1f),
                        enabled = !geoStatus.busy,
                        onClick = {
                            scope.launch {
                                repository.geo.ensure(autoDownload = true, force = true)
                                repository.postMessage(strings["settings.geoDone"])
                                controller.reloadConfig()
                            }
                        },
                    ) { Text(strings["settings.geoOptional"]) }
                }
                if (geoStatus.busy) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = strings["settings.geoBusy"],
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Text(
                    text = strings["settings.geoHint"],
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // ----------------------------------------------------- backup
            if (page == "settings.backup") SectionCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        modifier = Modifier.weight(1f),
                        enabled = !exporting,
                        onClick = {
                            exporting = true
                            scope.launch {
                                repository.createBackup()
                                    .onSuccess { bytes ->
                                        pendingBackup = bytes
                                        runCatching {
                                            exportLauncher.launch("lclash-backup-${System.currentTimeMillis()}.zip")
                                        }.onFailure {
                                            exporting = false
                                            pendingBackup = null
                                            repository.postMessage(
                                                strings.format("settings.saveFailed", it.message ?: "error"),
                                            )
                                        }
                                    }
                                    .onFailure {
                                        exporting = false
                                        repository.postMessage(
                                            strings.format("settings.saveFailed", it.message ?: "error"),
                                        )
                                    }
                            }
                        },
                    ) {
                        if (exporting) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                        } else {
                            Text(strings["settings.localBackup"])
                        }
                    }
                    OutlinedButton(
                        modifier = Modifier.weight(1f),
                        enabled = !restoring,
                        onClick = { restoreLauncher.launch(arrayOf("application/zip", "application/json", "*/*")) },
                    ) {
                        if (restoring) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                        } else {
                            Text(strings["settings.localRestore"])
                        }
                    }
                }

                OutlinedButton(
                    modifier = Modifier.fillMaxWidth(),
                    enabled = canUndo && !undoing,
                    onClick = {
                        undoing = true
                        scope.launch {
                            repository.undoLastRestore()
                                .onSuccess {
                                    repository.postMessage(it)
                                    canUndo = repository.hasUndoBackup()
                                    controller.reloadConfig()
                                }
                                .onFailure {
                                    repository.postMessage(
                                        strings.format("settings.saveFailed", it.message ?: "error"),
                                    )
                                }
                            undoing = false
                        }
                    },
                ) {
                    if (undoing) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                    } else {
                        Text(strings["settings.undoRestore"])
                    }
                }

                PersistedTextField(
                    label = strings["settings.webdavUrl"],
                    value = settings.webdavUrl,
                    onValueChange = { value -> update { it.copy(webdavUrl = value.trim()) } },
                )
                PersistedTextField(
                    label = strings["settings.webdavUser"],
                    value = settings.webdavUser,
                    onValueChange = { value -> update { it.copy(webdavUser = value.trim()) } },
                )
                PersistedTextField(
                    label = strings["settings.webdavPassword"],
                    value = settings.webdavPassword,
                    password = true,
                    onValueChange = { value -> update { it.copy(webdavPassword = value) } },
                )
                PersistedTextField(
                    label = strings["settings.webdavPath"],
                    value = settings.webdavPath,
                    onValueChange = { value -> update { it.copy(webdavPath = value.trim()) } },
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        modifier = Modifier.weight(1f),
                        enabled = !webdavBusy,
                        onClick = {
                            val current = repository.settings.value
                            if (current.webdavUrl.isBlank()) {
                                repository.postMessage(strings.format("settings.saveFailed", strings["common.url"]))
                                return@OutlinedButton
                            }
                            webdavBusy = true
                            scope.launch {
                                repository.backupToWebDav(current.webdavPassword)
                                    .onSuccess { repository.postMessage(it) }
                                    .onFailure {
                                        repository.postMessage(
                                            strings.format("settings.saveFailed", it.message ?: "error"),
                                        )
                                    }
                                webdavBusy = false
                            }
                        },
                    ) {
                        if (webdavBusy) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                        } else {
                            Text(strings["settings.backupWebdav"])
                        }
                    }
                    OutlinedButton(
                        modifier = Modifier.weight(1f),
                        enabled = !webdavBusy,
                        onClick = {
                            val current = repository.settings.value
                            if (current.webdavUrl.isBlank()) {
                                repository.postMessage(strings.format("settings.saveFailed", strings["common.url"]))
                                return@OutlinedButton
                            }
                            webdavBusy = true
                            scope.launch {
                                repository.restoreFromWebDav(current.webdavPassword)
                                    .onSuccess {
                                        repository.postMessage(it.ifBlank { strings["msg.backupRestored"] })
                                        canUndo = repository.hasUndoBackup()
                                        controller.reloadConfig()
                                    }
                                    .onFailure {
                                        repository.postMessage(
                                            strings.format("settings.saveFailed", it.message ?: "error"),
                                        )
                                    }
                                webdavBusy = false
                            }
                        },
                    ) {
                        if (webdavBusy) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                        } else {
                            Text(strings["settings.restoreWebdav"])
                        }
                    }
                }
                Text(
                    text = strings["settings.webdavHint"],
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // ----------------------------------------------------- advanced
            if (page == "settings.advanced") SectionCard {
                ClickRow(
                    title = strings["settings.reloadCore"],
                    subtitle = strings["settings.reloadCoreHint"],
                    onClick = {
                        scope.launch {
                            if (controller.reloadConfig()) repository.postMessage(strings["settings.reloaded"])
                        }
                    },
                )
                ClickRow(
                    title = strings["settings.logs"],
                    subtitle = strings["settings.logsHint"],
                    onClick = onOpenLogs,
                )
            }

            // ----------------------------------------------------- about
            if (page == "settings.about") SectionCard {
                LabeledValue(strings["settings.version"], BuildConfig.VERSION_NAME)
                LabeledValue(strings["settings.coreArch"], "arm64-v8a · mihomo")
            }
        }
    }

    if (editingPort) {
        TextInputDialog(
            title = strings["settings.mixedPort"],
            initial = settings.mixedPort.toString(),
            label = strings["settings.mixedPort"],
            numeric = true,
            onDismiss = { editingPort = false },
            onConfirm = { input ->
                editingPort = false
                val port = input.toIntOrNull()
                if (port != null && port in 1..65535) {
                    update { it.copy(mixedPort = port) }
                    reloadCore()
                } else {
                    repository.postMessage(strings.format("settings.saveFailed", strings["settings.mixedPort"]))
                }
            },
        )
    }

    if (editingTestUrl) {
        TextInputDialog(
            title = strings["settings.testUrl"],
            initial = settings.testUrl,
            label = strings["settings.testUrl"],
            onDismiss = { editingTestUrl = false },
            onConfirm = { input ->
                editingTestUrl = false
                val value = input.trim()
                if (value.startsWith("http://") || value.startsWith("https://")) {
                    update { it.copy(testUrl = value) }
                } else {
                    repository.postMessage(strings.format("settings.saveFailed", strings["settings.testUrl"]))
                }
            },
        )
    }

    if (editingUserAgent) {
        UserAgentDialog(
            settings = settings,
            onDismiss = { editingUserAgent = false },
            onConfirm = { preset, custom ->
                editingUserAgent = false
                update { it.copy(userAgentPreset = preset, customUserAgent = custom.trim()) }
                reloadCore()
            },
        )
    }

    if (editingHosts) {
        MultilineInputDialog(
            title = strings["settings.customHosts"],
            hint = strings["settings.customHostsHint"],
            initial = settings.customHosts,
            onDismiss = { editingHosts = false },
            onConfirm = { input ->
                editingHosts = false
                update { it.copy(customHosts = input.trim()) }
                reloadCore()
            },
        )
    }

    if (editingBypass) {
        MultilineInputDialog(
            title = strings["settings.bypassDomain"],
            hint = strings["settings.bypassDomainHint"],
            initial = settings.bypassDomain.joinToString("\n"),
            onDismiss = { editingBypass = false },
            onConfirm = { input ->
                editingBypass = false
                val list = input.lines().map { it.trim() }.filter { it.isNotEmpty() }
                update { it.copy(bypassDomain = list) }
                reloadCore()
            },
        )
    }
}

@Composable
private fun UserAgentDialog(
    settings: AppSettings,
    onDismiss: () -> Unit,
    onConfirm: (String, String) -> Unit,
) {
    val strings = LocalStrings.current
    var selected by remember { mutableStateOf(settings.userAgentPreset) }
    var custom by remember { mutableStateOf(settings.customUserAgent) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(strings["settings.customUserAgent"]) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                val options = listOf(
                    Triple(
                        UserAgentPresets.DEFAULT,
                        strings["settings.uaDefault"],
                        UserAgentPresets.defaultLclashUa(),
                    ),
                    Triple(
                        UserAgentPresets.FLCLASH,
                        strings["settings.uaFlclash"],
                        UserAgentPresets.flclashUa(),
                    ),
                    Triple(UserAgentPresets.CLASH_VERGE, UserAgentPresets.CLASH_VERGE, ""),
                    Triple(UserAgentPresets.CLASH_FOR_WINDOWS, UserAgentPresets.CLASH_FOR_WINDOWS, ""),
                    Triple(UserAgentPresets.CLASH_META, UserAgentPresets.CLASH_META, ""),
                    Triple(UserAgentPresets.CUSTOM, strings["settings.uaCustom"], ""),
                )
                options.forEach { (value, title, subtitle) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { selected = value }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = selected == value,
                            onClick = { selected = value },
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(text = title, style = MaterialTheme.typography.bodyLarge)
                            if (subtitle.isNotBlank()) {
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
                if (selected == UserAgentPresets.CUSTOM) {
                    OutlinedTextField(
                        value = custom,
                        onValueChange = { custom = it.take(512) },
                        label = { Text(strings["settings.uaCustom"]) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = selected != UserAgentPresets.CUSTOM || custom.isNotBlank(),
                onClick = { onConfirm(selected, custom) },
            ) { Text(strings["common.save"]) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(strings["common.cancel"]) }
        },
    )
}

@Composable
private fun MultilineInputDialog(
    title: String,
    hint: String,
    initial: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    val strings = LocalStrings.current
    var value by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                placeholder = { Text(hint) },
                minLines = 4,
                maxLines = 10,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(value) }) { Text(strings["common.save"]) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(strings["common.cancel"]) }
        },
    )
}

private fun accessControlSummary(settings: AppSettings, strings: com.lclash.app.ui.Strings): String {
    if (!settings.accessControlEnable) return strings["common.disabled"]
    return when (AccessControlMode.fromWire(settings.accessControlMode)) {
        AccessControlMode.ACCEPT_SELECTED -> strings["access.acceptSelected"]
        AccessControlMode.REJECT_SELECTED -> strings["access.rejectSelected"]
    }
}

@Composable
private fun ChoiceChips(
    options: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { (value, label) ->
            FilterChip(
                selected = selected == value,
                onClick = { onSelect(value) },
                label = { Text(label) },
            )
        }
    }
}

@Composable
private fun PersistedTextField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    password: Boolean = false,
) {
    var text by remember { mutableStateOf(value) }
    LaunchedEffect(value) {
        if (text != value) text = value
    }
    OutlinedTextField(
        value = text,
        onValueChange = { next ->
            text = next
            onValueChange(next)
        },
        label = { Text(label) },
        singleLine = true,
        visualTransformation = if (password) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        keyboardOptions = KeyboardOptions(
            keyboardType = if (password) KeyboardType.Password else KeyboardType.Text,
        ),
        modifier = modifier.fillMaxWidth(),
    )
}

@Composable
private fun TextInputDialog(
    title: String,
    initial: String,
    label: String,
    numeric: Boolean = false,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    val strings = LocalStrings.current
    var value by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { input ->
                    value = if (numeric) input.filter { it.isDigit() }.take(5) else input
                },
                label = { Text(label) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = if (numeric) KeyboardType.Number else KeyboardType.Text,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(value) }) { Text(strings["common.save"]) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(strings["common.cancel"]) }
        },
    )
}
