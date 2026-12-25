package com.lclash.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lclash.app.AppGraph
import com.lclash.app.ui.LocalStrings
import com.lclash.app.ui.components.ScreenHeader
import com.lclash.app.ui.components.formatDateTime
import com.lclash.core.CoreBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.time.OffsetDateTime

private data class ExternalProviderUi(
    val name: String,
    val type: String,
    val vehicleType: String,
    val count: Int,
    val path: String,
    val updateAt: Long,
    val used: Long = 0L,
    val total: Long = 0L,
)

private data class ProviderLoadResult(
    val items: List<ExternalProviderUi>,
    val error: String?,
)

@Composable
fun ProvidersScreen(onBack: () -> Unit) {
    val strings = LocalStrings.current
    val repository = AppGraph.repository
    val scope = rememberCoroutineScope()

    var providers by remember { mutableStateOf<List<ExternalProviderUi>>(emptyList()) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    val updating = remember { mutableStateMapOf<String, Boolean>() }
    var updatingAll by remember { mutableStateOf(false) }

    suspend fun refresh() {
        loading = true
        val result = loadProviders()
        providers = result.items
        loadError = result.error
        loading = false
    }

    LaunchedEffect(Unit) {
        refresh()
    }

    fun updateOne(provider: ExternalProviderUi, onDone: (() -> Unit)? = null) {
        if (updating[provider.name] == true) {
            onDone?.invoke()
            return
        }
        updating[provider.name] = true
        scope.launch {
            val error = updateProvider(provider.name)
            updating.remove(provider.name)
            if (error.isNullOrBlank()) {
                repository.postMessage(strings.format("providers.updated", provider.name))
            } else {
                repository.postMessage(strings.format("providers.updateFailed", provider.name, error))
            }
            refresh()
            onDone?.invoke()
        }
    }

    fun updateAll() {
        if (updatingAll) return
        updatingAll = true
        scope.launch {
            providers.forEach { provider -> updating[provider.name] = true }
            var failed = 0
            var succeeded = 0
            providers.forEach { provider ->
                val error = updateProvider(provider.name)
                updating.remove(provider.name)
                if (error.isNullOrBlank()) succeeded++ else failed++
            }
            refresh()
            updatingAll = false
            repository.postMessage(strings.format("providers.updateAllDone", succeeded, failed))
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        ScreenHeader(
            title = strings["providers.title"],
            subtitle = strings["providers.hint"],
            onBack = onBack,
            actions = {
                if (loading) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                }
                if (providers.isNotEmpty()) {
                    OutlinedButton(
                        enabled = !updatingAll,
                        onClick = { updateAll() },
                        contentPadding = PaddingValues(horizontal = 10.dp),
                    ) {
                        Text(strings["providers.updateAll"])
                    }
                    Spacer(Modifier.width(4.dp))
                }
                IconButton(onClick = { scope.launch { refresh() } }) {
                    Icon(Icons.Rounded.Refresh, contentDescription = strings["common.refresh"])
                }
            },
        )

        when {
            providers.isEmpty() && !loading -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        modifier = Modifier.padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = strings["providers.empty"],
                            style = MaterialTheme.typography.titleMedium,
                            textAlign = TextAlign.Center,
                        )
                        val message = loadError?.takeIf { it.isNotBlank() }
                        if (message != null) {
                            Text(
                                text = strings.format("providers.coreNotReady", message),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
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
                    items(providers, key = { it.name }) { provider ->
                        ProviderCard(
                            provider = provider,
                            updating = updating[provider.name] == true,
                            onUpdate = { updateOne(provider) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ProviderCard(
    provider: ExternalProviderUi,
    updating: Boolean,
    onUpdate: () -> Unit,
) {
    val strings = LocalStrings.current
    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = provider.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val meta = buildString {
                        if (provider.type.isNotBlank()) append(provider.type)
                        if (provider.vehicleType.isNotBlank()) {
                            if (isNotEmpty()) append(" · ")
                            append(provider.vehicleType)
                        }
                        if (provider.count > 0) {
                            if (isNotEmpty()) append(" · ")
                            append(strings.format("providers.count", provider.count))
                        }
                    }
                    if (meta.isNotBlank()) {
                        Text(
                            text = meta,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                OutlinedButton(onClick = onUpdate, enabled = !updating) {
                    if (updating) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(strings["providers.updating"])
                    } else {
                        Text(strings["providers.update"])
                    }
                }
            }
            val updatedText = if (provider.updateAt > 0L) {
                strings.format("providers.updatedAt", formatDateTime(provider.updateAt))
            } else {
                strings["providers.never"]
            }
            Text(
                text = updatedText,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (provider.total > 0L) {
                Text(
                    text = strings.format(
                        "providers.traffic",
                        com.lclash.app.ui.components.formatBytes(provider.used),
                        com.lclash.app.ui.components.formatBytes(provider.total),
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private suspend fun loadProviders(): ProviderLoadResult = withContext(Dispatchers.IO) {
    runCatching {
        val raw = CoreBridge.invoke("getExternalProviders") ?: return@runCatching ProviderLoadResult(emptyList(), null)
        val json = JSONObject(raw)
        json.optJSONObject("error")?.let {
            return@runCatching ProviderLoadResult(emptyList(), it.optString("message", "core error"))
        }
        val array = json.optJSONArray("result")
            ?: return@runCatching ProviderLoadResult(emptyList(), null)
        val items = buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val name = item.optString("name")
                if (name.isBlank()) continue
                val info = item.optJSONObject("subscription-info")
                val upload = info?.optLongAny("Upload", "upload") ?: 0L
                val download = info?.optLongAny("Download", "download") ?: 0L
                add(
                    ExternalProviderUi(
                        name = name,
                        type = item.optString("type"),
                        vehicleType = item.optString("vehicle-type"),
                        count = item.optInt("count", 0),
                        path = item.optString("path"),
                        updateAt = parseUpdateAt(item.optString("update-at")),
                        used = upload + download,
                        total = info?.optLongAny("Total", "total") ?: 0L,
                    ),
                )
            }
        }
        ProviderLoadResult(items, null)
    }.getOrElse { error ->
        ProviderLoadResult(emptyList(), error.message ?: error.javaClass.simpleName)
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
