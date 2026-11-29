package com.campusmock.diagnostics

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import com.campusmock.core.Geo
import com.campusmock.core.LatLng
import com.campusmock.service.GoogleMockLocation
import com.campusmock.service.hasMockFlag
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.Priority
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Read-only live listeners for the system location providers. It never writes a location and
 * never uses getLastKnownLocation: every row is fed by requestLocationUpdates callbacks.
 */
class LocationDiagnostics(private val context: Context) : AutoCloseable {

    private val manager: LocationManager? =
        context.getSystemService(LocationManager::class.java)

    private val listeners = mutableMapOf<String, LocationListener>()
    private val seenCallbacks = mutableSetOf<String>()
    private var googleClient: FusedLocationProviderClient? = null
    private var googleCallback: LocationCallback? = null
    private var started = false

    private val _readings = MutableStateFlow(initialReadings())
    val readings = _readings.asStateFlow()

    private fun initialReadings(): List<ProviderReading> {
        val list = mutableListOf(
            ProviderReading(LocationManager.GPS_PROVIDER, "GPS（系统）"),
            ProviderReading(LocationManager.NETWORK_PROVIDER, "Network（系统）")
        )
        if (Build.VERSION.SDK_INT >= 31) {
            list += ProviderReading(LocationManager.FUSED_PROVIDER, "Framework Fused")
        } else {
            list += ProviderReading(
                provider = "fused",
                label = "Framework Fused",
                error = "Android 12 以下无公共 FUSED provider，已跳过"
            )
        }
        return list + ProviderReading(GoogleMockLocation.PROVIDER, "Google Play 融合定位")
    }

    fun start() {
        if (started) return
        started = true
        _readings.value = initialReadings()
        val lm = manager
        if (lm == null) {
            markAll("LocationManager 不可用")
            return
        }
        if (!hasLocationPermission()) {
            markAll("未授予定位权限")
            Diagnostics.log("W", "diagnostics: location permission missing")
            return
        }

        val installed = lm.allProviders
        for (reading in _readings.value) {
            val provider = reading.provider
            if (provider == GoogleMockLocation.PROVIDER) {
                requestGoogle()
                continue
            }
            if (provider == "fused" && Build.VERSION.SDK_INT < 31) continue

            val available = installed.contains(provider)
            val enabled = available && runCatching { lm.isProviderEnabled(provider) }.getOrDefault(false)
            update(provider) {
                it.copy(available = available, enabled = enabled, error = null)
            }
            if (!available) {
                update(provider) { it.copy(error = "provider 不可用") }
                continue
            }
            if (!enabled) {
                update(provider) { it.copy(error = "provider 未启用") }
            }
            request(lm, provider)
        }
        Diagnostics.log("I", "diagnostics listeners started (${listeners.keys.joinToString(",")})")
    }

    @SuppressLint("MissingPermission")
    private fun request(lm: LocationManager, provider: String) {
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                if (listeners[provider] === this) onLocation(provider, location)
            }

            override fun onProviderEnabled(provider: String) {
                update(provider) { it.copy(enabled = true, error = null) }
            }

            override fun onProviderDisabled(provider: String) {
                update(provider) { ProviderReading(provider, it.label, available = true, error = "provider 已禁用") }
            }

            @Deprecated("Deprecated in the platform")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
        }

        try {
            lm.requestLocationUpdates(provider, 0L, 0f, listener, Looper.getMainLooper())
            listeners[provider] = listener
        } catch (t: Throwable) {
            val error = "${t.javaClass.simpleName}: ${t.message ?: "unknown"}"
            update(provider) { it.copy(error = "监听失败：$error") }
            Diagnostics.log("E", "diagnostics listen $provider failed: $error")
        }
    }

    @SuppressLint("MissingPermission")
    private fun requestGoogle() {
        val provider = GoogleMockLocation.PROVIDER
        val client = runCatching { GoogleMockLocation.clientIfAvailable(context) }.getOrNull()
        if (client == null) {
            update(provider) { it.copy(error = "Google Play 服务不可用") }
            return
        }
        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                if (googleCallback !== this) return
                result.lastLocation?.let { onLocation(provider, it) }
            }
        }
        googleClient = client
        googleCallback = callback
        update(provider) { it.copy(available = true, enabled = true) }
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 500L)
            .setMinUpdateIntervalMillis(200L)
            .setMaxUpdateAgeMillis(0L)
            .build()
        val started = runCatching {
            client.requestLocationUpdates(request, callback, Looper.getMainLooper())
        }
        started.onSuccess { task ->
            task.addOnFailureListener { error ->
                if (googleCallback === callback) googleListenFailed(error)
            }.addOnSuccessListener {
                if (googleCallback !== callback) client.removeLocationUpdates(callback)
            }
        }.onFailure { googleListenFailed(it) }
    }

    private fun googleListenFailed(error: Throwable) {
        val message = "监听失败：${error.message ?: error.javaClass.simpleName}"
        update(GoogleMockLocation.PROVIDER) { it.copy(enabled = false, error = message) }
        Diagnostics.log("E", "${GoogleMockLocation.PROVIDER} $message")
    }

    private fun onLocation(provider: String, location: Location) {
        val injection = Diagnostics.snapshot.value.lastInjections[provider]?.takeIf { it.success }
        val ageMs = if (location.elapsedRealtimeNanos > 0L) {
            ((SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos)
                .coerceAtLeast(0L)) / 1_000_000L
        } else {
            null
        }
        val distance = injection?.let {
            Geo.distance(LatLng(it.lat, it.lon), LatLng(location.latitude, location.longitude))
        }
        val isMock = location.hasMockFlag()
        update(provider) {
            it.copy(
                available = true,
                enabled = true,
                hasCallback = true,
                lat = location.latitude,
                lon = location.longitude,
                accuracy = location.accuracy,
                speed = location.speed,
                bearing = location.bearing,
                isMock = isMock,
                ageMs = ageMs,
                distanceToInjectionM = distance,
                error = null,
                updatedAtMillis = System.currentTimeMillis()
            )
        }
        if (seenCallbacks.add(provider)) {
            Diagnostics.log(
                "D",
                "callback $provider isMock=$isMock " +
                    "providerName=${location.provider} age=${ageMs ?: "-"}ms"
            )
        }
    }

    private fun update(provider: String, block: (ProviderReading) -> ProviderReading) {
        _readings.update { list ->
            list.map { if (it.provider == provider) block(it) else it }
        }
    }

    private fun markAll(error: String) {
        _readings.update { list ->
            list.map {
                it.copy(
                    available = false,
                    enabled = false,
                    error = error
                )
            }
        }
    }

    private fun hasLocationPermission(): Boolean {
        val fine = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        val coarse = context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    fun stop() {
        if (!started) return
        started = false
        val lm = manager
        if (lm != null) {
            for (listener in listeners.values) {
                runCatching { lm.removeUpdates(listener) }
            }
        }
        listeners.clear()
        val callback = googleCallback
        googleCallback = null
        if (callback != null) runCatching { googleClient?.removeLocationUpdates(callback) }
        googleClient = null
        seenCallbacks.clear()
        Diagnostics.log("I", "diagnostics listeners stopped")
    }

    override fun close() = stop()
}
