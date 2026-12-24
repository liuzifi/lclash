package com.lclash.app.ui.screens

import android.os.SystemClock
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Article
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lclash.app.AppGraph
import com.lclash.app.service.RunState
import com.lclash.app.ui.LocalStrings
import com.lclash.app.ui.components.ScreenHeader
import com.lclash.app.ui.components.SectionCard
import com.lclash.app.ui.components.formatBytes
import com.lclash.app.ui.components.formatDuration
import com.lclash.core.CoreBridge
import com.lclash.service.models.Traffic
import com.lclash.service.models.requestCoreTraffic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

@Composable
fun DashboardScreen(
    runState: RunState,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onOpenTab: (Int) -> Unit,
) {
    val strings = LocalStrings.current
    val repository = AppGraph.repository
    val settings by repository.settings.collectAsStateWithLifecycle()
    val profiles by repository.profiles.collectAsStateWithLifecycle()
    val startedAt by AppGraph.controller.startedAt.collectAsStateWithLifecycle()

    val active = profiles.firstOrNull { it.id == settings.activeProfileId } ?: profiles.firstOrNull()
    val started = runState == RunState.STARTED
    val busy = runState == RunState.STARTING || runState == RunState.STOPPING

    var speed by remember { mutableStateOf(Traffic()) }
    var total by remember { mutableStateOf(Traffic()) }
    var memory by remember { mutableStateOf(0L) }
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }

    LaunchedEffect(runState, settings.onlyStatisticsProxy) {
        if (runState != RunState.STARTED) {
            speed = Traffic()
            return@LaunchedEffect
        }
        while (isActive) {
            val (nextSpeed, nextTotal, nextMemory) = withContext(Dispatchers.IO) {
                val s = requestCoreTraffic(total = false, onlyStatisticsProxy = settings.onlyStatisticsProxy)
                val t = requestCoreTraffic(total = true, onlyStatisticsProxy = settings.onlyStatisticsProxy)
                val m = runCatching {
                    CoreBridge.invoke("getMemory")?.let { org.json.JSONObject(it).optLong("result") } ?: 0L
                }.getOrDefault(0L)
                Triple(s, t, m)
            }
            speed = nextSpeed
            total = nextTotal
            memory = nextMemory
            now = SystemClock.elapsedRealtime()
            delay(1000L)
        }
    }

    val statusText = when (runState) {
        RunState.STOPPED -> strings["dash.state.stopped"]
        RunState.STARTING -> strings["dash.state.starting"]
        RunState.STARTED -> strings["dash.state.started"]
        RunState.STOPPING -> strings["dash.state.stopping"]
    }
    val statusHint = if (started) strings["dash.hint.started"] else strings["dash.hint.stopped"]

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 24.dp),
    ) {
        ScreenHeader(title = strings["dash.title"])

        Column(
            modifier = Modifier.padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ElevatedCard(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(28.dp),
                colors = CardDefaults.elevatedCardColors(
                    containerColor = if (started) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                ),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Shield,
                            contentDescription = null,
                            modifier = Modifier.size(28.dp),
                            tint = if (started) MaterialTheme.colorScheme.onPrimaryContainer
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (started) MaterialTheme.colorScheme.onPrimaryContainer
                            else MaterialTheme.colorScheme.onSurface,
                        )
                        if (busy) {
                            Spacer(Modifier.width(12.dp))
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        }
                    }
                    Text(
                        text = statusHint,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (started) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(4.dp))
                    Button(
                        onClick = { if (started) onStop() else onStart() },
                        enabled = !busy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (started) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.primary,
                        ),
                    ) {
                        Icon(
                            imageVector = if (started) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                            contentDescription = null,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (started) strings["dash.stop"] else strings["dash.start"],
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                }
            }

            if (started) {
                SectionCard(title = null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        StatCell(
                            modifier = Modifier.weight(1.2f),
                            label = strings["dash.speed"],
                            value = "${formatBytes(speed.up)}/s",
                            secondary = "${formatBytes(speed.down)}/s",
                            primaryIsUpload = true,
                        )
                        StatCell(
                            modifier = Modifier.weight(1f),
                            label = strings["dash.total"],
                            value = formatBytes(total.up),
                            secondary = formatBytes(total.down),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        StatCell(
                            modifier = Modifier.weight(1f),
                            label = strings["dash.uptime"],
                            value = formatDuration(now - startedAt),
                        )
                        StatCell(
                            modifier = Modifier.weight(1f),
                            label = strings["dash.memory"],
                            value = if (memory > 0) formatBytes(memory) else "-",
                        )
                    }
                }
            }

            SectionCard {
                Text(
                    text = strings["dash.currentProfile"],
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (active != null) {
                    Text(
                        text = active.label,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    val detail = when {
                        active.url.isNotBlank() -> android.net.Uri.parse(active.url).host ?: active.url
                        else -> strings["profiles.local"]
                    }
                    Text(
                        text = detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    active.subscription?.let { info ->
                        if (info.total > 0) {
                            val used = info.used
                            Text(
                                text = strings.format("profiles.trafficUsed", formatBytes(used), formatBytes(info.total)),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                } else {
                    Text(
                        text = strings["dash.noProfile"],
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                QuickTile(
                    modifier = Modifier.weight(1f),
                    icon = Icons.Rounded.SwapHoriz,
                    label = strings["dash.quickProxies"],
                    onClick = { onOpenTab(1) },
                )
                QuickTile(
                    modifier = Modifier.weight(1f),
                    icon = Icons.Rounded.Article,
                    label = strings["dash.quickProfiles"],
                    onClick = { onOpenTab(2) },
                )
                QuickTile(
                    modifier = Modifier.weight(1f),
                    icon = Icons.Rounded.Lan,
                    label = strings["dash.quickConnections"],
                    onClick = { onOpenTab(3) },
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 4.dp, start = 4.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Bolt,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "mihomo core · arm64-v8a · ${if (settings.ipv6) "IPv6" else "IPv4"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun StatCell(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    secondary: String? = null,
    primaryIsUpload: Boolean = false,
) {
    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = if (primaryIsUpload) "↑ $value" else value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (secondary != null) {
            Text(
                text = "↓ $secondary",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun QuickTile(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ElevatedCard(
        modifier = modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 16.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
