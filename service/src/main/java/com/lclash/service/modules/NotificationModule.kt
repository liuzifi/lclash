package com.lclash.service.modules

import android.app.Notification.FOREGROUND_SERVICE_IMMEDIATE
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.getSystemService
import com.lclash.service.Components
import com.lclash.service.GlobalState
import com.lclash.service.QuickAction
import com.lclash.service.R
import com.lclash.service.ServiceConfig
import com.lclash.service.intent
import com.lclash.service.models.NotificationParams
import com.lclash.service.quickActionIntent
import com.lclash.service.receiveBroadcastFlow
import com.lclash.service.startForegroundCompat
import com.lclash.service.toPendingIntent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch

private data class ExtendedNotificationParams(
    val title: String,
    val contentText: String?,
    val stopText: String,
)

private val NotificationParams.extended: ExtendedNotificationParams
    get() {
        val lines = title.split('\n', limit = 2)
        return ExtendedNotificationParams(
            title = lines.first().trim().ifEmpty { "Lclash" },
            contentText = lines.getOrNull(1)?.trim()?.takeIf(String::isNotEmpty),
            stopText = stopText.ifBlank { "STOP" },
        )
    }

internal class NotificationModule(
    private val service: Service,
    private val scope: CoroutineScope,
) : ServiceModule {
    override fun start() {
        update(ServiceConfig.notificationParams.value.extended)
        scope.launch {
            val screenFlow = service.receiveBroadcastFlow {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
            }.map { intent ->
                intent.action == Intent.ACTION_SCREEN_ON
            }.onStart {
                emit(isScreenOn())
            }

            combine(
                flow {
                    while (true) {
                        delay(1_000)
                        emit(Unit)
                    }
                },
                ServiceConfig.notificationParams,
                screenFlow,
            ) { _, params, screenOn ->
                params.takeIf { screenOn }?.extended
            }.filterNotNull()
                .distinctUntilChanged()
                .collect(::update)
        }
    }

    private fun isScreenOn() =
        service.getSystemService<PowerManager>()?.isInteractive ?: true

    private val notificationBuilder: NotificationCompat.Builder by lazy {
        val intent = Intent().setComponent(Components.mainActivity)
        NotificationCompat.Builder(service, GlobalState.NOTIFICATION_CHANNEL).apply {
            setSmallIcon(R.drawable.ic_service)
            setContentTitle("Lclash")
            setContentIntent(intent.toPendingIntent(requestCode = 100))
            setPriority(NotificationCompat.PRIORITY_LOW)
            setCategory(NotificationCompat.CATEGORY_SERVICE)
            setOngoing(true)
            setShowWhen(true)
            setOnlyAlertOnce(true)
            setSilent(true)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                foregroundServiceBehavior = FOREGROUND_SERVICE_IMMEDIATE
            }
        }
    }

    private fun update(params: ExtendedNotificationParams) {
        val notification = notificationBuilder
            .setContentTitle(params.title)
            .setContentText(params.contentText)
            .clearActions()
            .addAction(
                0,
                params.stopText,
                quickActionIntent(QuickAction.STOP).toPendingIntent(requestCode = 101),
            )
            .build()
        service.startForegroundCompat(notification)
    }

    @Suppress("DEPRECATION")
    override fun stop() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            service.stopForeground(Service.STOP_FOREGROUND_REMOVE)
        } else {
            service.stopForeground(true)
        }
    }
}
