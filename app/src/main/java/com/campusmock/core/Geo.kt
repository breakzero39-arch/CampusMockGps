package com.campusmock.core

import kotlinx.serialization.Serializable
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

@Serializable
data class LatLng(val lat: Double, val lon: Double)

/** A fitted ellipse in local metres. [bearingDeg] is the compass heading of the major axis. */
@Serializable
data class Oval(
    val center: LatLng,
    val semiMajorM: Double,
    val semiMinorM: Double,
    val bearingDeg: Double
)

/**
 * A campus site. [fence] is a closed polygon (no repeated last point).
 * [route] is a closed ring (first point is not repeated); the closing segment is implicit.
 */
@Serializable
data class Site(
    val id: String,
    val name: String,
    val source: String,
    val calibrated: Boolean = false,
    val fence: List<LatLng>,
    val route: List<LatLng>,
    val oval: Oval? = null
)

data class SimConfig(
    val speedKmh: Double = 6.0,
    val clockwise: Boolean = true,
    /** 0 means unlimited. */
    val cycles: Int = 0,
    val intervalMs: Long = 1000L,
    val altitudeM: Double = 20.0,
    /** Advance by real step-detector events instead of [speedKmh]. */
    val sensorMode: Boolean = false
)

data class RoutePoint(val position: LatLng, val bearingDeg: Double)

object Geo {
    const val EARTH_RADIUS_M = 6_371_008.8
    const val METERS_PER_DEG_LAT = 111_320.0

    fun distance(a: LatLng, b: LatLng): Double {
        val dLat = Math.toRadians(b.lat - a.lat)
        val dLon = Math.toRadians(b.lon - a.lon)
        val la1 = Math.toRadians(a.lat)
        val la2 = Math.toRadians(b.lat)
        val h = sin(dLat / 2) * sin(dLat / 2) +
            cos(la1) * cos(la2) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * EARTH_RADIUS_M * kotlin.math.asin(kotlin.math.min(1.0, kotlin.math.sqrt(h)))
    }

    fun bearing(a: LatLng, b: LatLng): Double {
        val la1 = Math.toRadians(a.lat)
        val la2 = Math.toRadians(b.lat)
        val dLon = Math.toRadians(b.lon - a.lon)
        val y = sin(dLon) * cos(la2)
        val x = cos(la1) * sin(la2) - sin(la1) * cos(la2) * cos(dLon)
        return (Math.toDegrees(kotlin.math.atan2(y, x)) + 360.0) % 360.0
    }

    /** Moves a point by local north/east metres (equirectangular, accurate for small distances). */
    fun offset(p: LatLng, northM: Double, eastM: Double): LatLng {
        val dLat = northM / METERS_PER_DEG_LAT
        val dLon = eastM / (METERS_PER_DEG_LAT * cos(Math.toRadians(p.lat)))
        return LatLng(p.lat + dLat, p.lon + dLon)
    }

    /** Ray-casting point-in-polygon test. Winding order does not matter. */
    fun pointInPolygon(p: LatLng, poly: List<LatLng>): Boolean {
        if (poly.size < 3) return false
        var inside = false
        var j = poly.lastIndex
        for (i in poly.indices) {
            val a = poly[i]
            val b = poly[j]
            if ((a.lon > p.lon) != (b.lon > p.lon)) {
                val latAtLon = (b.lat - a.lat) * (p.lon - a.lon) / (b.lon - a.lon) + a.lat
                if (p.lat < latAtLon) inside = !inside
            }
            j = i
        }
        return inside
    }

    /** Shortest distance from [p] to the polygon boundary in metres. */
    fun distanceToPolygonEdgeM(p: LatLng, poly: List<LatLng>): Double {
        if (poly.isEmpty()) return Double.MAX_VALUE
        val cosLat = cos(Math.toRadians(p.lat))
        fun toEnu(q: LatLng): Pair<Double, Double> =
            (q.lat - p.lat) * METERS_PER_DEG_LAT to
                (q.lon - p.lon) * METERS_PER_DEG_LAT * cosLat

        var best = Double.MAX_VALUE
        for (i in poly.indices) {
            val (an, ae) = toEnu(poly[i])
            val (bn, be) = toEnu(poly[(i + 1) % poly.size])
            val vn = bn - an
            val ve = be - ae
            val len2 = vn * vn + ve * ve
            val t = if (len2 == 0.0) 0.0 else
                ((-an * vn) + (-ae * ve)) / len2
            val tc = t.coerceIn(0.0, 1.0)
            val dn = an + tc * vn
            val de = ae + tc * ve
            val d = kotlin.math.hypot(dn, de)
            if (d < best) best = d
        }
        return best
    }

    /** Samples a closed ellipse using local-metre geometry (not raw lat/lon). */
    fun ellipsePoints(oval: Oval, steps: Int = 180): List<LatLng> {
        require(steps >= 8) { "steps must be >= 8" }
        val th = Math.toRadians(oval.bearingDeg)
        val cosT = cos(th)
        val sinT = sin(th)
        return (0 until steps).map { i ->
            val t = 2 * PI * i / steps
            val major = oval.semiMajorM * cos(t)
            val minor = oval.semiMinorM * sin(t)
            val north = major * cosT - minor * sinT
            val east = major * sinT + minor * cosT
            offset(oval.center, north, east)
        }
    }

    fun centroid(poly: List<LatLng>): LatLng {
        if (poly.isEmpty()) return LatLng(0.0, 0.0)
        var n = 0.0
        var la = 0.0
        var lo = 0.0
        for (p in poly) {
            n += 1
            la += p.lat
            lo += p.lon
        }
        return LatLng(la / n, lo / n)
    }

    fun polygonPerimeterM(poly: List<LatLng>): Double {
        if (poly.size < 2) return 0.0
        var sum = 0.0
        for (i in poly.indices) sum += distance(poly[i], poly[(i + 1) % poly.size])
        return sum
    }

    fun format(p: LatLng, decimals: Int = 6): String =
        "%.${decimals}f, %.${decimals}f".format(p.lat, p.lon)
}

/** A route ring with cumulative distances; used for constant-speed interpolation. */
class RoutePath(val ring: List<LatLng>) {
    init {
        require(ring.size >= 3) { "route needs at least 3 points" }
    }

    private val segmentLengths: DoubleArray = DoubleArray(ring.size)
    val lengthM: Double

    init {
        var total = 0.0
        for (i in ring.indices) {
            val len = Geo.distance(ring[i], ring[(i + 1) % ring.size])
            segmentLengths[i] = len
            total += len
        }
        lengthM = total
        require(total > 0.0) { "route has zero length" }
    }

    fun pointAt(distanceM: Double): RoutePoint {
        var d = distanceM % lengthM
        if (d < 0) d += lengthM
        var remaining = d
        for (i in ring.indices) {
            val len = segmentLengths[i]
            val isLast = i == ring.lastIndex
            if (remaining <= len || isLast) {
                val a = ring[i]
                val b = ring[(i + 1) % ring.size]
                val f = if (len <= 0.0) 0.0 else (remaining / len).coerceIn(0.0, 1.0)
                val pos = LatLng(
                    a.lat + (b.lat - a.lat) * f,
                    a.lon + (b.lon - a.lon) * f
                )
                return RoutePoint(pos, Geo.bearing(a, b))
            }
            remaining -= len
        }
        return RoutePoint(ring.first(), 0.0)
    }
}

/** Result of checking that every part of a route lies inside the fence. */
data class RouteCheck(
    val ok: Boolean,
    val message: String? = null,
    val badPoint: LatLng? = null,
    val clearanceM: Double = 0.0
)

object RouteValidator {
    /**
     * Samples the closed route every [sampleStepM] metres (1 m by default) and requires every
     * sample to be inside [fence].
     */
    fun check(route: List<LatLng>, fence: List<LatLng>, sampleStepM: Double = 1.0): RouteCheck {
        if (fence.size < 3) return RouteCheck(false, "地理围栏至少需要 3 个顶点")
        if (route.size < 3) return RouteCheck(false, "路线至少需要 3 个点")
        var minClearance = Double.MAX_VALUE
        for (i in route.indices) {
            val a = route[i]
            val b = route[(i + 1) % route.size]
            val segLen = Geo.distance(a, b)
            val steps = max(1, ceil(segLen / sampleStepM).toInt())
            for (k in 0..steps) {
                val f = k.toDouble() / steps
                val p = LatLng(
                    a.lat + (b.lat - a.lat) * f,
                    a.lon + (b.lon - a.lon) * f
                )
                if (!Geo.pointInPolygon(p, fence)) {
                    return RouteCheck(
                        false,
                        "路线越界：${Geo.format(p)} 不在围栏内",
                        p
                    )
                }
                val d = Geo.distanceToPolygonEdgeM(p, fence)
                if (d < minClearance) minClearance = d
            }
        }
        return RouteCheck(true, clearanceM = minClearance)
    }

    /** Max allowed gap between the first and last raw imported point for a loop. */
    const val MAX_CLOSING_GAP_M = 15.0

    /** Removes a duplicated closing point and rejects rings that are too short. */
    fun normalizeRing(points: List<LatLng>): List<LatLng> {
        val copy = points.toMutableList()
        while (copy.size >= 2 && Geo.distance(copy.first(), copy.last()) < 1.0) {
            copy.removeAt(copy.lastIndex)
        }
        return copy
    }

    /** True when imported raw points form a loop (last point near the first, or no closing point). */
    fun isImportClosed(points: List<LatLng>): Boolean {
        if (points.size < 3) return false
        return Geo.distance(points.first(), points.last()) <= MAX_CLOSING_GAP_M
    }
}
