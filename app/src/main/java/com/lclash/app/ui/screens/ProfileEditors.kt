package com.lclash.app.ui.screens

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.lclash.app.AppGraph
import com.lclash.app.data.Profile
import com.lclash.app.data.RuleItem
import com.lclash.app.data.ScriptItem
import com.lclash.app.ui.LocalStrings
import com.lclash.app.ui.components.ScreenHeader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
private fun ProfilePage(title: String, back: () -> Unit, actions: @Composable RowScope.() -> Unit, body: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = back, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().imePadding()) {
                ScreenHeader(title, onBack = back, actions = actions)
                body()
            }
        }
    }
}

@Composable
internal fun ProfileSortDialog(profiles: List<Profile>, onDismiss: () -> Unit, onSave: (List<Long>) -> Unit) {
    val s = LocalStrings.current
    var rows by remember { mutableStateOf(profiles) }
    fun move(id: Long, to: Int) {
        val from = rows.indexOfFirst { it.id == id }
        if (from < 0 || from == to || to !in rows.indices) return
        rows = rows.toMutableList().apply { add(to, removeAt(from)) }
    }
    ProfilePage(s["profiles.sort"], onDismiss, {
        TextButton(onClick = { onSave(rows.map { it.id }) }) { Text(s["common.save"]) }
    }) {
        Text(s["profiles.sortHint"], Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall)
        LazyColumn {
            items(rows, key = { it.id }) { p ->
                Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(p.label, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    IconButton(onClick = { move(p.id, 0) }) { Icon(Icons.Rounded.VerticalAlignTop, s["profiles.top"]) }
                    IconButton(onClick = { move(p.id, rows.lastIndex) }) { Icon(Icons.Rounded.VerticalAlignBottom, s["profiles.bottom"]) }
                    Icon(Icons.Rounded.DragHandle, s["profiles.drag"], Modifier.size(48.dp).pointerInput(p.id) {
                        val step = 64.dp.toPx()
                        var delta = 0f
                        detectDragGesturesAfterLongPress(onDragStart = { delta = 0f }) { change, amount ->
                            change.consume()
                            delta += amount.y
                            val n = (delta / step).toInt()
                            if (n != 0) {
                                move(p.id, (rows.indexOfFirst { it.id == p.id } + n).coerceIn(rows.indices))
                                delta -= n * step
                            }
                        }
                    }.padding(12.dp))
                }
            }
        }
    }
}

@Composable
internal fun ProfileFileDialog(profile: Profile, editing: Boolean, onDismiss: () -> Unit, onSaved: () -> Unit) {
    val repo = AppGraph.repository
    val s = LocalStrings.current
    val scope = rememberCoroutineScope()
    var effective by remember { mutableStateOf(!editing) }
    var original by remember { mutableStateOf<String?>(null) }
    var text by remember { mutableStateOf("") }
    var failure by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var discard by remember { mutableStateOf(false) }
    LaunchedEffect(profile.id, effective) {
        original = null
        failure = false
        runCatching {
            if (effective) repo.buildEffectiveConfig(profile.id, preview = true)
            else withContext(Dispatchers.IO) { repo.profileContent(profile.id) }
        }.onSuccess { original = it; text = it }.onFailure { failure = true }
    }
    val back: () -> Unit = {
        if (!saving) {
            if (editing && original != null && original != text) discard = true else onDismiss()
        }
    }
    ProfilePage(profile.label, back, {
        if (editing) TextButton(enabled = !saving && original != null && text.isNotBlank() && text != original, onClick = {
            saving = true
            scope.launch {
                repo.updateProfileContent(profile.id, text, requireNotNull(original))
                    .onSuccess { onSaved() }.onFailure { failure = true }
                saving = false
            }
        }) { Text(s["common.save"]) }
    }) {
        if (!editing) Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(!effective, { effective = false }, { Text(s["profiles.raw"]) })
            FilterChip(effective, { effective = true }, { Text(s["profiles.effective"]) })
        }
        if (editing && profile.isRemote) Text(s["profiles.remoteEdit"], Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall)
        if (failure) Text(s["profiles.invalid"], Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error)
        if (saving || original == null && !failure) LinearProgressIndicator(Modifier.fillMaxWidth())
        val style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
        if (original != null) {
            if (editing) OutlinedTextField(text, { text = it; failure = false }, Modifier.fillMaxSize().padding(12.dp), readOnly = saving, textStyle = style)
            else {
                val lines = remember(text) { text.lines() }
                SelectionContainer {
                    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp)) {
                        items(lines) { line -> Text(line, style = style) }
                    }
                }
            }
        }
        if (discard) AlertDialog(onDismissRequest = { discard = false }, title = { Text(s["profiles.unsaved"]) },
            confirmButton = { TextButton(onClick = onDismiss) { Text(s["profiles.discard"]) } },
            dismissButton = { TextButton(onClick = { discard = false }) { Text(s["common.cancel"]) } })
    }
}

@Composable
internal fun ProfileOverwriteDialog(profile: Profile, scripts: List<ScriptItem>, onDismiss: () -> Unit,
    onPreview: () -> Unit, onScript: () -> Unit, onSaved: () -> Unit) {
    val s = LocalStrings.current
    val repo = AppGraph.repository
    val scope = rememberCoroutineScope()
    var mode by remember { mutableStateOf(profile.overwriteType.takeIf { it == "script" || it == "custom" } ?: "standard") }
    var patch by remember { mutableStateOf(profile.customPatch) }
    var rules by remember { mutableStateOf(emptyList<RuleItem>()) }
    var content by remember { mutableStateOf("") }
    var target by remember { mutableStateOf("DIRECT") }
    var failure by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<RuleItem?>(null) }
    LaunchedEffect(profile.id) { rules = repo.profileRules(profile.id) }
    fun runChange(done: () -> Unit, action: suspend () -> Result<Unit>) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                failure = action().isFailure
                if (!failure) {
                    rules = repo.profileRules(profile.id)
                    onSaved()
                    done()
                }
            } finally { busy = false }
        }
    }
    fun apply(done: () -> Unit) {
        if (mode == "script") {
            if (profile.scriptId == null) onScript() else done()
        } else runChange(done) { repo.setOverride(profile.id, mode, patch) }
    }
    ProfilePage(s["profiles.overwrite"], onDismiss, {
        TextButton(enabled = !busy && mode == (profile.overwriteType.takeIf { it == "script" || it == "custom" } ?: "standard") && patch == profile.customPatch,
            onClick = onPreview) { Text(s["profiles.preview"]) }
        Button(enabled = !busy, onClick = { apply(onDismiss) }) { Text(s["common.save"]) }
    }) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(profile.label, style = MaterialTheme.typography.titleMedium)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for ((name, icon) in listOf("standard" to Icons.Rounded.Stars, "script" to Icons.Rounded.Rocket, "custom" to Icons.Rounded.DashboardCustomize)) {
                    FilterChip(mode == name, { mode = name; failure = false }, { Text(s["profiles.$name"]) }, leadingIcon = { Icon(icon, null) })
                }
            }
            if (failure) Text(s["profiles.invalid"], color = MaterialTheme.colorScheme.error)
            when (mode) {
                "script" -> {
                    Text(s["scripts.hint"])
                    OutlinedButton(onClick = onScript) { Text(scripts.find { it.id == profile.scriptId }?.label ?: s["profiles.assignScript"]) }
                }
                "custom" -> {
                    Text(s["profiles.modeHint"], style = MaterialTheme.typography.bodySmall)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (key in listOf("rules", "proxies", "proxy-groups", "proxy-providers", "rule-providers")) {
                            AssistChip(onClick = { patch = patch.trimEnd() + "\n$key: " + if (key.endsWith("providers")) "{}\n" else "[]\n" }, label = { Text(key) })
                        }
                    }
                    OutlinedTextField(patch, { patch = it }, Modifier.fillMaxWidth(), minLines = 10, label = { Text("YAML") })
                }
                else -> {
                    Text(s["profiles.manageRules"], style = MaterialTheme.typography.titleMedium)
                    OutlinedTextField(content, { content = it }, Modifier.fillMaxWidth(), label = { Text(s["rules.content"]) }, singleLine = true)
                    OutlinedTextField(target, { target = it }, Modifier.fillMaxWidth(), label = { Text(s["rules.target"]) }, singleLine = true)
                    Button(enabled = !busy && content.isNotBlank() && target.isNotBlank(), onClick = {
                        runChange({ content = "" }) { repo.addRule(content, target, targetProfileId = profile.id) }
                    }) { Text(s["rules.add"]) }
                    for (rule in rules) Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(rule.asRuleLine(), Modifier.weight(1f))
                        if (rule.profileId == profile.id) IconButton(onClick = { deleting = rule }) { Icon(Icons.Rounded.Delete, s["common.delete"]) }
                    }
                }
            }
        }
        deleting?.let { rule -> AlertDialog(onDismissRequest = { deleting = null }, title = { Text(s["rules.deleteConfirm"]) },
            text = { Text(rule.asRuleLine()) }, confirmButton = { TextButton(onClick = {
                deleting = null
                runChange({}) { repo.deleteRule(rule.id) }
            }) { Text(s["common.delete"]) } }, dismissButton = { TextButton(onClick = { deleting = null }) { Text(s["common.cancel"]) } }) }
    }
}
