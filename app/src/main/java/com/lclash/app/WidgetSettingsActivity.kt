package com.lclash.app

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.lclash.app.ui.I18n
import com.lclash.app.ui.LocalStrings
import com.lclash.app.ui.components.ScreenHeader
import com.lclash.app.ui.components.SectionCard
import com.lclash.app.ui.components.SwitchRow
import com.lclash.app.ui.theme.LclashTheme
import kotlinx.coroutines.launch

internal data class WidgetOptions(val showNode: Boolean = true, val showTraffic: Boolean = true) {
    fun save(context: Context, id: Int) {
        context.getSharedPreferences("desktop_widgets", Context.MODE_PRIVATE).edit()
            .putBoolean("$id.node", showNode).putBoolean("$id.traffic", showTraffic).apply()
    }

    companion object {
        fun load(context: Context, id: Int): WidgetOptions {
            val prefs = context.getSharedPreferences("desktop_widgets", Context.MODE_PRIVATE)
            val defaults = AppWidgetManager.INVALID_APPWIDGET_ID
            return WidgetOptions(
                prefs.getBoolean("$id.node", prefs.getBoolean("$defaults.node", true)),
                prefs.getBoolean("$id.traffic", prefs.getBoolean("$defaults.traffic", true)),
            )
        }

        fun remove(context: Context, id: Int) {
            context.getSharedPreferences("desktop_widgets", Context.MODE_PRIVATE).edit()
                .remove("$id.node").remove("$id.traffic").apply()
        }
    }
}

class WidgetSettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED)
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val configuring = intent.action == AppWidgetManager.ACTION_APPWIDGET_CONFIGURE
        val manager = AppWidgetManager.getInstance(this)
        val provider = ComponentName(this, StatusWidget::class.java)
        if ((configuring && id == AppWidgetManager.INVALID_APPWIDGET_ID) ||
            (id != AppWidgetManager.INVALID_APPWIDGET_ID && manager.getAppWidgetInfo(id)?.provider != provider)
        ) {
            finish()
            return
        }
        lifecycleScope.launch {
            AppGraph.repository.awaitInitialized()
            setContent {
                val settings by AppGraph.repository.settings.collectAsStateWithLifecycle()
                val strings = I18n.forLanguage(settings.language)
                val night = when (settings.darkMode) {
                    "dark" -> true
                    "light" -> false
                    else -> isSystemInDarkTheme()
                }
                var options by remember { mutableStateOf(WidgetOptions.load(this@WidgetSettingsActivity, id)) }
                var notice by remember { mutableStateOf<String?>(null) }
                CompositionLocalProvider(LocalStrings provides strings) {
                LclashTheme(darkTheme = night, palette = settings.palette, fontScale = settings.fontScale) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        Column(Modifier.safeDrawingPadding()) {
                            ScreenHeader(strings["settings.widget"], onBack = { finish() })
                            Column(
                                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                SectionCard(title = "Lclash VPN", subtitle = strings["widget.hint"]) {
                                    SwitchRow(strings["widget.showNode"], options.showNode, { options = options.copy(showNode = it) })
                                    SwitchRow(strings["widget.showTraffic"], options.showTraffic, { options = options.copy(showTraffic = it) })
                                }
                                Button(modifier = Modifier.fillMaxWidth(), onClick = {
                                    options.save(this@WidgetSettingsActivity, id)
                                    StatusWidget.refresh()
                                    if (id != AppWidgetManager.INVALID_APPWIDGET_ID) {
                                        setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
                                        finish()
                                    } else {
                                        notice = strings["widget.saved"]
                                    }
                                }) { Text(strings["common.save"]) }
                                if (id == AppWidgetManager.INVALID_APPWIDGET_ID) {
                                    Button(modifier = Modifier.fillMaxWidth(), onClick = {
                                        options.save(this@WidgetSettingsActivity, id)
                                        StatusWidget.refresh()
                                        notice = when {
                                            manager.installedProviders.none { it.provider == provider } -> strings["widget.unregistered"]
                                            StatusWidget.pin(this@WidgetSettingsActivity) -> strings["widget.confirm"]
                                            else -> strings["widget.manual"]
                                        }
                                    }) { Text(strings["widget.add"]) }
                                }
                                notice?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                                Text(strings["widget.manual"], style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                }
            }
        }
    }
}
