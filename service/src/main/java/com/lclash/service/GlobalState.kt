package com.lclash.service

import android.app.Application
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * Process-wide state shared by the native service layer and the Compose app.
 * No request- or account-specific secrets are held here.
 */
object GlobalState : CoroutineScope by CoroutineScope(SupervisorJob() + Dispatchers.Default) {
    const val NOTIFICATION_CHANNEL = "Lclash"
    const val NOTIFICATION_ID = 1
    const val TAG = "Lclash"

    private var appInstance: Application? = null

    val application: Application
        get() = checkNotNull(appInstance) { "GlobalState is not initialized" }

    val packageName: String
        get() = application.packageName

    val receiveBroadcastPermission: String
        get() = "$packageName.permission.RECEIVE_BROADCASTS"

    fun init(application: Application) {
        appInstance = application
    }

    fun log(text: String) {
        Log.d(TAG, text)
    }

    fun log(tag: String, text: String) {
        Log.d(tag, text)
    }

    fun toast(text: String?) {
        if (text.isNullOrBlank()) return
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(application, text, Toast.LENGTH_SHORT).show()
        }
    }
}
