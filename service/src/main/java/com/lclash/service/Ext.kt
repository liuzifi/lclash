package com.lclash.service

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
import android.os.Build
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

val ComponentName.intent: Intent
    get() = Intent().setComponent(this)

fun quickActionIntent(action: QuickAction): Intent =
    Components.quickActionActivity.intent.apply {
        this.action = "${GlobalState.packageName}.action.${action.name}"
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
    }

fun BroadcastAction.intent(): Intent = Intent("${GlobalState.packageName}.intent.action.$name").apply {
    component = Components.serviceBroadcastReceiver
}

fun BroadcastAction.sendBroadcast() {
    val intent = intent()
    GlobalState.log("Send broadcast: ${intent.action}")
    GlobalState.application.sendBroadcast(intent)
}

fun Intent.toPendingIntent(requestCode: Int = action?.hashCode() ?: 0): PendingIntent =
    PendingIntent.getActivity(
        GlobalState.application,
        requestCode,
        this,
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

fun Service.ensureNotificationChannel() {
    val manager = getSystemService(NotificationManager::class.java) ?: return
    if (manager.getNotificationChannel(GlobalState.NOTIFICATION_CHANNEL) == null) {
        val channel = NotificationChannel(
            GlobalState.NOTIFICATION_CHANNEL,
            "Lclash service",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "VPN / proxy foreground service"
            setShowBadge(false)
            enableLights(false)
            enableVibration(false)
            setSound(null, null)
        }
        manager.createNotificationChannel(channel)
    }
}

fun Service.startForegroundCompat(notification: Notification) {
    ensureNotificationChannel()
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        startForeground(
            GlobalState.NOTIFICATION_ID,
            notification,
            FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
        )
    } else {
        startForeground(GlobalState.NOTIFICATION_ID, notification)
    }
}

@SuppressLint("UnspecifiedRegisterReceiverFlag")
fun Context.registerReceiverCompat(receiver: BroadcastReceiver, filter: IntentFilter) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
    } else {
        registerReceiver(receiver, filter)
    }
}

fun Context.receiveBroadcastFlow(configure: IntentFilter.() -> Unit): Flow<Intent> = callbackFlow {
    val filter = IntentFilter().apply(configure)
    val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent != null) {
                trySend(intent)
            }
        }
    }
    registerReceiverCompat(receiver, filter)
    awaitClose {
        runCatching { unregisterReceiver(receiver) }
    }
}


fun BroadcastAction.intentAction(): String = "${GlobalState.packageName}.intent.action.$name"