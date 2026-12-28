package com.lclash.app

import android.app.Activity
import android.app.AlarmManager
import android.app.Application
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/**
 * Mirrors FlClash's LightModeScheduler:
 *  - starts the countdown only once the whole app moves to the background
 *  - cancels it as soon as any activity returns to the foreground
 *  - fires only if light mode is still enabled and the core is running
 */
internal class LightModeScheduler(
    private val app: Application,
    delayMinutes: () -> Int?,
    isCoreRunning: () -> Boolean,
    enter: () -> Unit,
) : Application.ActivityLifecycleCallbacks {
    private val handler = Handler(Looper.getMainLooper())
    private val countdown = LightModeCountdown(delayMinutes, isCoreRunning, enter)
    private val alarms = app.getSystemService(AlarmManager::class.java)
    private var alarm: AlarmManager.OnAlarmListener? = null
    private var fallback: Runnable? = null

    fun start() {
        app.registerActivityLifecycleCallbacks(this)
    }

    fun stop() {
        app.unregisterActivityLifecycleCallbacks(this)
        countdown.clear()
        cancel()
    }

    private fun schedule(delay: Long, fire: () -> Unit) {
        // Count time asleep without waking the device. Keep a handler backup for
        // systems that restrict or discard listener alarms in the background.
        val task = Runnable { fire() }
        fallback = task
        handler.postDelayed(task, delay)
        val listener = AlarmManager.OnAlarmListener {
            handler.removeCallbacks(task)
            fire()
        }
        try {
            alarms?.setExact(AlarmManager.ELAPSED_REALTIME, SystemClock.elapsedRealtime() + delay,
                "lclash:light-mode", listener, handler)
            alarm = listener
        } catch (_: SecurityException) {
            // The handler still works without exact alarm access.
        }
    }

    private fun cancel() {
        alarm?.let { alarms?.cancel(it) }
        alarm = null
        fallback?.let { handler.removeCallbacks(it) }
        fallback = null
    }

    override fun onActivityStarted(activity: Activity) {
        countdown.started(activity)
        cancel()
    }

    override fun onActivityStopped(activity: Activity) {
        countdown.stopped(activity, ::schedule)
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
    override fun onActivityResumed(activity: Activity) = Unit
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) = Unit
}
