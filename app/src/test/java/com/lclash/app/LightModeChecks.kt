package com.lclash.app

// Standalone JVM checks with deterministic delivery of delayed callbacks.
fun main() {
    var minutes: Int? = null
    var running = true
    var entered = 0
    val countdown = LightModeCountdown({ minutes }, { running }, { entered++ })
    val main = Any()
    val scanner = Any()
    val tasks = mutableListOf<Pair<Long, () -> Unit>>()
    fun stop(activity: Any) = countdown.stopped(activity) { delay, fire -> tasks += delay to fire }
    fun background(): () -> Unit {
        val before = tasks.size
        countdown.started(main)
        stop(main)
        check(tasks.size == before + 1)
        return tasks.last().second
    }

    countdown.started(main)
    stop(main)
    check(tasks.isEmpty())
    minutes = 5
    countdown.started(main)
    countdown.started(scanner)
    stop(main)
    check(tasks.isEmpty())
    stop(scanner)
    stop(scanner)
    check(tasks.single().first == 300_000L)
    countdown.started(main)
    tasks.single().second()
    check(entered == 0)
    stop(main)
    tasks.first().second()
    check(entered == 0)
    val fire = tasks.last().second
    fire()
    fire()
    check(entered == 1)

    val disabled = background()
    minutes = null
    disabled()
    check(entered == 1)
    minutes = 1
    val disconnected = background()
    check(tasks.last().first == 60_000L)
    running = false
    disconnected()
    check(entered == 1)
    minutes = 60
    val destroyed = background()
    check(tasks.last().first == 3_600_000L)
    countdown.clear()
    running = true
    destroyed()
    check(entered == 1)
    background().invoke()
    check(entered == 2)
    println("Light mode checks passed")
}
