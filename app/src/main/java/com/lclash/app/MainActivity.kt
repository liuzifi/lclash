package com.lclash.app

import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lclash.app.service.RunState
import com.lclash.app.ui.LclashApp
import com.lclash.app.ui.theme.LclashTheme

class MainActivity : ComponentActivity() {
    private var incomingLink by mutableStateOf<String?>(null)
    private var vpnRequestTick by mutableIntStateOf(0)
    private lateinit var lightModeScheduler: LightModeScheduler

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lightModeScheduler = LightModeScheduler(
            app = application,
            delayMinutes = { AppGraph.repository.settings.value.run { lightModeDelayMinutes.takeIf { lightMode } } },
            isCoreRunning = { AppGraph.controller.runState.value == RunState.STARTED },
            enter = { if (!isFinishing && !isDestroyed && !isChangingConfigurations) finishAndRemoveTask() },
        ).also { it.start() }
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
        handleIntent(intent)
        setContent {
            val settings by AppGraph.repository.settings.collectAsStateWithLifecycle()
            val darkTheme = when (settings.darkMode) {
                "dark" -> true
                "light" -> false
                else -> androidx.compose.foundation.isSystemInDarkTheme()
            }
            LclashTheme(darkTheme = darkTheme, palette = settings.palette, fontScale = settings.fontScale) {
                LclashApp(
                    incomingLink = incomingLink,
                    onConsumeLink = { incomingLink = null },
                    vpnRequestTick = vpnRequestTick,
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    override fun onDestroy() {
        if (::lightModeScheduler.isInitialized) lightModeScheduler.stop()
        super.onDestroy()
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        when (intent.action) {
            ACTION_REQUEST_VPN -> vpnRequestTick += 1
        }
        extractSubLink(intent)?.let { incomingLink = it }
    }

    private fun extractSubLink(intent: Intent): String? {
        val data = intent.data ?: return null
        val scheme = data.scheme?.lowercase() ?: return null
        if (scheme in DEEP_LINK_SCHEMES) {
            val fromQuery = data.getQueryParameter("url")
                ?: data.getQueryParameter("link")
                ?: data.getQueryParameter("config")
            if (!fromQuery.isNullOrBlank()) return fromQuery
            val fromPath = data.path?.trim('/')?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
            if (!fromPath.isNullOrBlank()) return fromPath
            return null
        }
        if (intent.action == Intent.ACTION_VIEW && (scheme == "http" || scheme == "https")) {
            val text = data.toString()
            if (text.contains("install-config", ignoreCase = true)) return text
        }
        return null
    }

    companion object {
        const val ACTION_REQUEST_VPN = "com.lclash.app.action.REQUEST_VPN"
        private val DEEP_LINK_SCHEMES = setOf("clash", "clashmeta", "flclash", "lclash")
    }
}
