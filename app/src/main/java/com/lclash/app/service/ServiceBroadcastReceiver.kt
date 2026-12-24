package com.lclash.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.lclash.app.AppGraph
import com.lclash.app.LclashApplication
import com.lclash.service.BroadcastAction
import com.lclash.service.GlobalState
import com.lclash.service.intentAction
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Receives lifecycle broadcasts from the service layer:
 *  - VPN_START_REQUESTED when Android starts an always-on VPN.
 *  - VPN_REVOKED when the user or another VPN revokes our tunnel.
 */
class ServiceBroadcastReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val app = context.applicationContext as? LclashApplication ?: return
        val pending = goAsync()
        app.applicationScope.launch {
            try {
                when (action) {
                    BroadcastAction.VPN_START_REQUESTED.intentAction() -> {
                        GlobalState.log("Handling VPN_START_REQUESTED")
                        withTimeoutOrNull(9_000L) { AppGraph.controller.start() }
                    }
                    BroadcastAction.VPN_REVOKED.intentAction() -> {
                        GlobalState.log("Handling VPN_REVOKED")
                        withTimeoutOrNull(9_000L) { AppGraph.controller.stop() }
                    }
                }
            } finally {
                runCatching { pending.finish() }
            }
        }
    }
}
