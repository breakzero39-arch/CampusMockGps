package com.campusmock.service

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.SystemClock
import com.campusmock.diagnostics.Diagnostics
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationServices
import com.google.android.gms.tasks.Task
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlin.coroutines.suspendCoroutine

internal fun frameworkMockProviders(): List<String> = buildList {
    add(LocationManager.GPS_PROVIDER)
    add(LocationManager.NETWORK_PROVIDER)
    if (Build.VERSION.SDK_INT >= 31) add(LocationManager.FUSED_PROVIDER)
}

@Suppress("DEPRECATION")
internal fun Location.hasMockFlag(): Boolean =
    if (Build.VERSION.SDK_INT >= 31) isMock else isFromMockProvider

internal fun recordMockInjection(provider: String, fix: Location, startedNs: Long, error: Throwable?) {
    Diagnostics.recordInjection(
        provider = provider,
        lat = fix.latitude,
        lon = fix.longitude,
        accuracy = fix.accuracy,
        speed = fix.speed,
        bearing = fix.bearing,
        timeMillis = fix.time,
        elapsedRealtimeNanos = fix.elapsedRealtimeNanos,
        success = error == null,
        error = error?.let { "${it.javaClass.simpleName}: ${it.message.orEmpty()}" },
        latencyMs = (SystemClock.elapsedRealtimeNanos() - startedNs) / 1_000_000L,
        isMockAtInjection = fix.hasMockFlag()
    )
}

/** Play services has its own mock mode, separate from the framework's fused provider. */
internal object GoogleMockLocation {
    const val PROVIDER = "google-flp"

    private data class Session(
        val id: Long,
        val client: FusedLocationProviderClient,
        val fix: Location? = null
    )

    private val request = MutableStateFlow<Session?>(null)
    private var nextSessionId = 0L

    init {
        // Keep mode changes serialized across foreground service restarts. A stop that arrives
        // during an enable waits for that task before disabling. Only the latest fix is queued.
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).launch {
            var active: Session? = null
            var lastSentNs = 0L
            request.collect { wanted ->
                val previous = active
                if (previous != null && previous.id != wanted?.id) {
                    val releaseError = if (setMode(previous, false) != null) setMode(previous, false) else null
                    Diagnostics.recordProvider(
                        PROVIDER, releaseError != null, releaseError != null,
                        if (releaseError == null) "已退出模拟模式" else "退出模拟模式失败",
                        releaseError?.let { it.message ?: it.javaClass.simpleName }
                    )
                    active = null
                    lastSentNs = 0L
                }

                if (wanted == null || request.value?.id != wanted.id) return@collect
                if (active == null) {
                    val error = setMode(wanted, true)
                    if (error != null) {
                        if (request.value?.id == wanted.id) {
                            request.value = null
                        }
                        Diagnostics.recordProvider(PROVIDER, false, false, "启用失败",
                            error.message ?: error.javaClass.simpleName)
                        return@collect
                    }
                    active = wanted
                    Diagnostics.recordProvider(PROVIDER, true, true, "已启用")
                }

                val fix = request.value?.takeIf { it.id == wanted.id }?.fix ?: return@collect
                if (fix.elapsedRealtimeNanos == lastSentNs) return@collect
                lastSentNs = fix.elapsedRealtimeNanos
                val startedNs = SystemClock.elapsedRealtimeNanos()
                val error = writeFix(wanted, fix)
                recordMockInjection(PROVIDER, fix, startedNs, error)
                if (error != null && request.value?.id == wanted.id) request.value = null
            }
        }
    }

    fun clientIfAvailable(context: Context): FusedLocationProviderClient? =
        if (GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context) == ConnectionResult.SUCCESS) {
            LocationServices.getFusedLocationProviderClient(context)
        } else {
            null
        }

    fun start(context: Context) {
        val result = runCatching { clientIfAvailable(context) }
        val client = result.getOrNull()
        if (client == null) {
            Diagnostics.recordProvider(PROVIDER, false, false, "Google Play 服务不可用",
                result.exceptionOrNull()?.message)
            return
        }
        Diagnostics.recordProvider(PROVIDER, false, false, "正在启用")
        request.value = Session(++nextSessionId, client)
    }

    fun offer(location: Location) {
        val session = request.value ?: return
        val fix = Location(location).apply { provider = "fused" }
        request.value = session.copy(fix = fix)
    }

    fun stop() {
        request.value = null
    }

    // The service checks the mock-location AppOp before starting. Catch both synchronous
    // permission changes and failures returned by Play services after the call.
    @SuppressLint("MissingPermission")
    private suspend fun setMode(session: Session, enabled: Boolean): Throwable? =
        runCatching { session.client.setMockMode(enabled).awaitCompletion() }.exceptionOrNull()

    @SuppressLint("MissingPermission")
    private suspend fun writeFix(session: Session, fix: Location): Throwable? =
        runCatching { session.client.setMockLocation(fix).awaitCompletion() }.exceptionOrNull()

    private suspend fun Task<Void>.awaitCompletion(): Unit = suspendCoroutine { continuation ->
        addOnCompleteListener { task ->
            val result = if (task.isSuccessful) Result.success(Unit)
            else Result.failure(task.exception ?: IllegalStateException("定位请求已取消"))
            continuation.resumeWith(result)
        }
    }
}
