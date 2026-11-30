package com.campusmock.data

import android.content.Context
import com.campusmock.core.Presets
import com.campusmock.core.Site
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** Local persistence only. Nothing leaves the device. */
class SiteStore(context: Context) {
    private val prefs = context.getSharedPreferences("campus_mock_gps", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private val sitesSerializer = ListSerializer(Site.serializer())

    fun loadSites(): List<Site> {
        val raw = prefs.getString(KEY_SITES, null) ?: return Presets.sites
        return runCatching { json.decodeFromString(sitesSerializer, raw) }
            .getOrNull()
            ?.takeIf { it.size >= 3 }
            ?: Presets.sites
    }

    fun saveSites(sites: List<Site>) {
        prefs.edit().putString(KEY_SITES, json.encodeToString(sitesSerializer, sites)).apply()
    }

    var selectedId: String?
        get() = prefs.getString(KEY_SELECTED, null)
        set(value) {
            prefs.edit().putString(KEY_SELECTED, value).apply()
        }

    var speedKmh: Float
        get() = prefs.getFloat(KEY_SPEED, 6f)
        set(value) {
            prefs.edit().putFloat(KEY_SPEED, value).apply()
        }

    var clockwise: Boolean
        get() = prefs.getBoolean(KEY_CLOCKWISE, true)
        set(value) {
            prefs.edit().putBoolean(KEY_CLOCKWISE, value).apply()
        }

    var cycles: Int
        get() = prefs.getInt(KEY_CYCLES, 0)
        set(value) {
            prefs.edit().putInt(KEY_CYCLES, value.coerceAtLeast(0)).apply()
        }

    var intervalMs: Long
        get() = prefs.getLong(KEY_INTERVAL, 1000L)
        set(value) {
            prefs.edit().putLong(KEY_INTERVAL, value.coerceIn(200L, 10_000L)).apply()
        }

    var sensorMode: Boolean
        get() = prefs.getBoolean(KEY_SENSOR, false)
        set(value) {
            prefs.edit().putBoolean(KEY_SENSOR, value).apply()
        }

    private companion object {
        const val KEY_SITES = "sites_json"
        const val KEY_SELECTED = "selected_site"
        const val KEY_SPEED = "speed_kmh"
        const val KEY_CLOCKWISE = "clockwise"
        const val KEY_CYCLES = "cycles"
        const val KEY_INTERVAL = "interval_ms"
        const val KEY_SENSOR = "sensor_mode"
    }
}
