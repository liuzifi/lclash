package com.lclash.app.data

import java.net.URLEncoder
import java.security.SecureRandom

/** External controller defaults and dashboard panel link builder. */
object ExternalControl {
    const val DEFAULT_PORT = 9090
    const val ZASHBOARD = "zashboard"
    const val METACUBEXD = "metacubexd"
    const val YACD = "yacd"
    val panels = listOf(ZASHBOARD, METACUBEXD, YACD)

    fun normalizePanel(value: String): String = value.takeIf { it in panels } ?: ZASHBOARD

    fun panelLabel(value: String): String = when (normalizePanel(value)) {
        METACUBEXD -> "MetaCubeXD"
        YACD -> "YACD"
        else -> "Zashboard"
    }

    fun generateSecret(): String {
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }
    }

    fun url(settings: AppSettings): String {
        val port = settings.externalControllerPort.coerceIn(1, 65535)
        val secret = settings.externalControllerSecret.trim()
        val scheme = if (settings.dashboardPanelHttps) "https" else "http"
        fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")
        val query = buildList {
            add("hostname=${encode("127.0.0.1")}")
            add("port=$port")
            if (secret.isNotEmpty()) add("secret=${encode(secret)}")
        }.joinToString("&")
        return when (normalizePanel(settings.dashboardPanel)) {
            METACUBEXD -> "$scheme://d.metacubex.one/#/setup?$query&http=1"
            YACD -> buildString {
                append(scheme).append("://yacd.metacubex.one/?port=").append(port)
                if (secret.isNotEmpty()) append("&secret=").append(encode(secret))
                append("&hostname=").append(encode("http://127.0.0.1"))
            }
            // Bundled Zashboard is served by the core under /ui and only works over local HTTP.
            else -> if (secret.isEmpty()) {
                "http://127.0.0.1:$port/ui/"
            } else {
                "http://127.0.0.1:$port/ui/#/setup?$query"
            }
        }
    }
}
