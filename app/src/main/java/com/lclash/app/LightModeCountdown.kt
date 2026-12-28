package com.lclash.app

/** Main-thread only. A callback queued before cancellation can still be delivered. */
internal class LightModeCountdown(
    private val delayMinutes: () -> Int?,
    private val isCoreRunning: () -> Boolean,
    private val enter: () -> Unit,
) {
    private val visible = mutableSetOf<Any>()
    private var pending: Any? = null

    fun started(activity: Any) {
        visible += activity
        pending = null
    }

    fun stopped(activity: Any, schedule: (Long, () -> Unit) -> Unit) {
        if (!visible.remove(activity) || visible.isNotEmpty()) return
        val minutes = delayMinutes() ?: return
        val token = Any()
        pending = token
        schedule(minutes.coerceIn(1, 60) * 60_000L) {
            if (pending === token && visible.isEmpty()) {
                pending = null
                if (delayMinutes() != null && isCoreRunning()) enter()
            }
        }
    }

    fun clear() {
        pending = null
        visible.clear()
    }
}
