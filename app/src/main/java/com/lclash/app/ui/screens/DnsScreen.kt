package com.lclash.app.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lclash.app.AppGraph
import com.lclash.app.data.AppSettings
import com.lclash.app.ui.LocalStrings
import com.lclash.app.ui.components.ClickRow
import com.lclash.app.ui.components.ScreenHeader
import com.lclash.app.ui.components.SectionCard
import com.lclash.app.ui.components.SettingAnchor
import com.lclash.app.ui.components.SwitchRow
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun DnsScreen(onBack: () -> Unit, focusAnchor: String? = null) {
    val strings = LocalStrings.current
    val repository = AppGraph.repository
    val controller = AppGraph.controller
    val scope = rememberCoroutineScope()
    val settings by repository.settings.collectAsStateWithLifecycle()
    var editingFakeIpRange by remember { mutableStateOf(false) }
    var firstEffect by remember { mutableStateOf(true) }

    fun update(reload: Boolean = true, transform: (AppSettings) -> AppSettings) {
        repository.updateSettings(transform)
        if (reload) scope.launch { controller.reloadConfig() }
    }

    // Debounce core reloads for text edits (nameserver lists, range).
    LaunchedEffect(
        settings.dnsNameserver,
        settings.dnsDefaultNameserver,
        settings.dnsFallback,
        settings.dnsProxyServerNameserver,
        settings.dnsFakeIpFilter,
        settings.dnsFakeIpRange,
    ) {
        if (firstEffect) {
            firstEffect = false
            return@LaunchedEffect
        }
        delay(900L)
        runCatching { controller.reloadConfig() }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        ScreenHeader(
            title = strings["dns.title"],
            subtitle = strings["dns.hint"],
            onBack = onBack,
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SectionCard(title = strings["dns.override"]) {
                SettingAnchor("dns.override", focusAnchor) {
                    SwitchRow(
                        title = strings["dns.override"],
                        subtitle = strings["dns.overrideHint"],
                        checked = settings.overrideDns,
                        onCheckedChange = { value -> update { it.copy(overrideDns = value) } },
                    )
                }
                if (!settings.overrideDns) {
                    Text(
                        text = strings["dns.notApplied"],
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            SectionCard(title = strings["dns.general"]) {
                SettingAnchor("dns.enable", focusAnchor) {
                    SwitchRow(
                        title = strings["dns.enable"],
                        subtitle = strings["dns.enableHint"],
                        checked = settings.dnsEnable,
                        onCheckedChange = { value -> update { it.copy(dnsEnable = value) } },
                    )
                }
                SettingAnchor("dns.ipv6", focusAnchor) {
                    SwitchRow(
                        title = strings["dns.ipv6"],
                        checked = settings.dnsIpv6,
                        onCheckedChange = { value -> update { it.copy(dnsIpv6 = value) } },
                    )
                }
                SettingAnchor("dns.preferH3", focusAnchor) {
                    SwitchRow(
                        title = strings["dns.preferH3"],
                        checked = settings.dnsPreferH3,
                        onCheckedChange = { value -> update { it.copy(dnsPreferH3 = value) } },
                    )
                }
                SettingAnchor("dns.useHosts", focusAnchor) {
                    SwitchRow(
                        title = strings["dns.useHosts"],
                        checked = settings.dnsUseHosts,
                        onCheckedChange = { value -> update { it.copy(dnsUseHosts = value) } },
                    )
                }
                SettingAnchor("dns.useSystemHosts", focusAnchor) {
                    SwitchRow(
                        title = strings["dns.useSystemHosts"],
                        checked = settings.dnsUseSystemHosts,
                        onCheckedChange = { value -> update { it.copy(dnsUseSystemHosts = value) } },
                    )
                }
                SettingAnchor("dns.respectRules", focusAnchor) {
                    SwitchRow(
                        title = strings["dns.respectRules"],
                        subtitle = strings["dns.respectRulesHint"],
                        checked = settings.dnsRespectRules,
                        onCheckedChange = { value -> update { it.copy(dnsRespectRules = value) } },
                    )
                }
                SettingAnchor("dns.mode", focusAnchor) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = strings["dns.mode"],
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            listOf("fake-ip" to strings["dns.modeFakeIp"], "redir-host" to strings["dns.modeRedirHost"]).forEach { (value, label) ->
                                FilterChip(
                                    selected = settings.dnsEnhancedMode == value,
                                    onClick = { update { it.copy(dnsEnhancedMode = value) } },
                                    label = { Text(label) },
                                )
                            }
                        }
                    }
                }
                SettingAnchor("dns.fakeIpRange", focusAnchor) {
                    ClickRow(
                        title = strings["dns.fakeIpRange"],
                        subtitle = settings.dnsFakeIpRange,
                        onClick = { editingFakeIpRange = true },
                    )
                }
            }

            SectionCard(title = strings["dns.nameservers"]) {
                Text(
                    text = strings["dns.nameserverHint"],
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                SettingAnchor("dns.nameserver", focusAnchor) {
                    LinesField(
                        label = strings["dns.nameserver"],
                        value = settings.dnsNameserver,
                        onValueChange = { value -> update(reload = false) { it.copy(dnsNameserver = value) } },
                    )
                }
                SettingAnchor("dns.defaultNameserver", focusAnchor) {
                    LinesField(
                        label = strings["dns.defaultNameserver"],
                        value = settings.dnsDefaultNameserver,
                        onValueChange = { value -> update(reload = false) { it.copy(dnsDefaultNameserver = value) } },
                    )
                }
                SettingAnchor("dns.fallback", focusAnchor) {
                    LinesField(
                        label = strings["dns.fallback"],
                        value = settings.dnsFallback,
                        onValueChange = { value -> update(reload = false) { it.copy(dnsFallback = value) } },
                    )
                }
                SettingAnchor("dns.proxyServerNameserver", focusAnchor) {
                    LinesField(
                        label = strings["dns.proxyServerNameserver"],
                        value = settings.dnsProxyServerNameserver,
                        onValueChange = { value -> update(reload = false) { it.copy(dnsProxyServerNameserver = value) } },
                    )
                }
                SettingAnchor("dns.fakeIpFilter", focusAnchor) {
                    LinesField(
                        label = strings["dns.fakeIpFilter"],
                        value = settings.dnsFakeIpFilter,
                        onValueChange = { value -> update(reload = false) { it.copy(dnsFakeIpFilter = value) } },
                    )
                }
            }

            SectionCard(title = strings["dns.systemDns"]) {
                SettingAnchor("dns.appendSystemDns", focusAnchor) {
                    SwitchRow(
                        title = strings["dns.appendSystemDns"],
                        subtitle = strings["dns.appendSystemDnsHint"],
                        checked = settings.appendSystemDns,
                        onCheckedChange = { value -> update { it.copy(appendSystemDns = value) } },
                    )
                }
            }

            SettingAnchor("dns.apply", focusAnchor) {
                OutlinedButton(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        scope.launch {
                            if (controller.reloadConfig()) repository.postMessage(strings["settings.reloaded"])
                        }
                    },
                ) {
                    Text(strings["dns.apply"])
                }
            }
        }
    }

    if (editingFakeIpRange) {
        var value by remember { mutableStateOf(settings.dnsFakeIpRange) }
        AlertDialog(
            onDismissRequest = { editingFakeIpRange = false },
            title = { Text(strings["dns.fakeIpRange"]) },
            text = {
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it },
                    singleLine = true,
                    label = { Text("198.18.0.1/16") },
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    editingFakeIpRange = false
                    val next = value.trim()
                    if (next.matches(Regex("^[0-9a-fA-F:./]+$"))) {
                        update { it.copy(dnsFakeIpRange = next) }
                    }
                }) { Text(strings["common.save"]) }
            },
            dismissButton = {
                TextButton(onClick = { editingFakeIpRange = false }) { Text(strings["common.cancel"]) }
            },
        )
    }
}

@Composable
private fun LinesField(
    label: String,
    value: List<String>,
    onValueChange: (List<String>) -> Unit,
) {
    var text by remember { mutableStateOf(value.joinToString("\n")) }
    LaunchedEffect(value) {
        val parsed = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (parsed != value) text = value.joinToString("\n")
    }
    OutlinedTextField(
        value = text,
        onValueChange = { next ->
            text = next
            onValueChange(next.lines().map { it.trim() }.filter { it.isNotEmpty() })
        },
        label = { Text(label) },
        minLines = 2,
        maxLines = 6,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        modifier = Modifier.fillMaxWidth(),
    )
}
