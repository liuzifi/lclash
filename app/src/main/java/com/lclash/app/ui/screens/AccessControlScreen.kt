package com.lclash.app.ui.screens

import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lclash.app.AppGraph
import com.lclash.app.data.AppSettings
import com.lclash.app.ui.LocalStrings
import com.lclash.app.ui.components.ScreenHeader
import com.lclash.app.ui.components.SwitchRow
import com.lclash.service.AccessControlMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private data class InstalledApp(
    val packageName: String,
    val label: String,
    val icon: ImageBitmap?,
)

@Composable
fun AccessControlScreen(onBack: () -> Unit) {
    val strings = LocalStrings.current
    val context = LocalContext.current
    val repository = AppGraph.repository
    val settings by repository.settings.collectAsStateWithLifecycle()

    var apps by remember { mutableStateOf<List<InstalledApp>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var query by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        apps = withContext(Dispatchers.IO) {
            loadInstalledApps(context, context.packageName)
        }
        loading = false
    }

    val mode = AccessControlMode.fromWire(settings.accessControlMode)
    val currentList = when (mode) {
        AccessControlMode.ACCEPT_SELECTED -> settings.acceptList
        AccessControlMode.REJECT_SELECTED -> settings.rejectList
    }
    val selected = currentList.toSet()

    fun toggle(packageName: String) {
        repository.updateSettings { current ->
            val activeMode = AccessControlMode.fromWire(current.accessControlMode)
            if (activeMode == AccessControlMode.ACCEPT_SELECTED) {
                current.copy(
                    acceptList = if (packageName in current.acceptList) {
                        current.acceptList - packageName
                    } else {
                        current.acceptList + packageName
                    },
                )
            } else {
                current.copy(
                    rejectList = if (packageName in current.rejectList) {
                        current.rejectList - packageName
                    } else {
                        current.rejectList + packageName
                    },
                )
            }
        }
    }

    fun setMode(target: AccessControlMode) {
        repository.updateSettings { current: AppSettings ->
            current.copy(accessControlMode = target.wireValue)
        }
    }

    val filtered = remember(apps, query) {
        if (query.isBlank()) apps else apps.filter {
            it.label.contains(query.trim(), ignoreCase = true) ||
                it.packageName.contains(query.trim(), ignoreCase = true)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        ScreenHeader(
            title = strings["access.title"],
            subtitle = strings.format("access.selectedCount", selected.size),
            onBack = onBack,
        )

        Column(
            modifier = Modifier.padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ElevatedCard(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.elevatedCardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                ),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SwitchRow(
                        title = strings["access.enable"],
                        checked = settings.accessControlEnable,
                        onCheckedChange = { enabled ->
                            repository.updateSettings { it.copy(accessControlEnable = enabled) }
                        },
                    )
                    Text(
                        text = strings["access.mode"],
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = mode == AccessControlMode.ACCEPT_SELECTED,
                            onClick = { setMode(AccessControlMode.ACCEPT_SELECTED) },
                            label = { Text(strings["access.acceptSelected"]) },
                        )
                        FilterChip(
                            selected = mode == AccessControlMode.REJECT_SELECTED,
                            onClick = { setMode(AccessControlMode.REJECT_SELECTED) },
                            label = { Text(strings["access.rejectSelected"]) },
                        )
                    }
                    Text(
                        text = strings["access.hint"],
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text(strings["access.search"]) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        if (loading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 3.dp)
            }
        } else if (filtered.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = strings["access.noApps"],
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
            ) {
                items(filtered, key = { it.packageName }) { app ->
                    val checked = app.packageName in selected
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 72.dp)
                            .clickable { toggle(app.packageName) }
                            .padding(start = 16.dp, end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier.size(48.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            val icon = app.icon
                            if (icon != null) {
                                Image(
                                    bitmap = icon,
                                    contentDescription = null,
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Fit,
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.Android,
                                    contentDescription = null,
                                    modifier = Modifier.size(32.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Spacer(Modifier.width(16.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = app.label,
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = app.packageName,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Checkbox(
                            checked = checked,
                            onCheckedChange = { toggle(app.packageName) },
                        )
                    }
                }
            }
        }
    }
}

private fun loadInstalledApps(
    context: Context,
    selfPackage: String,
): List<InstalledApp> {
    val pm = context.packageManager
    val density = context.resources.displayMetrics.density
    val iconSize = (48f * density).roundToInt().coerceAtLeast(1)
    val infos = runCatching {
        pm.getInstalledApplications(PackageManager.GET_META_DATA)
    }.getOrDefault(emptyList())
    return infos
        .asSequence()
        .filter { it.packageName != selfPackage }
        .distinctBy { it.packageName }
        .map { info ->
            val label = runCatching {
                pm.getApplicationLabel(info).toString()
            }.getOrDefault(info.packageName)
            val icon = runCatching {
                pm.getApplicationIcon(info).toBitmap(iconSize, iconSize).asImageBitmap()
            }.getOrNull()
            InstalledApp(
                packageName = info.packageName,
                label = label,
                icon = icon,
            )
        }
        .sortedBy { it.label.lowercase() }
        .toList()
}
