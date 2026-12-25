package com.lclash.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.lclash.app.AppGraph
import com.lclash.app.data.ConfigPipeline
import com.lclash.app.data.Profile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.lclash.app.ui.LocalStrings

private data class NodeDocument(val raw: String, val nodes: List<Map<String, Any?>>, val groups: List<String>)

private fun readNodes(raw: String): NodeDocument {
    val config = ConfigPipeline.parseYaml(raw)
    val proxies = config["proxies"] ?: emptyList<Any>()
    require(proxies is List<*>)
    val nodes = proxies.map { node ->
        require(node is Map<*, *>)
        node.entries.associate { it.key.toString() to it.value }
    }
    val groups = (config["proxy-groups"] as? List<*>)?.mapNotNull { (it as? Map<*, *>)?.get("name") as? String }.orEmpty()
    return NodeDocument(raw, nodes, groups)
}

private fun modifyNodes(doc: NodeDocument, index: Int, node: Map<String, Any?>?, group: String?): String {
    val config = ConfigPipeline.parseYaml(doc.raw)
    val nodes = doc.nodes.toMutableList()
    val old = nodes.getOrNull(index)?.get("name") as? String
    val name = node?.get("name") as? String
    if (node != null) {
        require(!name.isNullOrBlank() && nodes.indices.none { it != index && nodes[it]["name"] == name })
        if (index < 0) nodes.add(node) else nodes[index] = node
    } else nodes.removeAt(index)
    if (old != null && old != name) {
        val rules = (config["rules"] as? List<*>).orEmpty()
        if (rules.any { old in it.toString().split(',') } || nodes.any { it["dialer-proxy"] == old }) error("refs")
    }
    config["proxies"] = nodes
    val groups = config["proxy-groups"] as? List<*>
    if (groups != null) config["proxy-groups"] = groups.map { raw ->
        require(raw is Map<*, *>)
        val next = raw.entries.associate { it.key.toString() to it.value }.toMutableMap()
        val members = (raw["proxies"] as? List<*>)?.toMutableList<Any?>() ?: mutableListOf()
        if (old != null && old != name && old in members) {
            if (name == null) error("refs")
            members.replaceAll { if (it == old) name else it }
        }
        if (group != null && group == raw["name"] && name != null && name !in members) members.add(name)
        if (members.isNotEmpty()) next["proxies"] = members
        next
    }
    return ConfigPipeline.dumpYaml(config)
}

@Composable
internal fun ProfileNodesBody(profile: Profile?, addNode: Boolean, onAddConsumed: () -> Unit, onManage: () -> Unit, onSaved: () -> Unit) {
    val repo = AppGraph.repository
    val s = LocalStrings.current
    val scope = rememberCoroutineScope()
    var doc by remember(profile?.id) { mutableStateOf<NodeDocument?>(null) }
    var failure by remember(profile?.id) { mutableStateOf<String?>(null) }
    var editing by remember(profile?.id) { mutableStateOf<Int?>(null) }
    var deleting by remember(profile?.id) { mutableStateOf<Int?>(null) }
    var saving by remember { mutableStateOf(false) }
    LaunchedEffect(profile?.id, profile?.lastUpdateDate) {
        if (profile == null) return@LaunchedEffect
        doc = runCatching { withContext(Dispatchers.IO) { readNodes(repo.profileContent(profile.id)) } }
            .onFailure { failure = s["profiles.invalid"] }.getOrNull()
    }
    LaunchedEffect(addNode, doc, failure) {
        if (!addNode) return@LaunchedEffect
        if (profile == null) { onAddConsumed(); onManage() }
        else if (doc != null) { onAddConsumed(); editing = -1; failure = null }
        else if (failure != null) onAddConsumed()
    }
    fun save(index: Int, group: String?, makeNode: () -> Map<String, Any?>?) {
        val original = doc ?: return
        if (profile == null || saving) return
        saving = true
        scope.launch {
            runCatching {
                val yaml = withContext(Dispatchers.IO) { modifyNodes(original, index, makeNode(), group) }
                repo.updateProfileContent(profile.id, yaml, original.raw).getOrThrow()
            }.onSuccess { editing = null; failure = null; onSaved() }
                .onFailure { failure = s[if (it.message == "refs") "profiles.refs" else "profiles.invalid"] }
            saving = false
        }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Card(onClick = onManage, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(profile?.label ?: s["profiles.nodeMissing"], style = MaterialTheme.typography.titleMedium)
                        Text(s["profiles.nodeHint"], style = MaterialTheme.typography.bodySmall)
                    }
                    Icon(Icons.Rounded.Tune, s["profiles.managed"])
                }
            }
        }
        if (failure != null) item { Text(failure.orEmpty(), color = MaterialTheme.colorScheme.error) }
        if (doc?.nodes?.isEmpty() == true) item { Text(s["profiles.noNodes"], Modifier.padding(16.dp)) }
        itemsIndexed(doc?.nodes.orEmpty()) { index, node ->
            Row(Modifier.fillMaxWidth().clickable(enabled = !saving) { editing = index; failure = null }, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(node["name"].toString(), style = MaterialTheme.typography.titleMedium)
                    Text(node["type"].toString(), style = MaterialTheme.typography.bodySmall)
                }
                IconButton(enabled = !saving, onClick = { editing = index; failure = null }) { Icon(Icons.Rounded.Edit, s["common.edit"]) }
                IconButton(enabled = !saving, onClick = { deleting = index }) { Icon(Icons.Rounded.Delete, s["profiles.nodeDelete"]) }
            }
        }
    }
    deleting?.let { index ->
        AlertDialog(onDismissRequest = { deleting = null }, title = { Text(s["profiles.nodeDelete"]) },
            text = { Text(doc?.nodes?.getOrNull(index)?.get("name").toString()) },
            confirmButton = { TextButton(onClick = { deleting = null; save(index, null) { null } }) { Text(s["common.delete"]) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(s["common.cancel"]) } })
    }
    editing?.let { index ->
        val node = doc?.nodes?.getOrNull(index).orEmpty()
        var name by remember { mutableStateOf(node["name"]?.toString().orEmpty()) }
        var type by remember { mutableStateOf(node["type"]?.toString() ?: "http") }
        var server by remember { mutableStateOf(node["server"]?.toString().orEmpty()) }
        var port by remember { mutableStateOf(node["port"]?.toString().orEmpty()) }
        var group by remember { mutableStateOf(doc?.groups?.singleOrNull()?.takeIf { index < 0 }) }
        var options by remember { mutableStateOf(ConfigPipeline.dumpYaml(node - setOf("name", "type", "server", "port"))) }
        AlertDialog(onDismissRequest = { if (!saving) editing = null }, title = { Text(s[if (index < 0) "profiles.addNode" else "common.edit"]) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(name, { name = it }, label = { Text(s["profiles.nodeName"]) }, singleLine = true)
                    OutlinedTextField(type, { type = it }, label = { Text(s["profiles.nodeType"]) }, singleLine = true)
                    OutlinedTextField(server, { server = it }, label = { Text(s["profiles.nodeServer"]) }, singleLine = true)
                    OutlinedTextField(port, { port = it.filter(Char::isDigit).take(5) }, label = { Text(s["profiles.nodePort"]) }, singleLine = true)
                    OutlinedTextField(options, { options = it }, label = { Text(s["profiles.nodeData"]) }, minLines = 3)
                    if (!doc?.groups.isNullOrEmpty()) Text(s["profiles.nodeGroup"])
                    doc?.groups?.forEach { label -> FilterChip(group == label, { group = if (group == label) null else label }, { Text(label) }) }
                    failure?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            }, confirmButton = { TextButton(enabled = !saving && name.isNotBlank() && server.isNotBlank() && type.isNotBlank() && (port.toIntOrNull() ?: 0) in 1..65535, onClick = {
                save(index, group) {
                    ConfigPipeline.parseYaml(options.ifBlank { "{}" }) + mapOf("name" to name.trim(), "type" to type.trim(), "server" to server.trim(), "port" to port.toInt())
                }
            }) { Text(s["common.save"]) } }, dismissButton = { TextButton(enabled = !saving, onClick = { editing = null }) { Text(s["common.cancel"]) } })
    }
}
