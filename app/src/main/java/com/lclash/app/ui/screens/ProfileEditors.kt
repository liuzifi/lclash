package com.lclash.app.ui.screens

import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.view.WindowManager
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.lclash.app.AppGraph
import com.lclash.app.data.Profile
import com.lclash.app.data.RuleItem
import com.lclash.app.data.ScriptItem
import com.lclash.app.ui.LocalStrings
import com.lclash.app.ui.components.ScreenHeader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch

@Composable
internal fun ProfilePage(title: String, back: () -> Unit, actions: @Composable RowScope.() -> Unit, body: @Composable ColumnScope.() -> Unit) {
    Dialog(
        onDismissRequest = back,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val dialogWindow = (LocalView.current.parent as? DialogWindowProvider)?.window
        val lightSystemBars = MaterialTheme.colorScheme.background.luminance() > 0.5f
        SideEffect {
            dialogWindow?.let { window ->
                window.attributes = window.attributes.apply {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                    }
                }
                window.setLayout(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT,
                )
                window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
                @Suppress("DEPRECATION")
                window.clearFlags(
                    WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS or
                        WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION,
                )
                window.setBackgroundDrawable(ColorDrawable(android.graphics.Color.TRANSPARENT))
                WindowCompat.setDecorFitsSystemWindows(window, false)
                @Suppress("DEPRECATION")
                window.statusBarColor = android.graphics.Color.TRANSPARENT
                @Suppress("DEPRECATION")
                window.navigationBarColor = android.graphics.Color.TRANSPARENT
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    @Suppress("DEPRECATION")
                    window.isStatusBarContrastEnforced = false
                    @Suppress("DEPRECATION")
                    window.isNavigationBarContrastEnforced = false
                }
                WindowInsetsControllerCompat(window, window.decorView).apply {
                    isAppearanceLightStatusBars = lightSystemBars
                    isAppearanceLightNavigationBars = lightSystemBars
                }
            }
        }
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
                ScreenHeader(title, onBack = back, actions = actions)
                body()
            }
        }
    }
}

@Composable
internal fun ProfileSortDialog(
    profiles: List<Profile>,
    scope: CoroutineScope,
    onDismiss: () -> Unit,
    onSave: suspend (List<Long>) -> Result<Unit>,
) {
    val s = LocalStrings.current
    var rows by remember { mutableStateOf(profiles) }
    var persisted by remember { mutableStateOf(profiles) }
    var saving by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val requests = remember { Channel<Unit>(Channel.CONFLATED) }
    // Save outside dialog lifecycle so closing right after a drag never loses its order.
    DisposableEffect(scope) {
        scope.launch {
            while (true) {
                requests.receiveCatching().getOrNull() ?: break
                saving = true
                failed = false
                val snapshot = rows
                val result = onSave(snapshot.map { it.id })
                if (result.isSuccess) {
                    persisted = snapshot
                } else {
                    rows = persisted
                    failed = true
                }
                saving = false
            }
        }
        onDispose { requests.close() }
    }
    fun move(id: Long, to: Int) {
        val from = rows.indexOfFirst { it.id == id }
        if (from < 0 || from == to || to !in rows.indices) return
        rows = rows.toMutableList().apply { add(to, removeAt(from)) }
        failed = false
        requests.trySend(Unit)
    }
    ProfilePage(s["profiles.sort"], onDismiss, {
        if (saving) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
    }) {
        Text(s["profiles.sortHint"], Modifier.padding(horizontal = 16.dp, vertical = 12.dp), style = MaterialTheme.typography.bodySmall)
        if (failed) Text(s["profiles.sortFailed"], Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall)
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
