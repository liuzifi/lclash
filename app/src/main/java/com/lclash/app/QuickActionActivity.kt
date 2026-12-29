package com.lclash.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import com.lclash.app.service.RunState
import com.lclash.service.GlobalState

/**
 * Invisible trampoline used by notification actions and PendingIntents.
 * Actions: `<applicationId>.action.START`, `.STOP`, `.TOGGLE`.
 */
class QuickActionActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        dispatch(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        dispatch(intent)
    }

    private fun dispatch(intent: Intent?) {
        lifecycleScope.launch {
            if (intent?.action == StatusWidget.TOGGLE) {
                AppGraph.repository.awaitInitialized()
                if (AppGraph.repository.profiles.value.isEmpty() && AppGraph.controller.runState.value == RunState.STOPPED) {
                    startActivity(Intent(this@QuickActionActivity, MainActivity::class.java))
                    finish()
                    return@launch
                }
            }
            handleIntent(intent)
            finish()
        }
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
