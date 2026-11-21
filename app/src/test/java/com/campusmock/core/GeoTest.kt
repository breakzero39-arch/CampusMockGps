package com.campusmock.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class GeoTest {

    @Test
    fun haversineOneDegreeOfLatitudeIsAbout111Km() {
        val a = LatLng(30.0, 114.0)
        val b = LatLng(31.0, 114.0)
        assertEquals(111_195.0, Geo.distance(a, b), 300.0)
    }

    @Test
    fun offsetNorthAndEastMatchRequestedDistance() {
        val center = LatLng(30.54, 114.35)
        val north = Geo.offset(center, 100.0, 0.0)
        val east = Geo.offset(center, 0.0, 100.0)
        assertEquals(100.0, Geo.distance(center, north), 0.2)
        assertEquals(100.0, Geo.distance(center, east), 0.2)
    }

    @Test
    fun pointInPolygonHandlesInsideAndOutside() {
        val square = listOf(
            LatLng(30.5400, 114.3500),
            LatLng(30.5400, 114.3510),
            LatLng(30.5410, 114.3510),
            LatLng(30.5410, 114.3500)
        )
        assertTrue(Geo.pointInPolygon(LatLng(30.5405, 114.3505), square))
        assertFalse(Geo.pointInPolygon(LatLng(30.5405, 114.3520), square))
        assertFalse(Geo.pointInPolygon(LatLng(30.5390, 114.3505), square))
    }

    @Test
    fun ellipseHasRequestedSemiAxes() {
        val oval = Oval(LatLng(30.54, 114.35), 80.0, 40.0, 0.0)
        val points = Geo.ellipsePoints(oval, 360)
        val distances = points.map { Geo.distance(oval.center, it) }
        // Major-axis samples must reach approximately 80 m, minor-axis samples 40 m.
        assertEquals(80.0, distances.max(), 0.5)
        assertEquals(40.0, distances.min(), 0.5)
    }

    @Test
    fun ellipsePerimeterFollowsRealMetres() {
        // a = 80 m, b = 40 m -> ellipse circumference ~387 m; 180-point sampling is close.
        val oval = Oval(LatLng(30.54, 114.35), 80.0, 40.0, 0.0)
        val length = RoutePath(Geo.ellipsePoints(oval, 180)).lengthM
        assertTrue("perimeter=$length", abs(length - 387.0) < 4.0)
    }

    @Test
    fun bearingPointsNorthAndEast() {
        val p = LatLng(30.54, 114.35)
        assertEquals(0.0, Geo.bearing(p, Geo.offset(p, 100.0, 0.0)), 0.5)
        assertEquals(90.0, Geo.bearing(p, Geo.offset(p, 0.0, 100.0)), 0.5)
    }

    @Test
    fun normalizeRingDropsRepeatedClosingPoint() {
        val ring = listOf(
            LatLng(30.54, 114.35),
            LatLng(30.54, 114.36),
            LatLng(30.55, 114.36),
            LatLng(30.54, 114.35)
        )
        val normalized = RouteValidator.normalizeRing(ring)
        assertEquals(3, normalized.size)
        assertEquals(ring.first(), normalized.first())
    }

    @Test
    fun centroidOfSquareIsCenter() {
        val square = listOf(
            LatLng(30.54, 114.35),
            LatLng(30.54, 114.36),
            LatLng(30.55, 114.36),
            LatLng(30.55, 114.35)
        )
        val c = Geo.centroid(square)
        assertEquals(30.545, c.lat, 1e-9)
        assertEquals(114.355, c.lon, 1e-9)
    }
}
