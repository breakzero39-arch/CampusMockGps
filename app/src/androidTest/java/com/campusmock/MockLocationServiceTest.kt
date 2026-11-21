package com.campusmock

import android.Manifest
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.rule.GrantPermissionRule
import com.campusmock.core.Geo
import com.campusmock.core.LatLng
import com.campusmock.core.Oval
import com.campusmock.core.SimConfig
import com.campusmock.service.Engine
import com.campusmock.service.MockLocationService
import com.campusmock.service.MockPermission
import com.campusmock.service.SimPlan
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * On-device foreground-service lifecycle test.
 *
 * Prerequisites (manual):
 *  1. Developer options → Select mock location app → 校园模拟定位.
 *  2. Launch the app once before running this test (Android 12+ blocks FGS starts from
 *     the background), or run the test from Android Studio with the app in the foreground.
 */
@LargeTest
@RunWith(AndroidJUnit4::class)
class MockLocationServiceTest {

    @get:Rule
    val locationPermission: GrantPermissionRule = GrantPermissionRule.grant(
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_COARSE_LOCATION
    )

    @Test
    fun startPauseResumeStopReleasesProvider() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        assumeTrue(
            "Select this app as the mock location app in Developer options first",
            MockPermission.isGranted(context)
        )

        val route = Geo.ellipsePoints(
            Oval(LatLng(30.5402587, 114.3550570), 60.0, 30.0, 0.0),
            90
        )
        Engine.plan = SimPlan(
            siteName = "instrumented-test",
            route = route,
            config = SimConfig(speedKmh = 12.0, clockwise = true, cycles = 0, intervalMs = 200)
        )

        context.startForegroundService(
            Intent(context, MockLocationService::class.java)
                .setAction(MockLocationService.ACTION_START)
        )
        waitUntil("service did not start") { Engine.state.value.active }
        assertTrue(Engine.state.value.position != null)

        context.startService(
            Intent(context, MockLocationService::class.java)
                .setAction(MockLocationService.ACTION_PAUSE)
        )
        waitUntil("service did not pause") { Engine.state.value.paused }

        context.startService(
            Intent(context, MockLocationService::class.java)
                .setAction(MockLocationService.ACTION_RESUME)
        )
        waitUntil("service did not resume") { !Engine.state.value.paused }

        context.startService(
            Intent(context, MockLocationService::class.java)
                .setAction(MockLocationService.ACTION_STOP)
        )
        waitUntil("service did not stop") { !Engine.state.value.active }
        assertFalse(Engine.state.value.active)
    }

    private fun waitUntil(reason: String, timeoutMs: Long = 5_000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return
            Thread.sleep(50)
        }
        throw AssertionError(reason)
    }
}
