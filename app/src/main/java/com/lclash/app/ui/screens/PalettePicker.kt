package com.lclash.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.lclash.app.ui.LocalStrings
import com.lclash.app.ui.theme.Palette

@Composable
internal fun PalettePicker(selected: String, onSelect: (String) -> Unit) {
    val strings = LocalStrings.current
    val colors = MaterialTheme.colorScheme
    val dark = colors.background.luminance() < 0.5f
    val shape = MaterialTheme.shapes.small
    val current = Palette.resolve(selected)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(strings["settings.palette"], style = MaterialTheme.typography.labelMedium,
            color = colors.onSurfaceVariant)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val columns = if (maxWidth < 260.dp || androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.3f) 1 else 2
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Palette.entries.chunked(columns).forEach { options ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        options.forEach { option ->
                            val active = current == option
                            val preview = if (dark) option.dark else option.light
                            Row(
                                Modifier.weight(1f).heightIn(min = 52.dp).clip(shape)
                                    .background(if (active) colors.primaryContainer else colors.surface)
                                    .border(if (active) 2.dp else 1.dp, if (active) colors.primary else colors.outlineVariant, shape)
                                    .selectable(active, role = Role.RadioButton) {
                                        if (!active) onSelect(option.id)
                                    }.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Box(Modifier.size(24.dp).background(preview.primary, CircleShape),
                                    contentAlignment = Alignment.Center) {
                                    if (active) Icon(Icons.Rounded.Check, null, Modifier.size(18.dp), tint = preview.onPrimary)
                                }
                                Text(strings["palette.${option.id}"], style = MaterialTheme.typography.labelLarge,
                                    color = if (active) colors.onPrimaryContainer else colors.onSurface)
                            }
                        }
                    }
                }
            }
        }
    }
}
