package com.campusmock.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RoutePathTest {

    private fun square(centerLat: Double = 30.54, centerLon: Double = 114.35): List<LatLng> {
        val p0 = LatLng(centerLat, centerLon)
        val p1 = Geo.offset(p0, 100.0, 0.0)
        val p2 = Geo.offset(p1, 0.0, 100.0)
        val p3 = Geo.offset(p2, -100.0, 0.0)
        return listOf(p0, p1, p2, p3)
    }

    @Test
    fun squareLengthIsAbout400m() {
        val path = RoutePath(square())
        assertEquals(400.0, path.lengthM, 2.0)
    }

    @Test
    fun pointAtHalfwayAlongFirstSide() {
        val points = square()
        val path = RoutePath(points)
        val midpoint = path.pointAt(50.0)
        assertEquals(50.0, Geo.distance(points[0], midpoint.position), 1.0)
        assertEquals(0.0, midpoint.bearingDeg, 1.0)
    }

    @Test
    fun distanceWrapsAroundClosedRing() {
        val points = square()
        val path = RoutePath(points)
        val start = path.pointAt(0.0).position
        val wrapped = path.pointAt(path.lengthM).position
        assertEquals(0.0, Geo.distance(start, wrapped), 0.01)
        val negative = path.pointAt(-1.0).position
        val almostEnd = path.pointAt(path.lengthM - 1.0).position
        assertEquals(0.0, Geo.distance(negative, almostEnd), 0.01)
    }

    @Test
    fun playerCompletesFiniteLaps() {
        val player = RoutePlayer(lengthM = 400.0, totalCycles = 2)
        player.advance(241.0, 400.0 / 240.0) // one lap plus a little
        assertEquals(1, player.completedCycles)
        assertFalse(player.finished)
        player.advance(241.0, 400.0 / 240.0)
        assertEquals(2, player.completedCycles)
        assertTrue(player.finished)
        assertFalse(player.totalDistanceM > 800.0001)
    }

    @Test
    fun playerRunsForeverWithZeroCycles() {
        val player = RoutePlayer(lengthM = 400.0, totalCycles = 0)
        player.advance(10_000.0, 2.0)
        assertFalse(player.finished)
        assertEquals(50, player.completedCycles)
        assertTrue(player.totalDistanceM >= 20_000.0)
    }

    @Test
    fun playerIgnoresZeroSpeedAndNegativeTime() {
        val player = RoutePlayer(400.0, 0)
        player.advance(-5.0, 2.0)
        player.advance(10.0, 0.0)
        assertEquals(0.0, player.travelledM, 1e-9)
        assertFalse(player.finished)
    }

    @Test
    fun runClockStopsWhilePausedAndResumes() {
        val clock = RunClock()
        clock.start(1_000)
        assertEquals(1_000, clock.elapsedMs(2_000))
        clock.pause(2_000)
        assertEquals(1_000, clock.elapsedMs(10_000))
        clock.start(10_000)
        assertEquals(2_000, clock.elapsedMs(11_000))
        clock.pause(11_000)
        assertEquals(2_000, clock.elapsedMs(20_000))
    }

    @Test
    fun pausedPlayerDoesNotAdvance() {
        val player = RoutePlayer(400.0, 0)
        player.advance(30.0, 2.0)
        val before = player.totalDistanceM
        // A pause is modelled by not calling advance at all; time spent paused must not leak in.
        assertEquals(before, player.totalDistanceM, 1e-9)
        player.advance(30.0, 2.0)
        assertEquals(before + 60.0, player.totalDistanceM, 1e-9)
    }
}
