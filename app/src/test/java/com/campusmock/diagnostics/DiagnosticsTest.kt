package com.campusmock.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class DiagnosticsTest {

    @Before
    fun reset() {
        Diagnostics.clear()
    }

    @Test
    fun logRingKeepsOnlyLast200Entries() {
        repeat(250) { Diagnostics.log("I", "line $it") }
        val logs = Diagnostics.snapshot.value.logs
        assertEquals(Diagnostics.LOG_CAP, logs.size)
        assertEquals("line 50", logs.first().message)
        assertEquals("line 249", logs.last().message)
    }

    @Test
    fun recordInjectionTracksSequenceSuccessAndFailure() {
        val ok = Diagnostics.recordInjection(
            provider = "gps",
            lat = 30.54,
            lon = 114.35,
            accuracy = 5f,
            speed = 1.667f,
            bearing = 90f,
            timeMillis = 1_700_000_000_000L,
            elapsedRealtimeNanos = 1_000_000_000L,
            success = true,
            error = null,
            latencyMs = 1,
            isMockAtInjection = false
        )
        assertEquals(1L, ok.seq)
        assertEquals(1L, Diagnostics.snapshot.value.injectionCount)
        assertEquals(0L, Diagnostics.snapshot.value.injectionFailures)
        assertEquals(ok, Diagnostics.snapshot.value.lastInjection)
        assertTrue(Diagnostics.snapshot.value.logs.last().message.contains("inject#1"))

        val failed = Diagnostics.recordInjection(
            provider = "gps",
            lat = 30.54,
            lon = 114.35,
            accuracy = 5f,
            speed = 1.667f,
            bearing = 90f,
            timeMillis = 1_700_000_000_100L,
            elapsedRealtimeNanos = 1_100_000_000L,
            success = false,
            error = "SecurityException",
            latencyMs = 2,
            isMockAtInjection = false
        )
        assertEquals(2L, failed.seq)
        assertEquals(1L, Diagnostics.snapshot.value.injectionFailures)
        assertFalse(Diagnostics.snapshot.value.lastInjection!!.success)
        assertTrue(Diagnostics.snapshot.value.logs.last().message.contains("FAILED"))

        val network = Diagnostics.recordInjection(
            "network", 30.55, 114.36, 5f, 1f, 0f,
            1_700_000_000_100L, 1_100_000_000L, true, null, 0L, false
        )
        val snapshot = Diagnostics.snapshot.value
        assertEquals(failed, snapshot.lastInjections["gps"])
        assertEquals(network, snapshot.lastInjections["network"])
        assertEquals(network.elapsedRealtimeNanos, failed.elapsedRealtimeNanos)
    }

    @Test
    fun tickTimeoutIsCountedAboveThreshold() {
        Diagnostics.recordTick(1000, 1000)
        assertEquals(0L, Diagnostics.snapshot.value.timeoutCount)
        Diagnostics.recordTick(1700, 1000)
        assertEquals(0L, Diagnostics.snapshot.value.timeoutCount)
        Diagnostics.recordTick(2000, 1000)
        assertEquals(1L, Diagnostics.snapshot.value.timeoutCount)
        assertEquals(2000L, Diagnostics.snapshot.value.lastTickGapMs)
        assertEquals(3L, Diagnostics.snapshot.value.tickCount)
        assertTrue(Diagnostics.snapshot.value.logs.last().message.contains("tickGap"))
    }

    @Test
    fun serviceAndProviderStateAreTracked() {
        Diagnostics.setService(true, false, 500)
        Diagnostics.recordProvider("gps", true, true, "added+enabled")
        Diagnostics.recordProvider("network", false, false, "add failed", "missing")
        val s = Diagnostics.snapshot.value
        assertTrue(s.serviceActive)
        assertFalse(s.servicePaused)
        assertEquals(500L, s.configuredIntervalMs)
        val gps = s.providers.getValue("gps")
        assertTrue(gps.installed)
        assertTrue(gps.enabled)
        assertNull(gps.lastError)
        assertEquals("missing", s.providers.getValue("network").lastError)
    }

    @Test
    fun reportContainsInjectionReadingsAndLogs() {
        Diagnostics.setService(true, false, 1000)
        Diagnostics.recordProvider("gps", true, true, "added+enabled")
        Diagnostics.recordInjection(
            provider = "gps",
            lat = 30.54,
            lon = 114.35,
            accuracy = 5f,
            speed = 1.667f,
            bearing = 90f,
            timeMillis = 1_700_000_000_000L,
            elapsedRealtimeNanos = 1_000_000_000L,
            success = true,
            error = null,
            latencyMs = 1,
            isMockAtInjection = false
        )
        val readings = listOf(
            ProviderReading(
                provider = "gps",
                label = "GPS（系统）",
                available = true,
                enabled = true,
                hasCallback = true,
                lat = 30.54,
                lon = 114.35,
                isMock = true,
                ageMs = 12,
                distanceToInjectionM = 0.3
            ),
            ProviderReading(
                provider = "network",
                label = "Network（系统）",
                available = true,
                enabled = true,
                hasCallback = true,
                lat = 30.53,
                lon = 114.36,
                isMock = false,
                ageMs = 30,
                distanceToInjectionM = 1200.0
            )
        )
        val report = Diagnostics.report(readings)
        assertTrue(report.contains("CampusMock 定位诊断报告"))
        assertTrue(report.contains("inject#1"))
        assertTrue(report.contains("GPS（系统）"))
        assertTrue(report.contains("isMock=true"))
        assertTrue(report.contains("Network（系统）"))
        assertTrue(report.contains("logs ("))
    }

    @Test
    fun clearResetsEverything() {
        Diagnostics.setService(true, false, 1000)
        Diagnostics.recordProvider("gps", true, true, "added")
        Diagnostics.recordInjection(
            "gps", 1.0, 2.0, 5f, 1f, 0f,
            1L, 2L, true, null, 0L, false
        )
        Diagnostics.clear()
        val s = Diagnostics.snapshot.value
        assertEquals(0L, s.injectionCount)
        assertNull(s.lastInjection)
        assertFalse(s.serviceActive)
        assertTrue(s.providers.isEmpty())
        assertTrue(s.logs.isEmpty())
    }
}
