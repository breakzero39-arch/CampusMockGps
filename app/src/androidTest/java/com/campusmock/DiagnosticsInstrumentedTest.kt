package com.campusmock

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import com.campusmock.core.Geo
import com.campusmock.core.LatLng
import com.campusmock.core.Oval
import com.campusmock.core.SimConfig
import com.campusmock.diagnostics.Diagnostics
import com.campusmock.diagnostics.LocationDiagnostics
import com.campusmock.service.Engine
import com.campusmock.service.MockLocationService
import com.campusmock.service.MockPermission
import com.campusmock.service.SimPlan
import com.google.android.gms.location.LocationServices
import com.google.android.gms.tasks.Tasks
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Device tests for the diagnostics V1 contract.
 *
 * Prerequisites:
 *  - Developer options → 位置信息 → 选择模拟位置信息应用 → 校园模拟定位.
 *  - ColorOS: 应用详情 → 耗电管理 → 完全允许后台行为 (for the background test).
 *  - The app must be allowed to start an FGS; the test brings MainActivity to the foreground.
 */
@LargeTest
@RunWith(AndroidJUnit4::class)
class DiagnosticsInstrumentedTest {

    @get:Rule
    val locationPermission: GrantPermissionRule = GrantPermissionRule.grant(
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_COARSE_LOCATION
    )

    private val context: Context = ApplicationProvider.getApplicationContext()
    private var scenario: ActivityScenario<MainActivity>? = null

    @Before
    fun setUp() {
        Diagnostics.clear()
    }

    companion object {
        private val ROUTE = Geo.ellipsePoints(
            Oval(LatLng(30.5402587, 114.3550570), 40.0, 20.0, 0.0),
            60
        )
    }

    @After
    fun tearDown() {
        runCatching { stopSimulation() }
        scenario?.close()
        scenario = null
        Diagnostics.clear()
    }

    @Test
    fun gpsMockIsDeliveredToTheSystem() {
        assumeMockReady()
        startSimulation()

        val last = Diagnostics.snapshot.value.lastInjection
        assertNotNull("服务没有产生注入记录", last)

        val lm = context.getSystemService(LocationManager::class.java)
        val latch = CountDownLatch(1)
        val delivered = AtomicReference<Location?>()
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                if (isMock(location)) {
                    delivered.set(location)
                    latch.countDown()
                }
            }

            override fun onProviderEnabled(provider: String) = Unit
            override fun onProviderDisabled(provider: String) = Unit

            @Deprecated("Deprecated in the platform")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
        }

        try {
            lm.requestLocationUpdates(
                LocationManager.GPS_PROVIDER,
                0L,
                0f,
                listener,
                Looper.getMainLooper()
            )
            assertTrue("6 秒内没有收到 mock GPS 回调", latch.await(6, TimeUnit.SECONDS))
            val location = delivered.get()!!
            assertTrue("系统回调 isMock 应为 true", isMock(location))
            val injection = Diagnostics.snapshot.value.lastInjection!!
            val distance = Geo.distance(
                LatLng(location.latitude, location.longitude),
                LatLng(injection.lat, injection.lon)
            )
            assertTrue(
                "系统回调与最后注入点相差 ${"%.1f".format(distance)} m",
                distance < 100.0
            )
        } finally {
            lm.removeUpdates(listener)
            stopSimulation()
        }
    }

    @Test
    fun diagnosticsReadsGpsNetworkAndFrameworkFused() {
        assumeMockReady()
        startSimulation()

        val diagnostics = LocationDiagnostics(context)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        try {
            instrumentation.runOnMainSync { diagnostics.start() }
            val expected = buildList {
                add(LocationManager.GPS_PROVIDER)
                add(LocationManager.NETWORK_PROVIDER)
                if (Build.VERSION.SDK_INT >= 31) add(LocationManager.FUSED_PROVIDER)
                if (diagnostics.readings.value.any { it.provider == "google-flp" && it.available }) {
                    add("google-flp")
                }
            }
            for (provider in expected) {
                waitUntil("$provider 没有收到与写入点一致的模拟位置", 8_000) {
                    val reading = diagnostics.readings.value.firstOrNull { it.provider == provider }
                    reading?.hasCallback == true && reading.isMock == true &&
                        (reading.distanceToInjectionM ?: Double.MAX_VALUE) < 10.0
                }
            }
            val readings = diagnostics.readings.value
            for (reading in readings) {
                assertTrue(reading.lat == null || reading.lat in -90.0..90.0)
                assertTrue(reading.lon == null || reading.lon in -180.0..180.0)
                println(
                    "DIAG ${reading.label} provider=${reading.provider} " +
                        "available=${reading.available} enabled=${reading.enabled} " +
                        "callback=${reading.hasCallback} lat=${reading.lat} " +
                        "lon=${reading.lon} isMock=${reading.isMock} " +
                        "age=${reading.ageMs} distanceToInjection=${reading.distanceToInjectionM} " +
                        "error=${reading.error}"
                )
            }
            val gps = readings.first { it.provider == LocationManager.GPS_PROVIDER }
            assertTrue("GPS 回调应为 mock", gps.isMock == true)
        } finally {
            instrumentation.runOnMainSync { diagnostics.close() }
            stopSimulation()
        }
    }

    @Test
    fun stopReleasesProviderAndStopsInjection() {
        assumeMockReady()
        startSimulation()
        waitUntil("没有注入记录", 5_000) {
            Diagnostics.snapshot.value.lastInjection != null
        }
        val googleEnabled = Diagnostics.snapshot.value.providers["google-flp"]?.enabled == true
        val usedProviders = Diagnostics.snapshot.value.providers.filterValues { it.installed }.keys
        stopSimulation()

        assertFalse("停止后服务仍处于 active", Engine.state.value.active)
        waitUntil("停止后仍有测试定位来源在运行", 8_000) {
            Diagnostics.snapshot.value.providers.values.none { it.installed }
        }
        val count = Diagnostics.snapshot.value.injectionCount
        Thread.sleep(1_500)
        assertEquals("停止后仍在注入", count, Diagnostics.snapshot.value.injectionCount)

        val lm = context.getSystemService(LocationManager::class.java)
        for (provider in usedProviders.intersect(lm.allProviders.toSet())) {
            val last = lm.getLastKnownLocation(provider)
            assertFalse("$provider 停止后仍提供缓存的模拟位置", last != null && isMock(last))
        }
        if (googleEnabled) {
            val client = LocationServices.getFusedLocationProviderClient(context)
            val last = Tasks.await(client.lastLocation, 5, TimeUnit.SECONDS)
            assertFalse("Google Play 停止后仍提供缓存的模拟位置", last != null && isMock(last))
        }
        val gotMock = AtomicBoolean(false)
        val latch = CountDownLatch(1)
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                if (isMock(location)) {
                    gotMock.set(true)
                    latch.countDown()
                }
            }

            override fun onProviderEnabled(provider: String) = Unit
            override fun onProviderDisabled(provider: String) = Unit

            @Deprecated("Deprecated in the platform")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
        }
        try {
            lm.requestLocationUpdates(
                LocationManager.GPS_PROVIDER,
                0L,
                0f,
                listener,
                Looper.getMainLooper()
            )
            latch.await(2, TimeUnit.SECONDS)
            assertFalse("停止后仍收到 mock 位置", gotMock.get())
        } finally {
            lm.removeUpdates(listener)
        }
    }

    @Test
    fun backgroundSwitchKeepsInjectingWhenOemAllowsIt() {
        assumeMockReady()
        startSimulation()
        val before = Diagnostics.snapshot.value.injectionCount
        InstrumentationRegistry.getInstrumentation().uiAutomation
            .performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
        Thread.sleep(10_000)
        val after = Diagnostics.snapshot.value.injectionCount
        stopSimulation()
        assertTrue(
            "后台注入中断（ColorOS 需完全允许后台行为）：before=$before after=$after",
            after > before
        )
    }

    private fun assumeMockReady() {
        assumeTrue(
            "先在开发者选项 → 位置信息中选择本应用为模拟位置信息应用",
            MockPermission.isGranted(context)
        )
    }

    private fun startSimulation() {
        // Bring the app to the foreground so Android 12+ allows starting a location FGS.
        scenario?.close()
        scenario = ActivityScenario.launch(MainActivity::class.java)
        Thread.sleep(500)

        Engine.plan = SimPlan(
            siteName = "diagnostics-test",
            route = ROUTE,
            config = SimConfig(
                speedKmh = 12.0,
                clockwise = true,
                cycles = 0,
                intervalMs = 200
            )
        )
        context.startForegroundService(
            Intent(context, MockLocationService::class.java)
                .setAction(MockLocationService.ACTION_START)
        )
        waitUntil("服务没有产生首次注入", 6_000) {
            Diagnostics.snapshot.value.lastInjection != null
        }
    }

    private fun stopSimulation() {
        context.startService(
            Intent(context, MockLocationService::class.java)
                .setAction(MockLocationService.ACTION_STOP)
        )
        waitUntil("服务没有停止", 6_000) { !Engine.state.value.active }
    }

    private fun waitUntil(reason: String, timeoutMs: Long, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return
            Thread.sleep(50)
        }
        throw AssertionError(reason)
    }

    @Suppress("DEPRECATION")
    private fun isMock(location: Location): Boolean =
        if (Build.VERSION.SDK_INT >= 31) location.isMock else location.isFromMockProvider
}
