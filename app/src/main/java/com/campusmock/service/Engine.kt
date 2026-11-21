package com.campusmock.service

import com.campusmock.core.LatLng
import com.campusmock.core.SimConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

data class SimPlan(
    val siteName: String,
    val route: List<LatLng>,
    val config: SimConfig
)

/**
 * Process-local bridge between the UI and the foreground service. The service runs in the same
 * process, so a shared singleton is enough; nothing is persisted or sent anywhere.
 */
object Engine {
    data class Snapshot(
        val active: Boolean = false,
        val paused: Boolean = false,
        val position: LatLng? = null,
        val distanceM: Double = 0.0,
        val lapDistanceM: Double = 0.0,
        val elapsedMs: Long = 0L,
        val completedCycles: Int = 0,
        val lapLengthM: Double = 0.0,
        val speedMps: Double = 0.0,
        val message: String? = null
    ) {
        val running: Boolean get() = active && !paused
    }

    val state = MutableStateFlow(Snapshot())

    @Volatile
    var plan: SimPlan? = null

    fun clearMessage() {
        state.update { it.copy(message = null) }
    }

    fun reportError(message: String) {
        plan = null
        state.value = state.value.copy(active = false, paused = false, message = message, position = null)
    }
}
