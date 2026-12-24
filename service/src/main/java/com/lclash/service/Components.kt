package com.lclash.service

import android.content.ComponentName

/**
 * Component names are kept independent of the applicationId suffix so debug
 * builds (com.lclash.app.debug) resolve the exact same exported classes.
 */
object Components {
    private const val APP_PACKAGE = "com.lclash.app"

    val mainActivity: ComponentName
        get() = ComponentName(GlobalState.packageName, "$APP_PACKAGE.MainActivity")

    val quickActionActivity: ComponentName
        get() = ComponentName(GlobalState.packageName, "$APP_PACKAGE.QuickActionActivity")

    val tileService: ComponentName
        get() = ComponentName(GlobalState.packageName, "$APP_PACKAGE.TileService")

    val serviceBroadcastReceiver: ComponentName
        get() = ComponentName(GlobalState.packageName, "$APP_PACKAGE.service.ServiceBroadcastReceiver")
}
