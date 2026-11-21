package com.campusmock.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.campusmock.core.Geo
import com.campusmock.core.LatLng
import com.campusmock.core.Site
import kotlin.math.cos

/** Geographic bounds of the editable area plus the affine projection used by the schematic map. */
class MapBounds private constructor(
    val latMin: Double,
    val latMax: Double,
    val lonMin: Double,
    val lonMax: Double
) {
    val lat0: Double = (latMin + latMax) / 2
    val lon0: Double = (lonMin + lonMax) / 2
    val cosLat: Double = cos(Math.toRadians(lat0))
    val widthM: Double =
        ((lonMax - lonMin) * Geo.METERS_PER_DEG_LAT * cosLat).coerceAtLeast(1.0)
    val heightM: Double =
        ((latMax - latMin) * Geo.METERS_PER_DEG_LAT).coerceAtLeast(1.0)

    companion object {
        fun of(points: List<LatLng>): MapBounds {
            if (points.isEmpty()) {
                return MapBounds(30.539, 30.541, 114.354, 114.356)
            }
            return MapBounds(
                points.minOf { it.lat },
                points.maxOf { it.lat },
                points.minOf { it.lon },
                points.maxOf { it.lon }
            )
        }
    }
}

class MapProjection(bounds: MapBounds, widthPx: Float, heightPx: Float) {
    private val lat0 = bounds.lat0
    private val lon0 = bounds.lon0
    private val cosLat = bounds.cosLat
    private val widthPx = widthPx
    private val heightPx = heightPx
    val scale: Float = (
        minOf(widthPx / bounds.widthM, heightPx / bounds.heightM) * 0.84
        ).toFloat()

    fun project(p: LatLng): Offset = Offset(
        (widthPx / 2 + ((p.lon - lon0) * Geo.METERS_PER_DEG_LAT * cosLat * scale)).toFloat(),
        (heightPx / 2 - ((p.lat - lat0) * Geo.METERS_PER_DEG_LAT * scale)).toFloat()
    )

    fun unproject(offset: Offset): LatLng {
        val eastM = ((offset.x - widthPx / 2) / scale).toDouble()
        val northM = ((heightPx / 2 - offset.y) / scale).toDouble()
        return LatLng(
            lat0 + northM / Geo.METERS_PER_DEG_LAT,
            lon0 + eastM / (Geo.METERS_PER_DEG_LAT * cosLat)
        )
    }
}

/**
 * Schematic offline map: fence, route, current position, 10 m grid and scale bar.
 * No tile requests are made. When [onTap] is set, taps add route vertices (used by the draw dialog).
 */
@Composable
fun SiteMapCanvas(
    site: Site,
    position: LatLng?,
    modifier: Modifier = Modifier,
    draftRoute: List<LatLng>? = null,
    onTap: ((LatLng) -> Unit)? = null
) {
    val bounds = remember(site.id, site.fence, site.route) {
        MapBounds.of(site.fence + site.route)
    }
    val tapModifier = if (onTap != null) {
        Modifier.pointerInput(bounds) {
            detectTapGestures { offset ->
                if (size.width > 0 && size.height > 0) {
                    val projection = MapProjection(
                        bounds,
                        size.width.toFloat(),
                        size.height.toFloat()
                    )
                    onTap(projection.unproject(offset))
                }
            }
        }
    } else {
        Modifier
    }

    Canvas(
        modifier
            .background(Color(0xFF0E141B))
            .semantics { contentDescription = "离线场地示意地图" }
            .then(tapModifier)
    ) {
        drawSchematicMap(site, position, draftRoute, bounds)
    }
}

private fun DrawScope.drawSchematicMap(
    site: Site,
    position: LatLng?,
    draftRoute: List<LatLng>?,
    bounds: MapBounds
) {
    if (site.fence.size < 3) return
    val projection = MapProjection(bounds, size.width, size.height)
    val route = draftRoute ?: site.route

    val gridColor = Color(0x14FFFFFF)
    for (i in 1..4) {
        val x = size.width * i / 5f
        val y = size.height * i / 5f
        drawLine(gridColor, Offset(x, 0f), Offset(x, size.height), 1f)
        drawLine(gridColor, Offset(0f, y), Offset(size.width, y), 1f)
    }

    val fencePath = Path().apply {
        site.fence.forEachIndexed { index, p ->
            val o = projection.project(p)
            if (index == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y)
        }
        close()
    }
    drawPath(fencePath, Color(0x3322C55E))
    drawPath(fencePath, Color(0xCC34D399), style = Stroke(width = 1.5.dp.toPx()))

    if (route.size >= 2) {
        val routePath = Path().apply {
            route.forEachIndexed { index, p ->
                val o = projection.project(p)
                if (index == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y)
            }
            if (route.size >= 3) close()
        }
        drawPath(
            routePath,
            Color(0xFF38BDF8),
            style = Stroke(
                width = 2.5.dp.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round
            )
        )
    }

    if (draftRoute != null) {
        draftRoute.forEach { p ->
            drawCircle(Color(0xCC38BDF8), 3.dp.toPx(), projection.project(p))
        }
    }

    if (route.size >= 3) {
        drawCircle(Color(0xFFF472B6), 4.dp.toPx(), projection.project(route.first()))
    }

    if (position != null) {
        val o = projection.project(position)
        drawCircle(Color(0x33F59E0B), 14.dp.toPx(), o)
        drawCircle(Color(0xFFF59E0B), 6.dp.toPx(), o)
        drawCircle(Color.White, 2.dp.toPx(), o)
    }

    drawScaleBar(projection)
}

private fun DrawScope.drawScaleBar(projection: MapProjection) {
    val meters = intArrayOf(10, 20, 50, 100, 200, 500, 1000)
        .firstOrNull { it * projection.scale >= size.width * 0.18f }
        ?: 1000
    val barPx = meters * projection.scale
    val x0 = 14.dp.toPx()
    val y = size.height - 14.dp.toPx()
    val tick = 3.dp.toPx()
    drawLine(Color(0xFF94A3B8), Offset(x0, y), Offset(x0 + barPx, y), 2.dp.toPx())
    drawLine(Color(0xFF94A3B8), Offset(x0, y - tick), Offset(x0, y + tick), 2.dp.toPx())
    drawLine(
        Color(0xFF94A3B8),
        Offset(x0 + barPx, y - tick),
        Offset(x0 + barPx, y + tick),
        2.dp.toPx()
    )
    drawContext.canvas.nativeCanvas.drawText(
        "${meters}m",
        x0,
        y - 6.dp.toPx(),
        android.graphics.Paint().apply {
            color = 0xFF94A3B8.toInt()
            textSize = 10.sp.toPx()
            isAntiAlias = true
        }
    )
}
