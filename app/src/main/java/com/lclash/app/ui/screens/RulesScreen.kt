package com.lclash.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lclash.app.AppGraph
import com.lclash.app.data.RuleItem
import com.lclash.app.ui.LocalStrings
import com.lclash.app.ui.components.ScreenHeader
import kotlinx.coroutines.launch

@Composable
fun RulesScreen(onBack: () -> Unit) {
    val strings = LocalStrings.current
    val repository = AppGraph.repository
    val controller = AppGraph.controller
    val scope = rememberCoroutineScope()

    val rules by repository.rules.collectAsStateWithLifecycle()
    val profiles by repository.profiles.collectAsStateWithLifecycle()
    val settings by repository.settings.collectAsStateWithLifecycle()
    val activeProfile = profiles.firstOrNull { it.id == settings.activeProfileId } ?: profiles.firstOrNull()

    var adding by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<RuleItem?>(null) }

    Column(modifier = Modifier.fillMaxSize()) {
        ScreenHeader(
            title = strings["rules.title"],
            subtitle = activeProfile?.let { strings.format("rules.appliesTo", it.label) },
            onBack = onBack,
            actions = {
                IconButton(onClick = { adding = true }) {
                    Icon(Icons.Rounded.Add, contentDescription = strings["rules.add"])
                }
            },
        )
        Text(
            text = strings["rules.hint"],
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )

        if (rules.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = strings["rules.empty"],
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(rules, key = { it.id }) { rule ->
                    ElevatedCard(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.elevatedCardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        ),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = rule.asRuleLine(),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Medium,
                                )
                                Text(
                                    text = rule.scene,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(onClick = { deleting = rule }) {
                                Icon(Icons.Rounded.Delete, contentDescription = strings["common.delete"])
                            }
                        }
                    }
                }
            }
        }
    }

    if (adding) {
        AddRuleDialog(
            onDismiss = { adding = false },
            onAdded = {
                adding = false
                repository.postMessage(strings["rules.saved"])
                scope.launch { controller.reloadConfig() }
            },
        )
    }

    deleting?.let { rule ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(strings["rules.deleteConfirm"]) },
            text = { Text(strings.format("rules.deleteConfirmMessage", rule.asRuleLine())) },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    scope.launch {
                        repository.deleteRule(rule.id)
                            .onSuccess { controller.reloadConfig() }
                            .onFailure { repository.postMessage(it.message ?: "error") }
                    }
                }) {
                    Text(strings["common.delete"], color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) { Text(strings["common.cancel"]) }
            },
        )
    }
}

@Composable
private fun AddRuleDialog(
    onDismiss: () -> Unit,
    onAdded: () -> Unit,
) {
    val strings = LocalStrings.current
    val repository = AppGraph.repository
    val scope = rememberCoroutineScope()

    var content by remember { mutableStateOf("") }
    var target by remember { mutableStateOf("DIRECT") }
    var noResolve by remember { mutableStateOf(false) }
    var src by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.padding(horizontal = 16.dp),
        title = { Text(strings["rules.add"]) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = content,
                    onValueChange = { content = it },
                    label = { Text(strings["rules.content"]) },
                    placeholder = { Text(strings["rules.contentHint"]) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                )
                OutlinedTextField(
                    value = target,
                    onValueChange = { target = it },
                    label = { Text(strings["rules.target"]) },
                    placeholder = { Text(strings["rules.targetHint"]) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = strings["rules.noResolve"],
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(checked = noResolve, onCheckedChange = { noResolve = it })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = strings["rules.src"],
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(checked = src, onCheckedChange = { src = it })
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !saving,
                onClick = {
                    if (content.isBlank()) {
                        repository.postMessage(strings["profiles.contentRequired"])
                        return@TextButton
                    }
                    saving = true
                    scope.launch {
                        repository.addRule(
                            content = content,
                            target = target,
                            noResolve = noResolve,
                            src = src,
                        ).onSuccess { onAdded() }
                            .onFailure { repository.postMessage(it.message ?: "error") }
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
