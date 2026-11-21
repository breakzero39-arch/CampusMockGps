package com.campusmock.core

/**
 * Distance-progress state machine. Pure Kotlin so it can be unit-tested without Android.
 *
 * [totalCycles] == 0 means run forever. When a finite plan completes, [finished] becomes true and
 * [travelledM] resets to 0 so callers report the start point.
 */
class RoutePlayer(val lengthM: Double, val totalCycles: Int) {
    init {
        require(lengthM > 0.0) { "length must be positive" }
        require(totalCycles >= 0) { "cycles must be >= 0" }
    }

    var travelledM: Double = 0.0
        private set

    var completedCycles: Int = 0
        private set

    var finished: Boolean = false
        private set

    var totalDistanceM: Double = 0.0
        private set

    fun advance(dtSeconds: Double, speedMps: Double) {
        if (finished || dtSeconds <= 0.0 || speedMps <= 0.0) return
        val delta = dtSeconds * speedMps
        totalDistanceM += delta
        travelledM += delta
        while (travelledM >= lengthM && !finished) {
            travelledM -= lengthM
            completedCycles++
            if (totalCycles > 0 && completedCycles >= totalCycles) {
                finished = true
                travelledM = 0.0
                totalDistanceM = totalCycles * lengthM
            }
        }
    }

    fun remainingCycles(): Int? =
        if (totalCycles == 0) null else (totalCycles - completedCycles).coerceAtLeast(0)
}

/** Wall-clock accumulator that only runs while the simulation is active. */
class RunClock {
    private var accumulatedMs: Long = 0L
    private var startedAt: Long? = null

    val running: Boolean
        @Synchronized get() = startedAt != null

    @Synchronized
    fun start(nowMs: Long) {
        if (startedAt == null) startedAt = nowMs
    }

    @Synchronized
    fun pause(nowMs: Long) {
        val started = startedAt ?: return
        accumulatedMs += (nowMs - started).coerceAtLeast(0L)
        startedAt = null
    }

    @Synchronized
    fun reset() {
        accumulatedMs = 0L
        startedAt = null
    }

    @Synchronized
    fun elapsedMs(nowMs: Long): Long =
        accumulatedMs + (startedAt?.let { (nowMs - it).coerceAtLeast(0L) } ?: 0L)
}
