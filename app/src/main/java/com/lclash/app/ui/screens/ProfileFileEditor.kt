package com.lclash.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.automirrored.rounded.WrapText
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.lclash.app.AppGraph
import com.lclash.app.data.Profile
import com.lclash.app.ui.LocalStrings
import com.lclash.app.ui.PinyinSearch
import com.lclash.app.ui.theme.LocalAppFontScale
import com.lclash.app.ui.components.AppModalBottomSheet
import kotlinx.coroutines.*

@Composable
private fun FindPanel(text: String, editing: Boolean, close: () -> Unit,
    show: (List<IntRange>, Int) -> Unit, readText: () -> String, replace: (String, Int) -> Unit) {
    val s = LocalStrings.current
    val focus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    var expanded by remember { mutableStateOf(false) }
    var value by remember { mutableStateOf("") }
    var options by remember { mutableStateOf(FindOptions("", false, false)) }
    var resume by remember { mutableIntStateOf(0) }
    var results by remember(text, options) { mutableStateOf<List<IntRange>>(emptyList()) }
    var index by remember(text, options) { mutableIntStateOf(-1) }
    var invalid by remember(text, options) { mutableStateOf(false) }
    var busy by remember(text, options) { mutableStateOf(options.query.isNotEmpty()) }
    val writable by rememberUpdatedState(editing)
    LaunchedEffect(Unit) { focus.requestFocus() }
    fun select(i: Int) {
        index = i
        show(results, i)
    }
    LaunchedEffect(text, options) {
        show(emptyList(), -1)
        if (options.query.isEmpty()) return@LaunchedEffect
        delay(160)
        val search = options
        try {
            results = withContext(Dispatchers.Default) { search.matches(text) }
            if (results.isNotEmpty()) select(results.indexOfFirst { it.first >= resume }.coerceAtLeast(0))
        } catch (e: IllegalArgumentException) { invalid = true }
        catch (e: StackOverflowError) { invalid = true }
        finally { busy = false; resume = 0 }
    }
    val ready = !busy && results.isNotEmpty()
    fun next(step: Int) {
        if (ready) select((index + step + results.size) % results.size)
    }
    fun change(all: Boolean) {
        if (!ready || !editing) return
        val range = results[index]
        val search = options
        val replacement = value
        busy = true
        scope.launch {
            try {
                val current = readText()
                val updated = withContext(Dispatchers.Default) {
                    search.replace(current, replacement, if (all) null else range)
                }
                if (readText() != current || options != search || !writable) return@launch
                if (updated == current) next(1) else {
                    resume = if (all) 0 else range.last + 1 + (updated.length - current.length) + if (range.isEmpty()) 1 else 0
                    replace(updated, resume.coerceIn(0, updated.length))
                }
            } catch (e: Exception) {
                ensureActive()
                invalid = true
            } catch (e: StackOverflowError) { invalid = true }
            finally { busy = false }
        }
    }
    Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (editing) IconButton(onClick = { expanded = !expanded }) {
                Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, s["editor.replace"])
            }
            Text(when {
                invalid -> s["editor.badPattern"]
                busy -> s["editor.busy"]
                else -> "${index + 1}/${results.size}"
            }, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium,
                color = if (invalid) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
            IconButton(enabled = ready, onClick = { next(-1) }) { Icon(Icons.Rounded.KeyboardArrowUp, s["editor.prev"]) }
            IconButton(enabled = ready, onClick = { next(1) }) { Icon(Icons.Rounded.KeyboardArrowDown, s["editor.next"]) }
            IconButton(onClick = close) { Icon(Icons.Rounded.Close, s["common.close"]) }
        }
        OutlinedTextField(options.query, { options = options.copy(query = it) }, Modifier.fillMaxWidth().focusRequester(focus),
            placeholder = { Text(s["common.search"]) }, singleLine = true, isError = invalid,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { next(1) }),
            trailingIcon = {
                Row {
                    IconToggleButton(options.exact, { options = options.copy(exact = it) },
                        Modifier.semantics { contentDescription = s["editor.case"] }) { Text("Aa") }
                    IconToggleButton(options.regex, { options = options.copy(regex = it) },
                        Modifier.semantics { contentDescription = s["editor.regex"] }) { Text(".*") }
                }
            })
        if (expanded && editing) OutlinedTextField(value, { value = it; invalid = false }, Modifier.fillMaxWidth(),
            placeholder = { Text(s["editor.replace"]) }, singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { change(false) }),
            trailingIcon = {
                Row {
                    IconButton(enabled = ready, onClick = { change(false) }) { Icon(Icons.Rounded.Check, s["editor.replace"]) }
                    IconButton(enabled = ready, onClick = { change(true) }) { Icon(Icons.Rounded.SwapHoriz, s["editor.all"]) }
                }
            })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OutlineSheet(text: String, close: () -> Unit, jump: (Int) -> Unit) {
    val s = LocalStrings.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    val entries by produceState<List<OutlineEntry>?>(null, text) {
        value = withContext(Dispatchers.Default) { yamlOutline(text) }
    }
    val filtered = remember(entries, query) { entries?.filter { PinyinSearch.matches(it.title, query) } }
    fun select(offset: Int) {
        scope.launch {
            sheetState.hide()
            jump(offset)
        }
    }
    val colors = MaterialTheme.colorScheme
    AppModalBottomSheet(onDismissRequest = close, sheetState = sheetState, containerColor = colors.background) {
        Column(Modifier.fillMaxHeight(.7f).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Rounded.AccountTree, null, tint = colors.primary)
                Text(s["editor.outline"], Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, color = colors.onBackground)
                IconButton(onClick = close) { Icon(Icons.Rounded.Close, s["common.close"], tint = colors.onSurfaceVariant) }
            }
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                shape = MaterialTheme.shapes.small,
                leadingIcon = { Icon(Icons.Rounded.Search, null, tint = colors.primary) },
                placeholder = { Text(s["common.search"]) },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = colors.surfaceContainerLow, unfocusedContainerColor = colors.surfaceContainerLow,
                    focusedBorderColor = colors.primary, unfocusedBorderColor = colors.outlineVariant,
                    focusedTextColor = colors.onSurface, unfocusedTextColor = colors.onSurface,
                ))
            when {
                filtered == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                filtered.isEmpty() -> Text(s["common.noneFound"], Modifier.padding(16.dp), color = colors.onSurfaceVariant)
                else -> LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 16.dp)) {
                    items(filtered, key = { it.line }) { item ->
                        Surface(onClick = { select(item.offset) }, modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                            shape = MaterialTheme.shapes.small,
                            color = if (item.top) colors.primaryContainer else colors.surfaceContainerLow,
                            contentColor = if (item.top) colors.onPrimaryContainer else colors.onSurface) {
                            Row(Modifier.heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                if (!item.top && query.isBlank()) Spacer(Modifier.width(16.dp))
                                Text(item.title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    style = if (item.top) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium)
                                Text(item.line.toString(), Modifier.padding(start = 12.dp), style = MaterialTheme.typography.labelMedium,
                                    color = if (item.top) colors.onPrimaryContainer else colors.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}

// A separate projection keeps collapsed lines out of the editable buffer and undo history.
@Composable
private fun FoldedYaml(text: String, jump: (Int) -> Unit) {
    val s = LocalStrings.current
    val sections by produceState<List<OutlineEntry>?>(null, text) {
        value = withContext(Dispatchers.Default) { yamlOutline(text, false).filter { it.top } }
    }
    val expanded = remember { mutableStateMapOf<Int, Boolean>() }
    val rows = sections
    when {
        rows == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
        rows.isEmpty() -> Text(s["common.noneFound"], Modifier.padding(16.dp))
        else -> LazyColumn(Modifier.fillMaxSize()) {
            rows.forEachIndexed { i, section ->
                val open = expanded[i] == true
                item(key = section.offset) {
                    Row(Modifier.fillMaxWidth().clickable { expanded[i] = !open }, verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (open) Icons.Rounded.ExpandMore else Icons.Rounded.ChevronRight, null)
                        Text(section.title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                        TextButton(onClick = { jump(section.offset) }) { Text(s.format("editor.line", section.line)) }
                    }
                }
                if (open) {
                    val end = rows.getOrNull(i + 1)?.offset ?: text.length
                    val body = text.substring(section.offset, end).trimEnd('\n').split('\n')
                    var offset = section.offset
                    val starts = body.map { line -> offset.also { offset += line.length + 1 } }
                    items(body.size) { j ->
                        Text("${section.line + j}  ${body[j]}", Modifier.fillMaxWidth().clickable { jump(starts[j]) }.padding(8.dp),
                            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

@Composable
internal fun ProfileFileDialog(profile: Profile, editing: Boolean, onDismiss: () -> Unit, onSaved: () -> Unit) {
    var effective by remember(profile.id, editing) { mutableStateOf(!editing) }
    key(profile.id, editing, effective) {
        FileSession(profile, editing, effective, { effective = it }, onDismiss, onSaved)
    }
}

@Composable
private fun FileSession(profile: Profile, editing: Boolean, effective: Boolean, switch: (Boolean) -> Unit,
    onDismiss: () -> Unit, onSaved: () -> Unit) {
    val s = LocalStrings.current
    val context = LocalContext.current
    val repo = AppGraph.repository
    val scope = rememberCoroutineScope()
    val draft = remember { ProfileDraft(context, profile.id) }
    var original by remember { mutableStateOf<String?>(null) }
    var text by remember { mutableStateOf("") }
    var pending by remember { mutableStateOf<String?>(null) }
    var draftError by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var discard by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    var outline by remember { mutableStateOf(false) }
    var folded by remember { mutableStateOf(false) }
    var wrap by remember { mutableStateOf(true) }
    var view by remember { mutableStateOf<YamlCodeView?>(null) }
    val readText: () -> String = { view?.flushChanges(); text }
    var hits by remember { mutableStateOf<List<IntRange>>(emptyList()) }
    var current by remember { mutableIntStateOf(-1) }
    // Track dirtiness explicitly: comparing a large config string on every
    // recomposition makes typing and toolbar updates stutter on big profiles.
    var dirty by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        try {
            val base = if (effective) repo.buildEffectiveConfig(profile.id, preview = true)
                else withContext(Dispatchers.IO) { repo.profileContent(profile.id) }
            if (editing) pending = runCatching { draft.load(base) }.onFailure { draftError = true }.getOrNull()
            dirty = false
            text = base
            original = base
        } catch (e: Exception) {
            ensureActive()
            error = s["profiles.invalid"]
        }
    }
    LaunchedEffect(text, dirty, original, pending, saving) {
        if (!editing || original == null || pending != null || saving) return@LaunchedEffect
        if (dirty) delay(1500)
        try {
            draft.write(text.takeIf { dirty })
            draftError = false
        } catch (e: Exception) {
            ensureActive()
            draftError = true
        }
    }
    fun closeSearch() {
        searching = false
        hits = emptyList()
        current = -1
    }
    fun jump(offset: Int) {
        view?.flushChanges()
        folded = false
        closeSearch()
        view?.revealLine(offset)
    }
    fun finish(save: Boolean) {
        if (saving) return
        if (save) view?.flushChanges()
        val base = original ?: return
        val content = text
        saving = true
        scope.launch {
            try {
                if (save) repo.updateProfileContent(profile.id, content, base).getOrThrow()
                runCatching { draft.write(null) }.onFailure { draftError = true }
                if (save) onSaved() else onDismiss()
            } catch (e: Exception) {
                ensureActive()
                val line = Regex("""(?i)\bline\s+(\d+)""").findAll(e.message.orEmpty()).lastOrNull()
                    ?.groupValues?.get(1)?.toIntOrNull()
                error = s["profiles.invalid"]
                if (line != null) lineOffset(text, line)?.let {
                    error = s.format("editor.line", line) + " · " + s["profiles.invalid"]
                    jump(it)
                }
            } finally { saving = false }
        }
    }
    val back: () -> Unit = {
        when {
            saving -> Unit
            else -> {
                view?.flushChanges()
                when {
                    searching -> closeSearch()
                    folded -> folded = false
                    editing && dirty -> discard = true
                    else -> onDismiss()
                }
            }
        }
    }
    ProfilePage(profile.label, back, {
        val ready = view != null && !saving
        IconButton(enabled = ready, onClick = {
            view?.flushChanges()
            folded = false
            if (searching) closeSearch() else searching = true
        }) { Icon(Icons.Rounded.Search, s["common.search"]) }
        IconButton(enabled = ready, onClick = {
            view?.flushChanges()
            outline = true
        }) { Icon(Icons.Rounded.AccountTree, s["editor.outline"]) }
        if (editing) IconButton(enabled = ready && dirty && text.isNotBlank(), onClick = { finish(true) }) {
            Icon(Icons.Rounded.Save, s["common.save"])
        }
    }) {
        if (!searching) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (editing) {
                IconButton(enabled = !saving && !folded, onClick = { view?.onTextContextMenuItem(android.R.id.undo) }) {
                    Icon(Icons.AutoMirrored.Rounded.Undo, s["editor.undo"])
                }
                IconButton(enabled = !saving && !folded, onClick = { view?.onTextContextMenuItem(android.R.id.redo) }) {
                    Icon(Icons.AutoMirrored.Rounded.Redo, s["editor.redo"])
                }
            } else {
                FilterChip(!effective, { switch(false) }, { Text(s["profiles.raw"]) })
                Spacer(Modifier.width(8.dp))
                FilterChip(effective, { switch(true) }, { Text(s["profiles.effective"]) })
            }
            TextButton(enabled = !saving && view != null, onClick = {
                closeSearch()
                view?.flushChanges()
                folded = !folded
            }) {
                Text(s[if (folded) "editor.expand" else "editor.fold"])
            }
            FilterChip(
                selected = wrap,
                onClick = { wrap = !wrap },
                enabled = !saving && view != null,
                label = { Text(s["editor.wrap"]) },
                leadingIcon = { Icon(Icons.AutoMirrored.Rounded.WrapText, null, Modifier.size(18.dp)) },
            )
        }
        if (editing && profile.isRemote && !searching) Text(s["profiles.remoteEdit"], Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.bodySmall)
        if (draftError) Text(s["editor.draftError"], color = MaterialTheme.colorScheme.error)
        error?.let { Text(it, Modifier.padding(horizontal = 12.dp), color = MaterialTheme.colorScheme.error) }
        if (saving || original == null && error == null) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (searching) FindPanel(text, editing && !saving, ::closeSearch, { ranges, index ->
            hits = ranges
            current = index
            ranges.getOrNull(index)?.let { view?.reveal(it.first, it.last + 1) }
        }, readText, { value, cursor -> view?.replaceDocument(value, cursor) })

        val c = MaterialTheme.colorScheme
        val palette = EditorColors(c.onSurface.toArgb(), c.onSurfaceVariant.toArgb(), c.primary.toArgb(),
            c.tertiary.toArgb(), c.surfaceContainer.toArgb(), c.surfaceContainerHigh.toArgb(),
            c.tertiary.copy(alpha = .18f).toArgb(), c.primary.copy(alpha = .38f).toArgb(),
            c.primary.copy(alpha = .16f).toArgb())
        if (original != null) Box(Modifier.fillMaxWidth().weight(1f)) {
            val appFontScale = LocalAppFontScale.current
            AndroidView(factory = { ctx ->
                YamlCodeView(ctx, editing, text) { value ->
                    text = value
                    dirty = true
                    error = null
                    hits = emptyList()
                    current = -1
                }.also { view = it }
            }, modifier = Modifier.fillMaxSize(), update = {
                it.isEnabled = !saving && !folded
                it.visibility = if (folded) android.view.View.INVISIBLE else android.view.View.VISIBLE
                it.setWrapEnabled(wrap)
                it.setFontScale(appFontScale)
                it.applyStyle(palette, hits, current)
            })
            if (folded) FoldedYaml(text, ::jump)
        }
        if (outline) OutlineSheet(text, { outline = false }) { outline = false; jump(it) }
        if (discard) AlertDialog(onDismissRequest = { discard = false }, title = { Text(s["profiles.unsaved"]) },
            confirmButton = { TextButton(onClick = { discard = false; finish(false) }) { Text(s["profiles.discard"]) } },
            dismissButton = { TextButton(onClick = { discard = false }) { Text(s["common.cancel"]) } })
        pending?.let { recovered ->
            AlertDialog(onDismissRequest = {}, title = { Text(s["editor.restore"]) },
                confirmButton = { TextButton(enabled = view != null, onClick = {
                    view?.replaceDocument(recovered, 0)
                    pending = null
                }) { Text(s["editor.recover"]) } },
                dismissButton = { TextButton(onClick = { pending = null }) { Text(s["profiles.discard"]) } })
        }
    }
}
