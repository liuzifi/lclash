package com.lclash.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import com.lclash.app.ui.components.AppSearchField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lclash.app.AppGraph
import com.lclash.app.BuildConfig
import com.lclash.app.R
import com.lclash.app.data.AppSettings
import com.lclash.app.data.UpdateChecker
import com.lclash.app.data.GEO_MIRROR_PRESETS
import com.lclash.app.data.GeoFileInfo
import com.lclash.app.data.ExternalControl
import com.lclash.app.data.GeoMirrorPreset
import com.lclash.app.data.GeoResource
import com.lclash.app.data.WebDavProfile
import com.lclash.app.data.UserAgentPresets
import com.lclash.app.data.detectGeoMirrorPreset
import com.lclash.app.data.effectiveUserAgent
import com.lclash.app.data.geoUrl
import com.lclash.app.data.geoUrls
import com.lclash.app.data.withGeoUrl
import com.lclash.app.data.withGeoUrls
import com.lclash.app.service.RunState
import com.lclash.app.ui.LocalStrings
import com.lclash.app.ui.Strings
import com.lclash.app.ui.geoEventMessage
import com.lclash.app.ui.components.AppCard
import com.lclash.app.ui.components.AppIconBadge
import com.lclash.app.ui.components.ClickRow
import com.lclash.app.ui.components.LabeledValue
import com.lclash.app.ui.components.ScreenHeader
import com.lclash.app.ui.components.SectionCard
import com.lclash.app.ui.components.SettingAnchor
import com.lclash.app.ui.components.SwitchRow
import com.lclash.app.ui.components.formatBytes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Composable
fun ToolsScreen(open: (String) -> Unit) {
    val strings = LocalStrings.current
    var query by rememberSaveable { mutableStateOf("") }
    val searching = query.isNotBlank()
    val visibleByGroup = remember(query, strings) {
        if (!searching) {
            linkedMapOf(
                SETTING_GROUP_MORE to moreTools.map { toolPages.getValue(it) },
                SETTING_GROUP_SETTINGS to toolMenus.keys.map { toolPages.getValue(it) },
                SETTING_GROUP_ABOUT to listOf(toolPages.getValue("settings.about")),
            )
        } else {
            SETTING_SEARCH_ENTRIES
                .mapNotNull { entry -> entry.matchScore(strings, query)?.let { entry to it } }
                .sortedByDescending { it.second }
                .map { it.first }
                .groupBy { entry ->
                    when {
                        entry.page in moreTools -> SETTING_GROUP_MORE
                        entry.page == "settings.about" -> SETTING_GROUP_ABOUT
                        else -> {
                            val parent = toolMenus.entries.first { entry.page == it.key || entry.page in it.value }.key
                            toolPages.getValue(parent).pageTitleKey
                        }
                    }
                }
        }
    }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader(strings["tools.title"])
        AppSearchField(query, { query = it })
        val resultsScroll = rememberScrollState()
        LaunchedEffect(query) { resultsScroll.scrollTo(0) }
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(resultsScroll)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            var found = false
            for ((heading, matches) in visibleByGroup) {
                if (matches.isEmpty()) continue
                found = true
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = strings[heading],
                        modifier = Modifier.padding(start = 4.dp, top = 12.dp),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    AppCard(modifier = Modifier.fillMaxWidth()) {
                        val colors = MaterialTheme.colorScheme
                        Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                            matches.forEachIndexed { index, entry ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { open(entry.route()) }
                                        .padding(horizontal = 12.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    AppIconBadge(
                                        icon = entry.icon,
                                        size = 36.dp,
                                        containerColor = colors.surfaceContainerHigh,
                                        contentColor = colors.primary,
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = entry.title(strings),
                                            style = MaterialTheme.typography.bodyLarge,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (entry.anchor != null && entry.pageTitleKey != heading) {
                                            Text(
                                                text = entry.pageTitle(strings),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                    Icon(Icons.Rounded.ChevronRight, null, tint = colors.onSurfaceVariant)
                                }
                                if (index < matches.lastIndex) {
                                    HorizontalDivider(
                                        modifier = Modifier.padding(start = 60.dp, end = 12.dp),
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                                    )
                                }
                            }
                        }
                    }
                }
            }
            if (!found) {
                Text(
                    text = strings["common.noneFound"],
                    modifier = Modifier.padding(24.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
fun SettingsScreen(
    page: String,
    focusAnchor: String? = null,
    onBack: () -> Unit,
    onOpen: (String) -> Unit,
) {
    val strings = LocalStrings.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repository = AppGraph.repository
    val controller = AppGraph.controller
    val settings by repository.settings.collectAsStateWithLifecycle()
    val geoStatus by repository.geo.status.collectAsStateWithLifecycle()
    val geoPreset = detectGeoMirrorPreset(settings.geoUrls())

    LaunchedEffect(page) {
        if (page == "settings.geo") repository.geo.refresh()
    }

    // GEO progress / completion notices are collected globally in LclashApp so
    // they are still shown if the user navigates away from Settings.

    var editingPort by remember { mutableStateOf(false) }
    var editingControllerPort by remember { mutableStateOf(false) }
    var editingSecret by remember { mutableStateOf(false) }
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
    var editingWebDav by remember { mutableStateOf<WebDavProfile?>(null) }
    var addingWebDav by remember { mutableStateOf(false) }
    var editingGeoMirror by remember { mutableStateOf(false) }
    var editingGeoInterval by remember { mutableStateOf(false) }
    var editingGeoUrl by remember { mutableStateOf<GeoResource?>(null) }
    var checkingUpdate by remember { mutableStateOf(false) }

    fun update(transform: (AppSettings) -> AppSettings) {
        repository.updateSettings(transform)
    }

    fun openLink(url: String) {
        val opened = runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            true
        }.getOrDefault(false)
        if (!opened) repository.postMessage(strings["settings.openLinkFailed"])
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

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(title = strings[page], onBack = onBack)

        Column(
            modifier = Modifier.weight(1f).fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // ----------------------------------------------------- general
            if (page == "settings.general") SectionCard(contentSpacing = 16.dp) {
                SettingAnchor("general.theme", focusAnchor) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                    }
                }
                SettingAnchor("general.palette", focusAnchor) {
                    PalettePicker(settings.palette) { value -> update { it.copy(palette = value) } }
                }
                SettingAnchor("general.language", focusAnchor) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                }
                SettingAnchor("general.fontScale", focusAnchor) {
                    var draft by remember(settings.fontScale) { mutableFloatStateOf(settings.fontScale) }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = strings["settings.fontScale"],
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = "${(draft * 100).roundToInt()}%",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Slider(
                            value = draft,
                            onValueChange = { value -> draft = (value * 20f).roundToInt() / 20f },
                            onValueChangeFinished = { update { it.copy(fontScale = draft) } },
                            valueRange = 0.8f..1.4f,
                            steps = 11,
                        )
                        Text(
                            text = strings["settings.fontScaleHint"],
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // ------------------------------------------------ application
            if (page == "settings.application") SectionCard {
                SettingAnchor("app.widget", focusAnchor) {
                    ClickRow(title = strings["settings.widget"], subtitle = strings["settings.widgetHint"], onClick = {
                        context.startActivity(android.content.Intent(context, com.lclash.app.WidgetSettingsActivity::class.java))
                    })
                }
                SettingAnchor("app.autoRun", focusAnchor) {
                    SwitchRow(
                        title = strings["settings.autoRun"],
                        subtitle = strings["settings.autoRunDesc"],
                        checked = settings.autoRun,
                        onCheckedChange = { value -> update { it.copy(autoRun = value) } },
                    )
                }
                SettingAnchor("app.silentLaunch", focusAnchor) {
                    SwitchRow(
                        title = strings["settings.silentLaunch"],
                        subtitle = strings["settings.silentLaunchDesc"],
                        checked = settings.silentLaunch,
                        onCheckedChange = { value -> update { it.copy(silentLaunch = value) } },
                    )
                }
                SettingAnchor("app.exclude", focusAnchor) {
                    SwitchRow(
                        title = strings["settings.exclude"],
                        subtitle = strings["settings.excludeDesc"],
                        checked = settings.excludeFromVpn,
                        onCheckedChange = { value -> update { it.copy(excludeFromVpn = value) } },
                    )
                }
                SettingAnchor("app.lightMode", focusAnchor) {
                    SwitchRow(
                        title = strings["settings.lightMode"],
                        subtitle = strings["settings.lightModeDesc"],
                        checked = settings.lightMode,
                        onCheckedChange = { value -> update { it.copy(lightMode = value) } },
                    )
                }
                SettingAnchor("app.lightModeDelay", focusAnchor) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(strings["settings.lightModeDelay"], style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        ChoiceChips(
                            options = listOf(1, 3, 5, 10, 15, 30, 60).map { it.toString() to "$it ${strings["settings.minutes"]}" },
                            selected = settings.lightModeDelayMinutes.toString(),
                            onSelect = { value -> update { it.copy(lightModeDelayMinutes = value.toInt()) } },
                        )
                    }
                }
                SettingAnchor("app.tabAnimation", focusAnchor) {
                    SwitchRow(
                        title = strings["settings.tabAnimation"],
                        subtitle = strings["settings.tabAnimationDesc"],
                        checked = settings.tabAnimation,
                        onCheckedChange = { value -> update { it.copy(tabAnimation = value) } },
                    )
                }
                SettingAnchor("app.autoCloseConnections", focusAnchor) {
                    SwitchRow(
                        title = strings["settings.autoCloseConnections"],
                        subtitle = strings["settings.autoCloseConnectionsDesc"],
                        checked = settings.closeConnections,
                        onCheckedChange = { value -> update { it.copy(closeConnections = value) } },
                    )
                }
                SettingAnchor("app.logcat", focusAnchor) {
                    SwitchRow(
                        title = strings["settings.logcat"],
                        subtitle = strings["settings.logcatDesc"],
                        checked = settings.logcat,
                        onCheckedChange = { value -> update { it.copy(logcat = value) } },
                    )
                }
                SettingAnchor("app.onlyStatisticsProxy", focusAnchor) {
                    SwitchRow(
                        title = strings["settings.onlyStatisticsProxy"],
                        subtitle = strings["settings.onlyStatisticsProxyDesc"],
                        checked = settings.onlyStatisticsProxy,
                        onCheckedChange = { value -> update { it.copy(onlyStatisticsProxy = value) } },
                    )
                }
                SettingAnchor("app.crashlytics", focusAnchor) {
                    SwitchRow(
                        title = strings["settings.crashlytics"],
                        subtitle = strings["settings.crashlyticsDesc"],
                        checked = settings.crashlytics,
                        onCheckedChange = { value -> update { it.copy(crashlytics = value) } },
                    )
                }
                SettingAnchor("app.autoCheckUpdate", focusAnchor) {
                    SwitchRow(
                        title = strings["settings.autoCheckUpdate"],
                        subtitle = strings["settings.autoCheckUpdateDesc"],
                        checked = settings.autoCheckUpdate,
                        onCheckedChange = { value -> update { it.copy(autoCheckUpdate = value) } },
                    )
                }
            }

            // ----------------------------------------------------- network
            if (page == "settings.network") SectionCard {
                SettingAnchor("net.mixedPort", focusAnchor) {
                    ClickRow(
                        title = strings["settings.mixedPort"],
                        subtitle = settings.mixedPort.toString(),
                        onClick = { editingPort = true },
                    )
                }
                SettingAnchor("net.externalControllerPort", focusAnchor) {
                    ClickRow(
                        title = strings["settings.externalControllerPort"],
                        subtitle = settings.externalControllerPort.toString(),
                        onClick = { editingControllerPort = true },
                    )
                }
                SettingAnchor("net.externalController", focusAnchor) {
                    SwitchRow(
                        title = strings["settings.externalController"],
                        subtitle = strings["settings.externalControllerDesc"],
                        checked = settings.externalControllerEnabled,
                        onCheckedChange = { value ->
                            update {
                                it.copy(
                                    externalControllerEnabled = value,
                                    externalControllerSecret = if (value && it.externalControllerSecret.isBlank()) {
                                        ExternalControl.generateSecret()
                                    } else {
                                        it.externalControllerSecret
                                    },
                                )
                            }
                            reloadCore()
                        },
                    )
                }
                if (settings.externalControllerEnabled) {
                    SettingAnchor("net.controllerSecret", focusAnchor) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            ClickRow(
                                title = strings["settings.controllerSecret"],
                                subtitle = settings.externalControllerSecret.ifBlank {
                                    strings["settings.controllerSecretEmpty"]
                                },
                                onClick = { editingSecret = true },
                                trailing = {
                                    IconButton(onClick = {
                                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                        clipboard?.setPrimaryClip(
                                            ClipData.newPlainText("lclash-controller-secret", settings.externalControllerSecret),
                                        )
                                        repository.postMessage(strings["common.copied"])
                                    }) {
                                        Icon(
                                            Icons.Rounded.ContentCopy,
                                            strings["common.copy"],
                                            modifier = Modifier.size(20.dp),
                                            tint = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                },
                            )
                            Text(
                                text = strings["settings.controllerSecretHint"],
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                SettingAnchor("net.dashboardPanel", focusAnchor) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = strings["settings.dashboardPanel"],
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        ChoiceChips(
                            options = ExternalControl.panels.map { it to ExternalControl.panelLabel(it) },
                            selected = ExternalControl.normalizePanel(settings.dashboardPanel),
                            onSelect = { value -> update { it.copy(dashboardPanel = value) } },
                        )
                        ClickRow(
                            title = strings.format("settings.openPanel", ExternalControl.panelLabel(settings.dashboardPanel)),
                            subtitle = if (settings.externalControllerEnabled) {
                                strings["settings.openPanelHint"]
                            } else {
                                strings["settings.openPanelDisabled"]
                            },
                            enabled = settings.externalControllerEnabled,
                            onClick = {
                                if (controller.runState.value != RunState.STARTED) {
                                    repository.postMessage(strings["settings.openPanelNotRunning"])
                                } else {
                                    val opened = runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(ExternalControl.url(settings))))
                                        true
                                    }.getOrDefault(false)
                                    if (!opened) repository.postMessage(strings["settings.openPanelFailed"])
                                }
                            },
                            trailing = {
                                Icon(
                                    Icons.Rounded.OpenInNew,
                                    null,
                                    tint = if (settings.externalControllerEnabled) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            },
                        )
                        if (ExternalControl.normalizePanel(settings.dashboardPanel) != ExternalControl.ZASHBOARD) {
                            SwitchRow(
                                title = strings["settings.dashboardPanelHttps"],
                                subtitle = strings["settings.dashboardPanelHttpsHint"],
                                checked = settings.dashboardPanelHttps,
                                onCheckedChange = { value -> update { it.copy(dashboardPanelHttps = value) } },
                            )
                        }
                        Text(
                            text = strings["settings.externalControllerHint"],
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                SettingAnchor("net.allowLan", focusAnchor) {
                    SwitchRow(
                        title = strings["settings.allowLan"],
                        subtitle = strings["settings.allowLanHint"],
                        checked = settings.allowLan,
                        onCheckedChange = { value ->
                            update { it.copy(allowLan = value) }
                            reloadCore()
                        },
                    )
                }
                SettingAnchor("net.ipv6", focusAnchor) {
                    SwitchRow(
                        title = strings["settings.ipv6"],
                        checked = settings.ipv6,
                        onCheckedChange = { value -> update { it.copy(ipv6 = value) } },
                    )
                }
                SettingAnchor("net.systemProxy", focusAnchor) {
                    SwitchRow(
                        title = strings["settings.systemProxy"],
                        subtitle = strings["settings.systemProxyHint"],
                        checked = settings.systemProxy,
                        onCheckedChange = { value ->
                            update { it.copy(systemProxy = value) }
                            reloadCore()
                        },
                    )
                }
                SettingAnchor("net.allowBypass", focusAnchor) {
                    SwitchRow(
                        title = strings["settings.allowBypass"],
                        checked = settings.allowBypass,
                        onCheckedChange = { value ->
                            update { it.copy(allowBypass = value) }
                            reloadCore()
                        },
                    )
                }
                SettingAnchor("net.bypassDomain", focusAnchor) {
                    ClickRow(
                        title = strings["settings.bypassDomain"],
                        subtitle = strings.format("settings.bypassDomainCount", settings.bypassDomain.size),
                        onClick = { editingBypass = true },
                    )
                }
                SettingAnchor("net.dnsHijacking", focusAnchor) {
                    SwitchRow(
                        title = strings["settings.dnsHijacking"],
                        checked = settings.dnsHijacking,
                        onCheckedChange = { value ->
                            update { it.copy(dnsHijacking = value) }
                            reloadCore()
                        },
                    )
                }
                SettingAnchor("net.stack", focusAnchor) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                    }
                }
                SettingAnchor("net.onlyStatisticsProxy", focusAnchor) {
                    SwitchRow(
                        title = strings["settings.onlyStatisticsProxy"],
                        checked = settings.onlyStatisticsProxy,
                        onCheckedChange = { value -> update { it.copy(onlyStatisticsProxy = value) } },
                    )
                }
                SettingAnchor("net.testUrl", focusAnchor) {
                    ClickRow(
                        title = strings["settings.testUrl"],
                        subtitle = settings.testUrl,
                        onClick = { editingTestUrl = true },
                    )
                }
                Text(
                    text = strings["settings.networkHint"],
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // ----------------------------------------------------- core config
            if (page == "settings.core") SectionCard {
                SettingAnchor("core.userAgent", focusAnchor) {
                    ClickRow(title = strings["settings.customUserAgent"], subtitle = settings.effectiveUserAgent(), onClick = { editingUserAgent = true })
                }
                SettingAnchor("core.logLevel", focusAnchor) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                    }
                }
                SettingAnchor("core.unifiedDelay", focusAnchor) {
                    SwitchRow(
                        title = strings["settings.unifiedDelay"],
                        subtitle = strings["settings.unifiedDelayHint"],
                        checked = settings.unifiedDelay,
                        onCheckedChange = { value ->
                            update { it.copy(unifiedDelay = value) }
                            reloadCore()
                        },
                    )
                }
                SettingAnchor("core.tcpConcurrent", focusAnchor) {
                    SwitchRow(
                        title = strings["settings.tcpConcurrent"],
                        subtitle = strings["settings.tcpConcurrentHint"],
                        checked = settings.tcpConcurrent,
                        onCheckedChange = { value ->
                            update { it.copy(tcpConcurrent = value) }
                            reloadCore()
                        },
                    )
                }
                SettingAnchor("core.customHosts", focusAnchor) {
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
            }

            val children = toolMenus[page].orEmpty()
            if (children.isNotEmpty()) SectionCard {
                children.forEach { route ->
                    val entry = toolPages.getValue(route)
                    ClickRow(
                        title = entry.title(strings),
                        subtitle = when (route) {
                            "dns" -> if (settings.overrideDns) strings["common.enabled"] else strings["dns.notApplied"]
                            "logs", "scripts", "rules", "providers" -> strings["${entry.titleKey}Hint"]
                            else -> null
                        },
                        leading = { Icon(entry.icon, null, tint = MaterialTheme.colorScheme.primary) },
                        trailing = { Icon(Icons.Rounded.ChevronRight, null) },
                        onClick = { onOpen(route) },
                    )
                }
            }

            // ----------------------------------------------------- GEO / resources
            if (page == "settings.geo") {
                val geoLocked = geoStatus.busy
                SectionCard(title = strings["geo.options"]) {
                    SettingAnchor("geo.autoUpdate", focusAnchor) {
                        SwitchRow(
                            title = strings["geo.autoUpdate"],
                            checked = settings.geoAutoUpdate,
                            onCheckedChange = { value ->
                                update { it.copy(geoAutoUpdate = value) }
                                reloadCore()
                            },
                        )
                    }
                    SettingAnchor("geo.mirrorPreset", focusAnchor) {
                        ClickRow(
                            title = strings["geo.mirrorPreset"],
                            subtitle = strings["geo.mirrorPresetDesc"],
                            leading = { Icon(Icons.Rounded.Public, contentDescription = null) },
                            trailing = {
                                Text(
                                    text = geoPreset?.name ?: strings["geo.custom"],
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            },
                            onClick = { editingGeoMirror = true },
                        )
                    }
                    SettingAnchor("geo.autoUpdateInterval", focusAnchor) {
                        ClickRow(
                            title = strings["geo.autoUpdateInterval"],
                            trailing = {
                                Text(
                                    text = strings.format("geo.hoursCount", settings.geoAutoUpdateInterval),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            },
                            onClick = { editingGeoInterval = true },
                        )
                    }
                    SettingAnchor("geo.geodataLoader", focusAnchor) {
                        SwitchRow(
                            title = strings["geo.geodataLoader"],
                            subtitle = strings["geo.geodataLoaderDesc"],
                            checked = settings.geodataLoader == "memconservative",
                            onCheckedChange = { value ->
                                update { it.copy(geodataLoader = if (value) "memconservative" else "standard") }
                                reloadCore()
                            },
                        )
                    }
                }
                SectionCard(title = strings["geo.resources"]) {
                    SettingAnchor("geo.updateAll", focusAnchor) {
                        ClickRow(
                            title = strings["geo.updateAll"],
                            leading = {
                                if (geoStatus.updatingAll) {
                                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                                } else {
                                    Icon(Icons.Rounded.Sync, contentDescription = null)
                                }
                            },
                            enabled = !geoLocked,
                            onClick = {
                                scope.launch {
                                    repository.geo.updateAll { event ->
                                        repository.postMessage(geoEventMessage(strings, event))
                                    }
                                }
                            },
                        )
                    }
                    for (resource in GeoResource.entries) {
                        SettingAnchor("geo.resource.${resource.name}", focusAnchor) {
                            GeoResourceItem(
                                resource = resource,
                                url = settings.geoUrl(resource),
                                file = geoStatus.files[resource] ?: GeoFileInfo(),
                                updating = resource in geoStatus.updating,
                                enabled = !geoLocked,
                                onEdit = { editingGeoUrl = resource },
                                onSync = {
                                    scope.launch {
                                        val event = repository.geo.update(resource)
                                        repository.postMessage(geoEventMessage(strings, event))
                                    }
                                },
                                strings = strings,
                            )
                        }
                    }
                }
            }

            // ----------------------------------------------------- backup
            if (page == "settings.backup") SectionCard {
                var hasLocalBackup by remember { mutableStateOf(repository.hasLocalBackup()) }
                val selectedWebDav = settings.webdavProfiles.firstOrNull { it.id == settings.selectedWebDavProfileId }
                var webDavProbe by remember { mutableStateOf<WebDavProfile?>(null) }
                var webDavConnected by remember { mutableStateOf<Boolean?>(null) }
                // Probe automatically whenever the active location changes (switch, add, edit).
                LaunchedEffect(selectedWebDav) {
                    webDavProbe = selectedWebDav
                    webDavConnected = null
                    if (selectedWebDav != null) {
                        webDavConnected = repository.checkWebDav(selectedWebDav)
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SettingAnchor("backup.localBackupSave", focusAnchor, Modifier.weight(1f)) {
                        OutlinedButton(
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                scope.launch {
                                    repository.createLocalBackup()
                                        .onSuccess { repository.postMessage(it); hasLocalBackup = repository.hasLocalBackup() }
                                        .onFailure { repository.postMessage(strings.format("settings.saveFailed", it.message ?: "error")) }
                                }
                            },
                        ) { Text(strings["settings.localBackupSave"]) }
                    }
                    SettingAnchor("backup.localBackupRestore", focusAnchor, Modifier.weight(1f)) {
                        OutlinedButton(
                            modifier = Modifier.fillMaxWidth(),
                            enabled = hasLocalBackup && !restoring,
                            onClick = {
                                restoring = true
                                scope.launch {
                                    repository.restoreLocalBackup()
                                        .onSuccess {
                                            repository.postMessage(it.ifBlank { strings["msg.backupRestored"] })
                                            canUndo = repository.hasUndoBackup()
                                            controller.reloadConfig()
                                        }
                                        .onFailure { repository.postMessage(strings.format("settings.saveFailed", it.message ?: "error")) }
                                    restoring = false
                                }
                            },
                        ) { Text(strings["settings.localBackupRestore"]) }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SettingAnchor("backup.localBackup", focusAnchor, Modifier.weight(1f)) {
                        OutlinedButton(
                            modifier = Modifier.fillMaxWidth(),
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
                    }
                    SettingAnchor("backup.localRestore", focusAnchor, Modifier.weight(1f)) {
                        OutlinedButton(
                            modifier = Modifier.fillMaxWidth(),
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
                }

                SettingAnchor("backup.undoRestore", focusAnchor) {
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
                }

                SettingAnchor("backup.webdavProfiles", focusAnchor) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(strings["settings.webdavProfiles"], style = MaterialTheme.typography.titleSmall)
                        settings.webdavProfiles.forEach { profile ->
                            Row(Modifier.fillMaxWidth().clickable { update { it.copy(selectedWebDavProfileId = profile.id) } }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(settings.selectedWebDavProfileId == profile.id, onClick = { update { it.copy(selectedWebDavProfileId = profile.id) } })
                                Column(Modifier.weight(1f)) {
                                    Text(profile.name, maxLines = 1)
                                    Text(profile.url, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                                }
                                IconButton(onClick = { editingWebDav = profile }) { Icon(Icons.Rounded.Edit, strings["common.edit"]) }
                                IconButton(onClick = { update { current ->
                                    val rest = current.webdavProfiles - profile
                                    current.copy(webdavProfiles = rest, selectedWebDavProfileId = if (current.selectedWebDavProfileId == profile.id) rest.firstOrNull()?.id.orEmpty() else current.selectedWebDavProfileId)
                                } }) { Icon(Icons.Rounded.Delete, strings["common.delete"]) }
                            }
                        }
                    }
                }
                if (selectedWebDav != null) {
                    val webDavStatus = if (webDavProbe == selectedWebDav) webDavConnected else null
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Rounded.AccountCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(selectedWebDav.user.ifBlank { selectedWebDav.name }, maxLines = 1)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    strings["settings.webdavConnectivity"],
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(Modifier.width(8.dp))
                                WebDavConnectivityIndicator(webDavStatus, strings)
                            }
                        }
                    }
                }
                SettingAnchor("backup.addWebdav", focusAnchor) {
                    OutlinedButton(onClick = { addingWebDav = true }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Rounded.Add, null)
                        Spacer(Modifier.width(8.dp))
                        Text(strings["settings.addWebdav"])
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SettingAnchor("backup.backupWebdav", focusAnchor, Modifier.weight(1f)) {
                        OutlinedButton(
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !webdavBusy,
                            onClick = {
                                val current = repository.settings.value
                                val target = current.webdavProfiles.firstOrNull { it.id == current.selectedWebDavProfileId }
                                if (target == null) {
                                    repository.postMessage(strings.format("settings.saveFailed", strings["common.url"]))
                                    return@OutlinedButton
                                }
                                webdavBusy = true
                                scope.launch {
                                    repository.backupToWebDav(target)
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
                    }
                    SettingAnchor("backup.restoreWebdav", focusAnchor, Modifier.weight(1f)) {
                        OutlinedButton(
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !webdavBusy,
                            onClick = {
                                val current = repository.settings.value
                                val target = current.webdavProfiles.firstOrNull { it.id == current.selectedWebDavProfileId }
                                if (target == null) {
                                    repository.postMessage(strings.format("settings.saveFailed", strings["common.url"]))
                                    return@OutlinedButton
                                }
                                webdavBusy = true
                                scope.launch {
                                    repository.restoreFromWebDav(target)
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
                }
                Text(
                    text = strings["settings.webdavHint"],
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (addingWebDav) WebDavProfileDialog(
                profile = null,
                onDismiss = { addingWebDav = false },
                onSave = { profile ->
                    update { it.copy(webdavProfiles = it.webdavProfiles + profile, selectedWebDavProfileId = profile.id) }
                    addingWebDav = false
                },
            )
            editingWebDav?.let { profile -> WebDavProfileDialog(
                profile = profile,
                onDismiss = { editingWebDav = null },
                onSave = { edited ->
                    update { current -> current.copy(webdavProfiles = current.webdavProfiles.map { if (it.id == edited.id) edited else it }) }
                    editingWebDav = null
                },
            ) }

            // ----------------------------------------------------- advanced
            if (page == "settings.advanced") SectionCard {
                SettingAnchor("advanced.reloadCore", focusAnchor) {
                    ClickRow(
                        title = strings["settings.reloadCore"],
                        subtitle = strings["settings.reloadCoreHint"],
                        onClick = {
                            scope.launch {
                                if (controller.reloadConfig()) repository.postMessage(strings["settings.reloaded"])
                            }
                        },
                    )
                }
            }

            // ----------------------------------------------------- about
            if (page == "settings.about") {
                SectionCard(contentSpacing = 14.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AboutAppIcon()
                        Spacer(Modifier.width(14.dp))
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = "Lclash",
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                            )
                            SettingAnchor("about.version", focusAnchor) {
                                Text(
                                    text = strings.format(
                                        "settings.versionValue",
                                        "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                                    ),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                    Text(
                        text = strings["settings.aboutDesc"],
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                    SettingAnchor("about.coreArch", focusAnchor) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = strings["settings.coreArch"],
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = strings["settings.coreArchValue"],
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }
                SectionCard(title = strings["tools.more"], contentSpacing = 0.dp) {
                    AboutLinkRow(
                        left = {
                            AboutLinkTile(
                                title = "GitHub Releases",
                                icon = Icons.Rounded.Star,
                                onClick = { openLink(UpdateChecker.RELEASES_URL) },
                            )
                        },
                        right = {
                            AboutLinkTile(
                                title = if (checkingUpdate) strings["settings.checkingUpdate"] else strings["settings.checkUpdate"],
                                icon = Icons.Rounded.Refresh,
                                external = false,
                                onClick = {
                                    if (!checkingUpdate) {
                                        checkingUpdate = true
                                        scope.launch {
                                            val latest = withContext(Dispatchers.IO) { UpdateChecker.latestVersion() }
                                            checkingUpdate = false
                                            repository.postMessage(
                                                when {
                                                    latest == null -> strings["settings.checkUpdateFailed"]
                                                    UpdateChecker.isNewer(latest) -> strings.format("settings.updateAvailable", latest)
                                                    else -> strings["settings.upToDate"]
                                                },
                                            )
                                        }
                                    }
                                },
                            )
                        },
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 14.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                    )
                    AboutLinkRow(
                        left = {
                            AboutLinkTile(
                                title = strings["settings.aboutRepo"],
                                icon = Icons.Rounded.Code,
                                onClick = { openLink(UpdateChecker.REPO_URL) },
                            )
                        },
                        right = {
                            AboutLinkTile(
                                title = strings["settings.aboutIssues"],
                                icon = Icons.Rounded.BugReport,
                                onClick = { openLink(UpdateChecker.ISSUES_URL) },
                            )
                        },
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 14.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                    )
                    AboutLinkRow(
                        left = {
                            AboutLinkTile(
                                prefix = strings["settings.aboutBasedOn"],
                                title = "FlClash",
                                icon = Icons.Rounded.AutoAwesome,
                                onClick = { openLink(UpdateChecker.FLCLASH_URL) },
                            )
                        },
                        right = {
                            AboutLinkTile(
                                prefix = strings["settings.aboutPoweredBy"],
                                title = "Mihomo",
                                icon = Icons.Rounded.Memory,
                                onClick = { openLink(UpdateChecker.MIHOMO_URL) },
                            )
                        },
                    )
                }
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
                if (port != null && port in 1..65535 && port != settings.externalControllerPort) {
                    update { it.copy(mixedPort = port) }
                    reloadCore()
                } else if (port == settings.externalControllerPort) {
                    repository.postMessage(strings["settings.portConflict"])
                } else {
                    repository.postMessage(strings.format("settings.saveFailed", strings["settings.mixedPort"]))
                }
            },
        )
    }

    if (editingControllerPort) {
        TextInputDialog(
            title = strings["settings.externalControllerPort"],
            initial = settings.externalControllerPort.toString(),
            label = strings["settings.externalControllerPort"],
            numeric = true,
            onDismiss = { editingControllerPort = false },
            onConfirm = { input ->
                editingControllerPort = false
                val port = input.toIntOrNull()
                if (port != null && port in 1..65535 && port != settings.mixedPort) {
                    update { it.copy(externalControllerPort = port) }
                    if (settings.externalControllerEnabled) reloadCore()
                } else if (port == settings.mixedPort) {
                    repository.postMessage(strings["settings.portConflict"])
                } else {
                    repository.postMessage(strings.format("settings.saveFailed", strings["settings.externalControllerPort"]))
                }
            },
        )
    }

    if (editingSecret) {
        TextInputDialog(
            title = strings["settings.controllerSecret"],
            initial = settings.externalControllerSecret,
            label = strings["settings.controllerSecret"],
            onDismiss = { editingSecret = false },
            onConfirm = { input ->
                editingSecret = false
                update { it.copy(externalControllerSecret = input.trim()) }
                if (settings.externalControllerEnabled) reloadCore()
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

    if (editingGeoMirror) {
        GeoMirrorPresetDialog(
            current = geoPreset,
            onDismiss = { editingGeoMirror = false },
            onSelect = { selected ->
                editingGeoMirror = false
                update { it.withGeoUrls(selected.urls) }
                reloadCore()
            },
        )
    }

    if (editingGeoInterval) {
        GeoIntervalDialog(
            initial = settings.geoAutoUpdateInterval,
            onDismiss = { editingGeoInterval = false },
            onConfirm = { value ->
                editingGeoInterval = false
                update { it.copy(geoAutoUpdateInterval = value) }
                reloadCore()
            },
        )
    }

    editingGeoUrl?.let { resource ->
        GeoUrlDialog(
            resource = resource,
            initial = settings.geoUrl(resource),
            onDismiss = { editingGeoUrl = null },
            onConfirm = { url ->
                editingGeoUrl = null
                update { it.withGeoUrl(resource, url) }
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
                onClick = { if (value != selected) onSelect(value) },
                label = { Text(label) },
                shape = MaterialTheme.shapes.small,
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
                border = FilterChipDefaults.filterChipBorder(
                    enabled = true,
                    selected = selected == value,
                    borderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                    selectedBorderColor = MaterialTheme.colorScheme.primary,
                    selectedBorderWidth = 1.dp,
                ),
            )
        }
    }
}

@Composable
private fun WebDavConnectivityIndicator(connected: Boolean?, strings: Strings) {
    when (connected) {
        null -> CircularProgressIndicator(modifier = Modifier.size(12.dp), strokeWidth = 1.5.dp)
        else -> Box(
            modifier = Modifier
                .size(12.dp)
                .clip(CircleShape)
                .background(if (connected) Color(0xFF4CAF50) else MaterialTheme.colorScheme.error)
                .semantics {
                    contentDescription = strings[if (connected) "settings.webdavConnected" else "settings.webdavFailed"]
                },
        )
    }
}

@Composable
private fun WebDavProfileDialog(
    profile: WebDavProfile?,
    onDismiss: () -> Unit,
    onSave: (WebDavProfile) -> Unit,
) {
    val strings = LocalStrings.current
    var name by remember(profile?.id) { mutableStateOf(profile?.name.orEmpty()) }
    var url by remember(profile?.id) { mutableStateOf(profile?.url.orEmpty()) }
    var user by remember(profile?.id) { mutableStateOf(profile?.user.orEmpty()) }
    var password by remember(profile?.id) { mutableStateOf(profile?.password.orEmpty()) }
    var path by remember(profile?.id) { mutableStateOf(profile?.path ?: "lclash/backup.zip") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(strings[if (profile == null) "settings.addWebdav" else "common.edit"]) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text(strings["settings.webdavName"]) }, singleLine = true)
                OutlinedTextField(url, { url = it }, label = { Text(strings["settings.webdavUrl"]) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                OutlinedTextField(user, { user = it }, label = { Text(strings["settings.webdavUser"]) }, singleLine = true)
                OutlinedTextField(password, { password = it }, label = { Text(strings["settings.webdavPassword"]) }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                OutlinedTextField(path, { path = it }, label = { Text(strings["settings.webdavPath"]) }, singleLine = true)
            }
        },
        confirmButton = {
            TextButton(
                enabled = url.startsWith("https://", true) || url.startsWith("http://", true),
                onClick = {
                    onSave(WebDavProfile(
                        id = profile?.id ?: java.util.UUID.randomUUID().toString(),
                        name = name.trim().ifBlank { url.trim().substringAfterLast('/').ifBlank { url.trim() } },
                        url = url.trim(),
                        user = user.trim(),
                        password = password,
                        path = path.trim().ifBlank { "lclash/backup.zip" },
                    ))
                },
            ) { Text(strings["common.save"]) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(strings["common.cancel"]) } },
    )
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

@Composable
private fun GeoResourceItem(
    resource: GeoResource,
    url: String,
    file: GeoFileInfo,
    updating: Boolean,
    enabled: Boolean,
    onEdit: () -> Unit,
    onSync: () -> Unit,
    strings: Strings,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
    ) {
        Text(
            text = resource.coreType,
            style = MaterialTheme.typography.bodyLarge,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = geoFileDescription(file, strings),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = url,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AssistChip(
                onClick = onEdit,
                enabled = enabled,
                label = { Text(strings["common.edit"]) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = null,
                        modifier = Modifier.size(AssistChipDefaults.IconSize),
                    )
                },
            )
            if (updating) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = strings["geo.sync"],
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                AssistChip(
                    onClick = onSync,
                    enabled = enabled,
                    label = { Text(strings["geo.sync"]) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Sync,
                            contentDescription = null,
                            modifier = Modifier.size(AssistChipDefaults.IconSize),
                        )
                    },
                )
            }
        }
    }
}

@Composable
private fun GeoMirrorPresetDialog(
    current: GeoMirrorPreset?,
    onDismiss: () -> Unit,
    onSelect: (GeoMirrorPreset) -> Unit,
) {
    val strings = LocalStrings.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(strings["geo.mirrorPreset"]) },
        text = {
            Column(Modifier.fillMaxWidth()) {
                GEO_MIRROR_PRESETS.forEach { preset ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(preset) }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = current?.id == preset.id,
                            onClick = { onSelect(preset) },
                        )
                        Text(
                            text = preset.name,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onDismiss() }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(
                        selected = current == null,
                        onClick = { onDismiss() },
                    )
                    Text(
                        text = strings["geo.custom"],
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(strings["common.close"]) }
        },
    )
}

@Composable
private fun GeoIntervalDialog(
    initial: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
) {
    val strings = LocalStrings.current
    var value by remember { mutableStateOf(initial.toString()) }
    val label = strings["geo.autoUpdateInterval"]
    val error: String? = when {
        value.isBlank() -> strings.format("geo.emptyTip", label)
        value.toIntOrNull() == null -> strings.format("geo.numberTip", label)
        (value.toIntOrNull() ?: 0) <= 0 -> strings["geo.autoUpdateIntervalTip"]
        else -> null
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(label) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { input -> value = input.filter { it.isDigit() }.take(6) },
                label = { Text(label) },
                suffix = { Text(strings["geo.hours"]) },
                singleLine = true,
                isError = error != null,
                supportingText = { if (error != null) Text(error) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                enabled = error == null,
                onClick = { error?.let { return@TextButton }; onConfirm(value.toInt()) },
            ) { Text(strings["common.save"]) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(strings["common.cancel"]) }
        },
    )
}

@Composable
private fun GeoUrlDialog(
    resource: GeoResource,
    initial: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    val strings = LocalStrings.current
    var value by remember(resource, initial) { mutableStateOf(initial) }
    val label = strings.format("geo.editUrl", resource.coreType)
    val trimmed = value.trim()
    val error: String? = when {
        trimmed.isEmpty() -> strings.format("geo.emptyTip", label)
        !isValidGeoUrl(trimmed) -> strings.format("geo.urlTip", label)
        else -> null
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(label) },
        text = {
            Column(Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it.take(2048) },
                    label = { Text(strings["common.url"]) },
                    singleLine = true,
                    isError = error != null,
                    supportingText = { if (error != null) Text(error) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth(),
                )
                TextButton(
                    onClick = { value = resource.defaultUrl },
                    modifier = Modifier.align(Alignment.End),
                ) { Text(strings["geo.reset"]) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = error == null,
                onClick = { error?.let { return@TextButton }; onConfirm(trimmed) },
            ) { Text(strings["common.save"]) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(strings["common.cancel"]) }
        },
    )
}

private fun isValidGeoUrl(value: String): Boolean {
    val uri = runCatching { android.net.Uri.parse(value) }.getOrNull() ?: return false
    val scheme = uri.scheme?.lowercase()
    return (scheme == "http" || scheme == "https") && !uri.host.isNullOrBlank()
}

private fun geoFileDescription(file: GeoFileInfo, strings: Strings): String {
    if (!file.exists) return strings["geo.notDownloaded"]
    return "${formatBytes(file.size)}  ·  ${geoRelativeTime(file.lastModified, strings)}"
}

private fun geoRelativeTime(timestamp: Long?, strings: Strings): String {
    if (timestamp == null || timestamp <= 0L) return strings["common.unknown"]
    val diff = (System.currentTimeMillis() - timestamp).coerceAtLeast(0L)
    val minutes = diff / 60_000L
    if (minutes < 1L) return strings["geo.justNow"]
    val hours = minutes / 60L
    if (hours < 1L) return strings.format("geo.minutesAgo", minutes)
    val days = hours / 24L
    if (days < 1L) return strings.format("geo.hoursAgo", hours)
    if (days < 30L) return strings.format("geo.daysAgo", days)
    if (days < 365L) return strings.format("geo.monthsAgo", days / 30L)
    return strings.format("geo.yearsAgo", days / 365L)
}

@Composable
private fun AboutAppIcon() {
    Box(
        modifier = Modifier
            .size(56.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFFFFE321)),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = painterResource(R.drawable.ic_launcher_foreground),
            contentDescription = null,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(scaleX = 1.25f, scaleY = 1.25f),
        )
    }
}

@Composable
private fun AboutLinkRow(
    left: @Composable () -> Unit,
    right: @Composable () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f)) { left() }
        VerticalDivider(
            modifier = Modifier
                .padding(vertical = 10.dp)
                .fillMaxHeight(),
            thickness = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
        )
        Box(Modifier.weight(1f)) { right() }
    }
}

@Composable
private fun AboutLinkTile(
    title: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    prefix: String? = null,
    external: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AppIconBadge(
                icon = icon,
                size = 34.dp,
                containerColor = colors.primary.copy(alpha = 0.12f),
                contentColor = colors.primary,
            )
            Spacer(Modifier.weight(1f))
            Icon(
                imageVector = if (external) Icons.Rounded.OpenInNew else Icons.AutoMirrored.Rounded.ArrowForward,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = colors.onSurfaceVariant.copy(alpha = 0.55f),
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = buildAnnotatedString {
                if (prefix != null) {
                    withStyle(
                        SpanStyle(
                            color = colors.onSurfaceVariant,
                            fontSize = MaterialTheme.typography.labelSmall.fontSize,
                        ),
                    ) {
                        append(prefix)
                    }
                    append(" ")
                }
                append(title)
            },
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
