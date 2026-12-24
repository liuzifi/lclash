package com.lclash.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import com.lclash.app.service.RunState
import com.lclash.service.GlobalState

/**
 * Invisible trampoline used by notification actions and PendingIntents.
 * Actions: `<applicationId>.action.START`, `.STOP`, `.TOGGLE`.
 */
class QuickActionActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleIntent(intent)
        finish()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
        finish()
    }

    private fun handleIntent(intent: Intent?) {
        val action = intent?.action ?: return
        val suffix = action.substringAfterLast('.').uppercase()
        GlobalState.log("QuickAction: $suffix")
        when (suffix) {
            "START" -> if (AppGraph.controller.runState.value == RunState.STOPPED) {
                AppGraph.controller.requestStart()
            }
            "STOP" -> AppGraph.controller.requestStop()
            "TOGGLE" -> AppGraph.controller.requestToggle()
        }
    }
}
