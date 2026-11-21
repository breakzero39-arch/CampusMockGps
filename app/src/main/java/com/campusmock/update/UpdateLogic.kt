package com.campusmock.update

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

data class UpdateInfo(
    val versionName: String,
    val notes: String,
    val downloadUrl: String,
    val assetName: String,
    val sizeBytes: Long
)

/** Pure parsing/version logic, unit-testable on the JVM. */
object UpdateLogic {

    /**
     * Parses the GitHub "latest release" JSON. Returns null when the release has no APK asset.
     * The release tag is used as the version, e.g. "v1.2" -> "1.2".
     */
    fun parseLatestRelease(json: String): UpdateInfo? {
        val root = runCatching { Json.parseToJsonElement(json).jsonObject }.getOrNull() ?: return null
        val tag = root["tag_name"]?.jsonPrimitive?.contentOrNull?.trim() ?: return null
        val version = tag.removePrefix("v").removePrefix("V").trim()
        if (version.isBlank()) return null

        val notes = root["body"]?.jsonPrimitive?.contentOrNull.orEmpty().take(4000)
        val assets = root["assets"]?.jsonArray ?: return null
        var url: String? = null
        var name = ""
        var size = 0L
        for (asset in assets) {
            val obj = asset.jsonObject
            val assetName = obj["name"]?.jsonPrimitive?.contentOrNull ?: continue
            if (!assetName.endsWith(".apk", ignoreCase = true)) continue
            val download = obj["browser_download_url"]?.jsonPrimitive?.contentOrNull
            if (!download.isNullOrBlank()) {
                url = download
                name = assetName
                size = obj["size"]?.jsonPrimitive?.longOrNull ?: 0L
                break
            }
        }
        return url?.let { UpdateInfo(version, notes, it, name, size) }
    }

    /** Numeric dotted-version comparison; non-numeric suffixes are ignored. */
    fun isNewer(latest: String, current: String): Boolean {
        fun parts(value: String): List<Int> = value.trim()
            .removePrefix("v")
            .removePrefix("V")
            .split('.')
            .map { part -> part.takeWhile { it.isDigit() }.toIntOrNull() ?: 0 }

        val a = parts(latest)
        val b = parts(current)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }
}
