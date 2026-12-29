package com.lclash.app

import android.app.Application
import android.content.Intent
import com.lclash.app.service.ServiceBroadcastReceiver
import com.lclash.core.Core
import com.lclash.service.GlobalState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class LclashApplication : Application() {
    val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        StatusWidget.refresh()
    }

    override fun onCreate() {
        super.onCreate()
        GlobalState.init(this)
        AppGraph.init(this)
        runCatching {
            Core.updateEventListener { raw -> CoreEvents.onRaw(raw) }
        }.onFailure { GlobalState.log("Core event listener unavailable: $it") }
        applicationScope.launch {
            AppGraph.repository.initialize()
            applicationScope.launch { StatusWidget.observe(this@LclashApplication) }
            runCatching { AppGraph.controller.warmUpCore() }
                .onFailure { GlobalState.log("Core warm-up skipped: $it") }
        }
    }
}
