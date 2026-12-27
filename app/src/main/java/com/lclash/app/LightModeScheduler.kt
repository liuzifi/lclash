package com.lclash.app

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import com.lclash.app.data.AppSettings

/**
 * Mirrors FlClash's LightModeScheduler:
 *  - starts the countdown only once the whole app moves to the background
 *  - cancels it as soon as any activity returns to the foreground
 *  - fires only if light mode is still enabled and the core is running
 */
internal class LightModeScheduler(
    private val app: Application,
    private val readSetting: () -> AppSettings,
    private val isCoreRunning: () -> Boolean,
    private val enter: () -> Unit,
) : Application.ActivityLifecycleCallbacks {
    private val handler = Handler(Looper.getMainLooper())
    private var startedActivities = 0
    private var scheduled = false
    private var entering = false

    private val fire = Runnable {
        scheduled = false
        val setting = readSetting()
        if (!setting.lightMode || !isCoreRunning()) return@Runnable
        entering = true
        enter()
    }

    fun start() {
        app.registerActivityLifecycleCallbacks(this)
    }

    fun stop() {
        app.unregisterActivityLifecycleCallbacks(this)
        cancel()
    }

    private fun schedule() {
        if (scheduled || entering) return
        val setting = readSetting()
        if (!setting.lightMode) return
        scheduled = true
        handler.postDelayed(fire, setting.lightModeDelayMinutes * 60_000L)
    }

    private fun cancel() {
        if (!scheduled) return
        handler.removeCallbacks(fire)
        scheduled = false
    }

    override fun onActivityStarted(activity: Activity) {
        startedActivities += 1
        if (startedActivities == 1) cancel()
    }

    override fun onActivityStopped(activity: Activity) {
        startedActivities = (startedActivities - 1).coerceAtLeast(0)
        if (startedActivities == 0) schedule()
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
    override fun onActivityResumed(activity: Activity) = Unit
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) = Unit
}
