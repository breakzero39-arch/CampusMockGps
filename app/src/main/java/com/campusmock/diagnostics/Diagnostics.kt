package com.campusmock.diagnostics

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val TIME_FORMAT: DateTimeFormatter =
    DateTimeFormatter.ofPattern("HH:mm:ss.SSS").withZone(ZoneId.systemDefault())

fun formatTime(millis: Long): String = TIME_FORMAT.format(Instant.ofEpochMilli(millis))

data class DiagLog(val atMillis: Long, val level: String, val message: String) {
    fun format(): String = "${formatTime(atMillis)} $level $message"
}

data class InjectionRecord(
    val seq: Long,
    val atMillis: Long,
    val elapsedRealtimeNanos: Long,
    val provider: String,
    val lat: Double,
    val lon: Double,
    val accuracy: Float,
    val speed: Float,
    val bearing: Float,
    val success: Boolean,
    val error: String?,
    val latencyMs: Long,
    /** isMock on the object built by this app before the system re-delivers it. */
    val isMockAtInjection: Boolean
)

data class ProviderState(
    val installed: Boolean = false,
    val enabled: Boolean = false,
    val lastEvent: String? = null,
    val lastError: String? = null
)

/** A snapshot of one location source as observed by the diagnostics page. Pure data. */
data class ProviderReading(
    val provider: String,
    val label: String,
    val available: Boolean = false,
    val enabled: Boolean = false,
    val hasCallback: Boolean = false,
    val lat: Double? = null,
    val lon: Double? = null,
    val accuracy: Float? = null,
    val speed: Float? = null,
    val bearing: Float? = null,
    val isMock: Boolean? = null,
    val ageMs: Long? = null,
    val distanceToInjectionM: Double? = null,
    val error: String? = null,
    val updatedAtMillis: Long? = null
)

data class DiagnosticsSnapshot(
    val injectionCount: Long = 0,
    val injectionFailures: Long = 0,
    val lastInjections: Map<String, InjectionRecord> = emptyMap(),
    val configuredIntervalMs: Long = 0,
    val lastTickGapMs: Long = 0,
    val tickCount: Long = 0,
    val timeoutCount: Long = 0,
    /** Real steps consumed from the step detector (sensor-driven mode only). */
    val stepCount: Long = 0,
    val providers: Map<String, ProviderState> = emptyMap(),
    val serviceActive: Boolean = false,
    val servicePaused: Boolean = false,
    val logs: List<DiagLog> = emptyList()
) {
    val lastInjection: InjectionRecord? get() = lastInjections["gps"]
}

/**
 * In-memory diagnostics store shared by the service and the diagnostics page.
 * Nothing here is persisted or uploaded; it lives only for the app process lifetime.
 */
object Diagnostics {
    const val LOG_CAP = 200
    private val lock = Any()
    private var current = DiagnosticsSnapshot()
    private val _snapshot = MutableStateFlow(current)
    val snapshot = _snapshot.asStateFlow()
    private var injectionSeq = 0L

    private fun mutate(block: (DiagnosticsSnapshot) -> DiagnosticsSnapshot) {
        synchronized(lock) {
            current = block(current)
            _snapshot.value = current
        }
    }

    private fun appendLog(
        logs: List<DiagLog>,
        level: String,
        message: String,
        atMillis: Long = System.currentTimeMillis()
    ): List<DiagLog> {
        val next = logs + DiagLog(atMillis, level, message)
        return if (next.size > LOG_CAP) next.takeLast(LOG_CAP) else next
    }

    fun log(level: String, message: String) {
        mutate { it.copy(logs = appendLog(it.logs, level, message)) }
    }

    fun setService(active: Boolean, paused: Boolean, intervalMs: Long? = null) {
        mutate { s ->
            val interval = intervalMs ?: s.configuredIntervalMs
            val changed = s.serviceActive != active ||
                s.servicePaused != paused ||
                (intervalMs != null && intervalMs != s.configuredIntervalMs)
            val logs = if (changed) {
                appendLog(
                    s.logs,
                    "I",
                    "service active=$active paused=$paused interval=${interval}ms"
                )
            } else {
                s.logs
            }
            s.copy(
                serviceActive = active,
                servicePaused = paused,
                configuredIntervalMs = interval,
                logs = logs
            )
        }
    }

    fun recordProvider(
        provider: String,
        installed: Boolean,
        enabled: Boolean,
        event: String,
        error: String? = null
    ) {
        mutate { s ->
            s.copy(
                providers = s.providers + (provider to ProviderState(installed, enabled, event, error)),
                logs = appendLog(
                    s.logs,
                    if (error == null) "I" else "E",
                    "provider $provider $event" + (error?.let { ": $it" } ?: "")
                )
            )
        }
    }

    fun recordInjection(
        provider: String,
        lat: Double,
        lon: Double,
        accuracy: Float,
        speed: Float,
        bearing: Float,
        timeMillis: Long,
        elapsedRealtimeNanos: Long,
        success: Boolean,
        error: String?,
        latencyMs: Long,
        isMockAtInjection: Boolean
    ): InjectionRecord {
        synchronized(lock) {
            val seq = ++injectionSeq
            val record = InjectionRecord(
                seq = seq,
                atMillis = timeMillis,
                elapsedRealtimeNanos = elapsedRealtimeNanos,
                provider = provider,
                lat = lat,
                lon = lon,
                accuracy = accuracy,
                speed = speed,
                bearing = bearing,
                success = success,
                error = error,
                latencyMs = latencyMs,
                isMockAtInjection = isMockAtInjection
            )
            val line = if (success) {
                "inject#$seq provider=$provider lat=${fmt6(lat)} lon=${fmt6(lon)} " +
                    "acc=$accuracy speed=$speed bear=$bearing t=$timeMillis " +
                    "et=$elapsedRealtimeNanos isMockInjected=$isMockAtInjection latency=${latencyMs}ms"
            } else {
                "inject#$seq FAILED provider=$provider error=${error ?: "unknown"} " +
                    "latency=${latencyMs}ms"
            }
            current = current.copy(
                injectionCount = current.injectionCount + 1,
                injectionFailures = current.injectionFailures + if (success) 0 else 1,
                lastInjections = current.lastInjections + (provider to record),
                logs = appendLog(
                    current.logs,
                    if (success) "D" else "E",
                    line,
                    atMillis = timeMillis
                )
            )
            _snapshot.value = current
            return record
        }
    }

    fun recordTick(gapMs: Long, configuredMs: Long) {
        mutate { s ->
            val timeout = configuredMs > 0 &&
                gapMs > configuredMs * 3 / 2 + 250
            s.copy(
                tickCount = s.tickCount + 1,
                lastTickGapMs = gapMs,
                configuredIntervalMs = configuredMs,
                timeoutCount = s.timeoutCount + if (timeout) 1 else 0,
                logs = if (timeout) {
                    appendLog(
                        s.logs,
                        "W",
                        "tickGap actual=${gapMs}ms configured=${configuredMs}ms timeout"
                    )
                } else {
                    s.logs
                }
            )
        }
    }

    fun recordSteps(steps: Int) {
        if (steps <= 0) return
        mutate { it.copy(stepCount = it.stepCount + steps) }
    }

    fun clear() {
        synchronized(lock) {
            injectionSeq = 0L
            current = DiagnosticsSnapshot()
            _snapshot.value = current
        }
    }

    /** Local-only textual report for the diagnostics page's copy button. */
    fun report(readings: List<ProviderReading> = emptyList()): String {
        val s = synchronized(lock) { current }
        return buildString {
            appendLine("CampusMock 定位诊断报告")
            appendLine("generated=${formatTime(System.currentTimeMillis())}")
            appendLine("service active=${s.serviceActive} paused=${s.servicePaused}")
            for ((name, provider) in s.providers) {
                appendLine(
                    "provider=$name installed=${provider.installed} enabled=${provider.enabled} " +
                        "event=${provider.lastEvent ?: "-"} error=${provider.lastError ?: "-"}"
                )
            }
            appendLine("injections=${s.injectionCount} failures=${s.injectionFailures}")
            for (i in s.lastInjections.values) {
                appendLine(
                    "lastInjection=#${i.seq} provider=${i.provider} " +
                        "lat=${fmt6(i.lat)} lon=${fmt6(i.lon)} acc=${i.accuracy} " +
                        "speed=${i.speed} bear=${i.bearing} success=${i.success} " +
                        "error=${i.error ?: "-"} latency=${i.latencyMs}ms " +
                        "isMockAtInjection=${i.isMockAtInjection}"
                )
            }
            appendLine(
                "ticks=${s.tickCount} lastGap=${s.lastTickGapMs}ms " +
                    "configured=${s.configuredIntervalMs}ms timeouts=${s.timeoutCount} " +
                    "steps=${s.stepCount}"
            )
            if (readings.isNotEmpty()) {
                appendLine("system callbacks:")
                for (r in readings) {
                    appendLine(
                        "- ${r.label} provider=${r.provider} available=${r.available} " +
                            "enabled=${r.enabled} callback=${r.hasCallback} " +
                            "lat=${r.lat?.let { fmt6(it) } ?: "-"} " +
                            "lon=${r.lon?.let { fmt6(it) } ?: "-"} " +
                            "acc=${r.accuracy ?: "-"} speed=${r.speed ?: "-"} " +
                            "isMock=${r.isMock ?: "-"} age=${r.ageMs ?: "-"}ms " +
                            "distToInjection=${r.distanceToInjectionM?.let { fmt2(it) } ?: "-"}m " +
                            "error=${r.error ?: "-"}"
                    )
                }
            }
            appendLine("logs (${s.logs.size}/$LOG_CAP):")
            s.logs.forEach { appendLine(it.format()) }
        }
    }

    private fun fmt6(value: Double): String = String.format(Locale.US, "%.6f", value)
    private fun fmt2(value: Double): String = String.format(Locale.US, "%.2f", value)
}
