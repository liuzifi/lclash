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

    override fun onCreate() {
        super.onCreate()
        GlobalState.init(this)
        AppGraph.init(this)
        runCatching {
            Core.updateEventListener { raw -> CoreEvents.onRaw(raw) }
        }.onFailure { GlobalState.log("Core event listener unavailable: $it") }
        applicationScope.launch {
            AppGraph.repository.initialize()
            runCatching { AppGraph.controller.warmUpCore() }
                .onFailure { GlobalState.log("Core warm-up skipped: $it") }
            if (AppGraph.repository.settings.value.geoAutoDownload) {
                AppGraph.repository.geo.ensure(autoDownload = true)
            }
        }
    }
}
