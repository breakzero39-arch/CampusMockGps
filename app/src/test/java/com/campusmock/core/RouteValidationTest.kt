package com.campusmock.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteValidationTest {

    private val fence = listOf(
        LatLng(30.5400, 114.3500),
        LatLng(30.5400, 114.3520),
        LatLng(30.5420, 114.3520),
        LatLng(30.5420, 114.3500)
    )

    @Test
    fun routeInsideFencePassesWithClearance() {
        val inside = listOf(
            LatLng(30.5405, 114.3505),
            LatLng(30.5405, 114.3515),
            LatLng(30.5415, 114.3515),
            LatLng(30.5415, 114.3505)
        )
        val check = RouteValidator.check(inside, fence)
        assertTrue(check.message ?: "", check.ok)
        assertTrue(check.clearanceM > 1.0)
    }

    @Test
    fun routeCrossingFenceFails() {
        val crossing = listOf(
            LatLng(30.5405, 114.3505),
            LatLng(30.5405, 114.3530), // outside east edge
            LatLng(30.5415, 114.3515),
            LatLng(30.5415, 114.3505)
        )
        val check = RouteValidator.check(crossing, fence)
        assertFalse(check.ok)
        assertNotNull(check.badPoint)
    }

    @Test
    fun twoPointRouteIsRejected() {
        val check = RouteValidator.check(
            listOf(LatLng(30.5405, 114.3505), LatLng(30.5405, 114.3515)),
            fence
        )
        assertFalse(check.ok)
    }

    @Test
    fun importClosureDetection() {
        assertTrue(
            RouteValidator.isImportClosed(
                listOf(
                    LatLng(30.5405, 114.3505),
                    LatLng(30.5405, 114.3515),
                    LatLng(30.5415, 114.3515),
                    LatLng(30.5405, 114.3505)
                )
            )
        )
        assertFalse(
            RouteValidator.isImportClosed(
                listOf(
                    LatLng(30.5405, 114.3505),
                    LatLng(30.5405, 114.3515),
                    LatLng(30.5415, 114.3515),
                    LatLng(30.5410, 114.3508)
                )
            )
        )
    }

    @Test
    fun tinyFenceIsRejected() {
        val check = RouteValidator.check(fence, listOf(fence[0], fence[1]))
        assertFalse(check.ok)
    }

    @Test
    fun presetSitesPassFenceValidation() {
        for (site in Presets.sites) {
            val check = RouteValidator.check(site.route, site.fence)
            assertTrue("${site.name}: ${check.message}", check.ok)
            assertTrue("${site.name} clearance=${check.clearanceM}", check.clearanceM >= 1.0)
        }
    }

    @Test
    fun presetRoutesAreFittedEllipses() {
        for (site in Presets.sites) {
            val oval = site.oval
            assertNotNull(site.name, oval)
            val expected = Geo.ellipsePoints(oval!!, 180)
            assertTrue(site.route.size == expected.size)
            for (i in expected.indices) {
                assertTrue(
                    Geo.distance(site.route[i], expected[i]) < 0.01
                )
            }
        }
    }
}
