package com.campusmock.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteFilesTest {

    private val route = listOf(
        LatLng(30.5405, 114.3505),
        LatLng(30.5405, 114.3515),
        LatLng(30.5415, 114.3515),
        LatLng(30.5415, 114.3505)
    )

    private val fence = listOf(
        LatLng(30.5400, 114.3500),
        LatLng(30.5400, 114.3520),
        LatLng(30.5420, 114.3520),
        LatLng(30.5420, 114.3500)
    )

    @Test
    fun gpxRoundTripKeepsCoordinates() {
        val gpx = RouteFiles.toGpx("测试场地", route)
        val parsed = RouteFiles.parseGpx(gpx)
        assertNotNull(parsed)
        val normalized = RouteValidator.normalizeRing(parsed!!)
        assertEquals(route.size, normalized.size)
        for (i in route.indices) {
            assertEquals(route[i].lat, normalized[i].lat, 1e-6)
            assertEquals(route[i].lon, normalized[i].lon, 1e-6)
        }
    }

    @Test
    fun gpxAcceptsAttributeOrderAndQuotes() {
        val text = """
            <?xml version="1.0"?>
            <gpx><trk><trkseg>
              <trkpt lon='114.3505' lat='30.5405'/>
              <trkpt lat="30.5405" lon="114.3515"/>
              <trkpt lat="30.5415" lon="114.3515"/>
            </trkseg></trk></gpx>
        """.trimIndent()
        val parsed = RouteFiles.parseGpx(text)
        assertEquals(3, parsed!!.size)
        assertEquals(30.5405, parsed[0].lat, 1e-9)
        assertEquals(114.3515, parsed[1].lon, 1e-9)
    }

    @Test
    fun gpxReturnsNullForEmptyTrack() {
        assertEquals(null, RouteFiles.parseGpx("<gpx><trk><trkseg></trkseg></trk></gpx>"))
    }

    @Test
    fun geoJsonRoundTripHasPolygonAndLineString() {
        val text = RouteFiles.toGeoJson("测试场地", fence, route)
        assertTrue(text.contains("\"Polygon\""))
        assertTrue(text.contains("\"LineString\""))
        val data = RouteFiles.parseGeoJson(text)
        assertEquals(1, data.polygons.size)
        assertEquals(1, data.lines.size)
        assertEquals(fence.size + 1, data.polygons.first().size)
        assertEquals(route.size + 1, data.lines.first().size)
        // GeoJSON uses [lon, lat] ordering.
        assertEquals(fence.first().lon, data.polygons.first().first().lon, 1e-6)
        assertEquals(fence.first().lat, data.polygons.first().first().lat, 1e-6)
    }

    @Test
    fun geoJsonFeatureCollectionWithPolygon() {
        val text = """
            {"type":"FeatureCollection","features":[
              {"type":"Feature","properties":{},"geometry":{
                "type":"Polygon","coordinates":[[
                  [114.3500,30.5400],[114.3520,30.5400],
                  [114.3520,30.5420],[114.3500,30.5400]
                ]]
              }}
            ]}
        """.trimIndent()
        val data = RouteFiles.parseGeoJson(text)
        assertEquals(1, data.polygons.size)
        assertEquals(4, data.polygons.first().size)
        assertEquals(30.5400, data.polygons.first().first().lat, 1e-9)
    }

    @Test
    fun importedRoutePassesValidation() {
        val parsed = RouteFiles.parseGpx(RouteFiles.toGpx("x", route))!!
        val normalized = RouteValidator.normalizeRing(parsed)
        assertTrue(RouteValidator.check(normalized, fence).ok)
    }
}
