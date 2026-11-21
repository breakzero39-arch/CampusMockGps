package com.campusmock.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PresetsTest {

    @Test
    fun threeSitesArePresentWithUniqueIds() {
        val sites = Presets.sites
        assertEquals(3, sites.size)
        assertEquals(3, sites.map { it.id }.toSet().size)
        assertTrue(sites.all { it.fence.size >= 3 })
        assertTrue(sites.all { it.route.size == 180 })
        assertTrue(sites.all { it.oval != null })
        assertTrue(sites.none { it.calibrated })
    }

    @Test
    fun siteNamesMatchRequestedVenues() {
        val names = Presets.sites.map { it.name }
        assertTrue(names.any { it.contains("桂园操场") })
        assertTrue(names.any { it.contains("竹园田径场") })
        assertTrue(names.any { it.contains("杏林田径场") })
    }

    @Test
    fun presetsReturnsFreshCopies() {
        val first = Presets.sites.first()
        val mutated = first.copy(fence = emptyList())
        val second = Presets.sites.first()
        assertTrue(mutated.fence.isEmpty())
        assertTrue(second.fence.isNotEmpty())
    }

    @Test
    fun everyReferenceRouteHasSaneLength() {
        for (site in Presets.sites) {
            val length = RoutePath(site.route).lengthM
            assertTrue("${site.name} length=$length", length in 250.0..650.0)
        }
    }

    @Test
    fun coordinatesAreInsideWuhanUniversityArea() {
        for (site in Presets.sites) {
            for (p in site.fence) {
                assertTrue("${site.name} ${p.lat},${p.lon}", p.lat in 30.52..30.57)
                assertTrue("${site.name} ${p.lat},${p.lon}", p.lon in 114.34..114.36)
            }
        }
    }
}
