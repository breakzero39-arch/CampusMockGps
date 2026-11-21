package com.campusmock.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/**
 * Local-only GPX / GeoJSON import and export. No network access is involved.
 *
 * GPX: at least one <trkseg> (or <rte>) with 3+ points. The longest track is imported.
 * GeoJSON: LineString / MultiLineString become routes, Polygon / MultiPolygon (outer ring) fences.
 */
object RouteFiles {

    private val POINT_TAG = Regex("""<(?:trkpt|rtept)\b([^>]*)>""", RegexOption.IGNORE_CASE)
    private val LAT_ATTR = Regex("""\blat\s*=\s*["']([-+0-9.eE]+)["']""")
    private val LON_ATTR = Regex("""\blon\s*=\s*["']([-+0-9.eE]+)["']""")
    private val TRKSEG = Regex(
        """<trkseg\b[^>]*>(.*?)</trkseg>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )

    private val prettyJson = Json { prettyPrint = true }

    data class GeoJsonData(
        val lines: List<List<LatLng>> = emptyList(),
        val polygons: List<List<LatLng>> = emptyList()
    )

    fun parseGpx(text: String): List<LatLng>? {
        val segments = TRKSEG.findAll(text).map { it.groupValues[1] }.toList()
        val candidates = if (segments.isNotEmpty()) {
            segments.map(::parseGpxPoints)
        } else {
            listOf(parseGpxPoints(text))
        }
        return candidates.filter { it.size >= 3 }.maxByOrNull { it.size }
    }

    private fun parseGpxPoints(text: String): List<LatLng> {
        val out = mutableListOf<LatLng>()
        for (match in POINT_TAG.findAll(text)) {
            val attrs = match.groupValues[1]
            val lat = LAT_ATTR.find(attrs)?.groupValues?.get(1)?.toDoubleOrNull() ?: continue
            val lon = LON_ATTR.find(attrs)?.groupValues?.get(1)?.toDoubleOrNull() ?: continue
            if (lat in -90.0..90.0 && lon in -180.0..180.0) out += LatLng(lat, lon)
        }
        return out
    }

    fun toGpx(name: String, route: List<LatLng>): String {
        require(route.size >= 3) { "route needs at least 3 points" }
        val safeName = name.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8"?>""").append('\n')
        sb.append("""<gpx version="1.1" creator="CampusMockGps" xmlns="http://www.topografix.com/GPX/1/1">""")
            .append('\n')
        sb.append("  <metadata><name>").append(safeName).append("</name></metadata>\n")
        sb.append("  <trk><name>").append(safeName).append("</name><trkseg>\n")
        // Include the closing point so the loop is explicit to other tools.
        val ring = route + route.first()
        for (p in ring) {
            sb.append("""    <trkpt lat="${fmt(p.lat)}" lon="${fmt(p.lon)}"/>""").append('\n')
        }
        sb.append("  </trkseg></trk>\n</gpx>\n")
        return sb.toString()
    }

    fun parseGeoJson(text: String): GeoJsonData {
        val root = Json.parseToJsonElement(text)
        val lines = mutableListOf<List<LatLng>>()
        val polygons = mutableListOf<List<LatLng>>()
        walkGeoJson(root, lines, polygons)
        return GeoJsonData(lines, polygons)
    }

    private fun walkGeoJson(
        element: JsonElement,
        lines: MutableList<List<LatLng>>,
        polygons: MutableList<List<LatLng>>
    ) {
        val obj = element as? JsonObject ?: return
        when (obj["type"]?.jsonPrimitive?.contentOrNull) {
            "FeatureCollection" -> obj["features"]?.jsonArray?.forEach {
                walkGeoJson(it, lines, polygons)
            }

            "Feature" -> obj["geometry"]?.let { walkGeoJson(it, lines, polygons) }

            "GeometryCollection" -> obj["geometries"]?.jsonArray?.forEach {
                walkGeoJson(it, lines, polygons)
            }

            "LineString" -> obj["coordinates"]?.let { coords ->
                parseLine(coords)?.let { lines += it }
            }

            "MultiLineString" -> obj["coordinates"]?.jsonArray?.forEach { coords ->
                parseLine(coords)?.let { lines += it }
            }

            "Polygon" -> obj["coordinates"]?.jsonArray?.firstOrNull()?.let { coords ->
                parseLine(coords)?.let { polygons += it }
            }

            "MultiPolygon" -> obj["coordinates"]?.jsonArray?.forEach { poly ->
                poly.jsonArray.firstOrNull()?.let { ring ->
                    parseLine(ring)?.let { polygons += it }
                }
            }
        }
    }

    private fun parseLine(element: JsonElement): List<LatLng>? {
        val array = element as? JsonArray ?: return null
        val out = mutableListOf<LatLng>()
        for (item in array) {
            val pair = item as? JsonArray ?: continue
            if (pair.size < 2) continue
            val lon = pair[0].jsonPrimitive.doubleOrNull ?: continue
            val lat = pair[1].jsonPrimitive.doubleOrNull ?: continue
            if (lat in -90.0..90.0 && lon in -180.0..180.0) out += LatLng(lat, lon)
        }
        return out.takeIf { it.size >= 3 }
    }

    fun toGeoJson(name: String, fence: List<LatLng>, route: List<LatLng>): String {
        require(fence.size >= 3) { "fence needs at least 3 points" }
        require(route.size >= 3) { "route needs at least 3 points" }
        val root = buildJsonObject {
            put("type", "FeatureCollection")
            put("generator", "CampusMockGps")
            put(
                "features",
                JsonArray(
                    listOf(
                        feature(
                            name = name,
                            role = "fence",
                            geometryType = "Polygon",
                            coordinates = JsonArray(listOf(coordRing(fence)))
                        ),
                        feature(
                            name = name,
                            role = "route",
                            geometryType = "LineString",
                            coordinates = coordRing(route)
                        )
                    )
                )
            )
        }
        return prettyJson.encodeToString(JsonObject.serializer(), root)
    }

    private fun feature(
        name: String,
        role: String,
        geometryType: String,
        coordinates: JsonElement
    ): JsonObject = buildJsonObject {
        put("type", "Feature")
        putJsonObject("properties") {
            put("name", name)
            put("role", role)
            put("source", "CampusMockGps")
        }
        putJsonObject("geometry") {
            put("type", geometryType)
            put("coordinates", coordinates)
        }
    }

    /** GeoJSON positions are [lon, lat]; closed rings repeat the first position. */
    private fun coordRing(points: List<LatLng>): JsonArray {
        val items = points.map { p ->
            JsonArray(listOf(JsonPrimitive(p.lon), JsonPrimitive(p.lat)))
        }.toMutableList()
        if (points.isNotEmpty()) {
            val first = points.first()
            items += JsonArray(listOf(JsonPrimitive(first.lon), JsonPrimitive(first.lat)))
        }
        return JsonArray(items)
    }

    private fun fmt(v: Double): String = "%.7f".format(v)
}
