package com.lclash.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.PowerManager
import android.widget.RemoteViews
import androidx.compose.ui.graphics.toArgb
import com.lclash.app.data.ConfigPipeline
import com.lclash.app.service.RunState
import com.lclash.app.ui.I18n
import com.lclash.app.ui.components.formatBytes
import com.lclash.app.ui.theme.Palette
import com.lclash.service.models.requestCoreTraffic
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine

class StatusWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = refresh()
    override fun onDisabled(context: Context) = refresh()

    companion object {
        const val TOGGLE = "com.lclash.app.widget.TOGGLE"
        private val revision = MutableStateFlow(0L)

        fun refresh() { revision.value++ }

        fun pin(context: Context): Boolean = runCatching {
            val manager = AppWidgetManager.getInstance(context)
            manager.isRequestPinAppWidgetSupported && manager.requestPinAppWidget(
                ComponentName(context, StatusWidget::class.java), null, null,
            )
        }.getOrDefault(false)

        suspend fun observe(app: LclashApplication) {
            val manager = AppWidgetManager.getInstance(app)
            val provider = ComponentName(app, StatusWidget::class.java)
            val power = app.getSystemService(Context.POWER_SERVICE) as PowerManager
            val repo = AppGraph.repository
            combine(AppGraph.controller.runState, repo.settings, revision) { state, _, _ -> state }
                .collectLatest { state ->
                    val ids = manager.getAppWidgetIds(provider)
                    if (ids.isEmpty()) return@collectLatest
                    // No alarms or worker: sample only during a running session with widgets.
                    do {
                        runCatching { manager.updateAppWidget(ids, views(app, state)) }
                            .onFailure { android.util.Log.w("StatusWidget", it.javaClass.simpleName) }
                        if (state != RunState.STARTED) break
                        do { delay(30_000L) } while (!power.isInteractive)
                    } while (true)
                }
        }

        private suspend fun views(context: Context, state: RunState): RemoteViews {
            val repo = AppGraph.repository
            val settings = repo.settings.value
            val strings = I18n.forLanguage(settings.language)
            val palette = Palette.resolve(settings.palette)
            val night = when (settings.darkMode) {
                "dark" -> true
                "light" -> false
                else -> (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
            }
            val colors = if (night) palette.dark else palette.light
            val started = state == RunState.STARTED
            val mode = ConfigPipeline.effectiveMode(settings)
            val node = if (started) runCatching { repo.currentProxyNodeName() }.getOrNull() else null
            val traffic = if (started) runCatching {
                requestCoreTraffic(total = true, onlyStatisticsProxy = settings.onlyStatisticsProxy)
            }.getOrNull() else null
            val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            val open = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            val toggle = Intent(context, QuickActionActivity::class.java).setAction(TOGGLE)
            return RemoteViews(context.packageName, R.layout.status_widget).apply {
                setInt(R.id.widget_surface, "setColorFilter", colors.surfaceContainer.toArgb())
                setTextColor(R.id.widget_status, colors.onSurface.toArgb())
                setTextColor(R.id.widget_node, colors.onSurface.toArgb())
                setTextColor(R.id.widget_traffic, colors.onSurfaceVariant.toArgb())
                setTextColor(R.id.widget_action, colors.primary.toArgb())
                setTextViewText(R.id.widget_status, "Lclash · ${strings["dash.state.${state.name.lowercase()}"]}")
                setTextViewText(R.id.widget_action, when (state) {
                    RunState.STARTED -> strings["widget.stop"]
                    RunState.STOPPED -> strings["widget.start"]
                    else -> "…"
                })
                setTextViewText(R.id.widget_node, node?.takeIf { it.isNotBlank() } ?: strings["dash.$mode"])
                setTextViewText(R.id.widget_traffic, traffic?.let {
                    "↑ ${formatBytes(it.up)}    ↓ ${formatBytes(it.down)}"
                } ?: "↑ —    ↓ —")
                setOnClickPendingIntent(R.id.widget_open, PendingIntent.getActivity(context, 7, open, flags))
                setOnClickPendingIntent(R.id.widget_action, PendingIntent.getActivity(context, 8, toggle, flags))
                setBoolean(R.id.widget_action, "setEnabled", started || state == RunState.STOPPED)
            }
        }
    }
}
