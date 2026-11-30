package com.campusmock.core

import org.junit.Assert.assertEquals
import org.junit.Test

class SensorMotionTest {

    @Test
    fun noStepsMeansNoMovement() {
        assertEquals(0.0, stepSpeedMps(0, 1.0), 1e-9)
        assertEquals(0.0, stepSpeedMps(-3, 1.0), 1e-9)
    }

    @Test
    fun stepsOverIntervalConvertToSpeed() {
        // 2 steps in 1 s at 0.7 m/step = 1.4 m/s
        assertEquals(1.4, stepSpeedMps(2, 1.0), 1e-9)
        // same steps over 2 s = half the speed
        assertEquals(0.7, stepSpeedMps(2, 2.0), 1e-9)
    }

    @Test
    fun nonPositiveIntervalIsIgnored() {
        assertEquals(0.0, stepSpeedMps(5, 0.0), 1e-9)
        assertEquals(0.0, stepSpeedMps(5, -1.0), 1e-9)
    }

    @Test
    fun cadenceAndSpeedAreInverse() {
        assertEquals(4.62, speedKmhForCadence(110.0), 1e-9)
        assertEquals(110.0, cadenceForSpeedKmh(speedKmhForCadence(110.0)), 1e-9)
        assertEquals(0.0, cadenceForSpeedKmh(0.0), 1e-9)
        // 6 km/h at 0.7 m/step is ~143 steps per minute
        assertEquals(142.857, cadenceForSpeedKmh(6.0), 1e-3)
    }

    /** speed x dt must reproduce exactly the distance the steps represent. */
    @Test
    fun distanceRoundTripsThroughRoutePlayer() {
        val player = RoutePlayer(lengthM = 100.0, totalCycles = 0)
        val dt = 0.5
        val steps = 3
        player.advance(dt, stepSpeedMps(steps, dt))
        assertEquals(steps * STEP_LENGTH_M, player.travelledM, 1e-6)
    }
}
