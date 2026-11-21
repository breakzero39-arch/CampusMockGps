package com.campusmock.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.campusmock.core.Geo
import com.campusmock.core.LatLng
import com.campusmock.core.Site
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.CopyrightOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polygon
import org.osmdroid.views.overlay.Polyline
import org.osmdroid.views.overlay.ScaleBarOverlay

private class OsmOverlayHolder {
    var siteKey: Any? = null
    var positionMarker: Marker? = null
}

/**
 * Optional online map: OpenStreetMap raster tiles via osmdroid, with the fence, route and current
 * position as overlays. Only composed when the user selects "在线地图"; tiles are cached in the
 * app's private files directory.
 */
@Composable
fun OsmMapView(site: Site, position: LatLng?, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val mapView = remember {
        val center = Geo.centroid(site.fence)
        MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            setBuiltInZoomControls(false)
            setTilesScaledToDpi(true)
            minZoomLevel = 3.0
            maxZoomLevel = 19.0
            setBackgroundColor(Color.DKGRAY)
            controller.setZoom(16.0)
            controller.setCenter(GeoPoint(center.lat, center.lon))
        }
    }
    val holder = remember { OsmOverlayHolder() }

    DisposableEffect(mapView) {
        mapView.onResume()
        onDispose {
            mapView.onPause()
            mapView.onDetach()
        }
    }

    AndroidView(
        factory = { mapView },
        modifier = modifier,
        update = { view ->
            val key = Triple(site.id, site.fence.hashCode(), site.route.hashCode())
            if (holder.siteKey != key) {
                holder.siteKey = key
                rebuildOverlays(view, site, holder)
                view.post {
                    val points = (site.fence + site.route).map { GeoPoint(it.lat, it.lon) }
                    if (points.isNotEmpty()) {
                        view.zoomToBoundingBox(BoundingBox.fromGeoPoints(points), false, 80)
                    }
                }
            }

            holder.positionMarker?.let { marker ->
                if (position != null) {
                    marker.position = GeoPoint(position.lat, position.lon)
                    marker.isEnabled = true
                } else {
                    marker.isEnabled = false
                }
            }
            view.invalidate()
        }
    )
}

private fun rebuildOverlays(mapView: MapView, site: Site, holder: OsmOverlayHolder) {
    mapView.overlays.clear()
    val density = mapView.context.resources.displayMetrics.density

    val fence = Polygon(mapView).apply {
        points = site.fence.map { GeoPoint(it.lat, it.lon) }
        fillPaint.color = 0x3322C55E
        outlinePaint.color = 0xFF34D399.toInt()
        outlinePaint.strokeWidth = 2f * density
    }
    mapView.overlays.add(fence)

    if (site.route.size >= 2) {
        val route = Polyline(mapView).apply {
            setPoints(site.route.map { GeoPoint(it.lat, it.lon) })
            outlinePaint.color = 0xFF38BDF8.toInt()
            outlinePaint.strokeWidth = 4f * density
        }
        mapView.overlays.add(route)
    }

    if (site.route.isNotEmpty()) {
        val start = Marker(mapView).apply {
            position = GeoPoint(site.route.first().lat, site.route.first().lon)
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            icon = dotDrawable(mapView.context, 0xFFF472B6.toInt(), 0, 4f)
            title = "起点"
        }
        mapView.overlays.add(start)
    }

    val positionMarker = Marker(mapView).apply {
        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
        icon = dotDrawable(mapView.context, 0xFFF59E0B.toInt(), Color.WHITE, 7f)
        isEnabled = false
    }
    holder.positionMarker = positionMarker
    mapView.overlays.add(positionMarker)

    mapView.overlays.add(
        ScaleBarOverlay(mapView).apply {
            setAlignBottom(true)
            setAlignRight(true)
        }
    )
    mapView.overlays.add(
        CopyrightOverlay(mapView.context).apply {
            setCopyrightNotice("© OpenStreetMap contributors")
        }
    )
    mapView.invalidate()
}

private fun dotDrawable(context: Context, fill: Int, stroke: Int, radiusDp: Float): Drawable {
    val density = context.resources.displayMetrics.density
    val radiusPx = radiusDp * density
    val size = (radiusPx * 2 + 4 * density).toInt().coerceAtLeast(1)
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val center = size / 2f
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fill }
    canvas.drawCircle(center, center, radiusPx, paint)
    if (stroke != 0) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.5f * density
        paint.color = stroke
        canvas.drawCircle(center, center, radiusPx, paint)
    }
    return BitmapDrawable(context.resources, bitmap)
}
