package com.lclash.app

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.net.VpnService as SystemVpnService
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.lclash.app.service.RunState

/** Quick Settings tile: toggles the VPN and reflects core state. */
class TileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        syncTile()
    }

    override fun onClick() {
        super.onClick()
        val state = AppGraph.controller.runState.value
        when {
            state == RunState.STARTED || state == RunState.STARTING -> {
                AppGraph.controller.requestStop()
            }
            SystemVpnService.prepare(this) != null -> requestVpnPermission()
            else -> AppGraph.controller.requestStart()
        }
        syncTile()
    }

    private fun requestVpnPermission() {
        val intent = Intent(this, MainActivity::class.java).apply {
            action = MainActivity.ACTION_REQUEST_VPN
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val pending = PendingIntent.getActivity(
                this,
                0,
                intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            startActivityAndCollapse(pending)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    @SuppressLint("SetTextI18n")
    private fun syncTile() {
        val tile = qsTile ?: return
        val state = AppGraph.controller.runState.value
        tile.state = when (state) {
            RunState.STARTED, RunState.STARTING -> Tile.STATE_ACTIVE
            else -> Tile.STATE_INACTIVE
        }
        tile.label = "Lclash"
        tile.contentDescription = when (state) {
            RunState.STARTED -> "Lclash 已连接"
            RunState.STARTING -> "Lclash 启动中"
            RunState.STOPPING -> "Lclash 停止中"
            RunState.STOPPED -> "Lclash 未连接"
        }
        tile.updateTile()
    }
}
