package com.lclash.app

import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lclash.app.ui.LclashApp
import com.lclash.app.ui.theme.LclashTheme
import kotlinx.coroutines.flow.map

class MainActivity : ComponentActivity() {
    private var incomingLink by mutableStateOf<String?>(null)
    private var vpnRequestTick by mutableIntStateOf(0)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val hideAfterBackground = Runnable { moveTaskToBack(true) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
        handleIntent(intent)
        setContent {
            val darkMode by AppGraph.repository.settings
                .map { it.darkMode }
                .collectAsStateWithLifecycle(initialValue = "system")
            val darkTheme = when (darkMode) {
                "dark" -> true
                "light" -> false
                else -> androidx.compose.foundation.isSystemInDarkTheme()
            }
            LclashTheme(darkTheme = darkTheme) {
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

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        val settings = AppGraph.repository.settings.value
        if (settings.lightMode) {
            mainHandler.removeCallbacks(hideAfterBackground)
            mainHandler.postDelayed(hideAfterBackground, settings.lightModeDelayMinutes * 60_000L)
        }
    }

    override fun onResume() {
        super.onResume()
        mainHandler.removeCallbacks(hideAfterBackground)
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(hideAfterBackground)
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
