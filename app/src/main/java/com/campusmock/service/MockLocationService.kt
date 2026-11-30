package com.campusmock.service

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.location.Criteria
import android.location.Location
import android.location.LocationManager
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import com.campusmock.MainActivity
import com.campusmock.R
import com.campusmock.core.LatLng
import com.campusmock.core.RoutePath
import com.campusmock.core.RoutePlayer
import com.campusmock.core.RoutePoint
import com.campusmock.core.RunClock
import com.campusmock.core.STEP_LENGTH_M
import com.campusmock.core.stepSpeedMps
import com.campusmock.diagnostics.Diagnostics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Foreground service that owns the framework test providers and the Google fused mock session.
 */
class MockLocationService : Service() {

    companion object {
        const val ACTION_START = "com.campusmock.action.START"
        const val ACTION_PAUSE = "com.campusmock.action.PAUSE"
        const val ACTION_RESUME = "com.campusmock.action.RESUME"
        const val ACTION_STOP = "com.campusmock.action.STOP"

        private const val CHANNEL_ID = "mock_simulation"
        private const val NOTIFICATION_ID = 4301
        private const val WAKE_LOCK_TAG = "CampusMockGps:simulation"
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var locationManager: LocationManager
    private lateinit var notificationManager: NotificationManager

    private var tickJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private val installedProviders = linkedSetOf<String>()
    private val enabledProviders = linkedSetOf<String>()

    private var plan: SimPlan? = null

    private var path: RoutePath? = null

    private var player: RoutePlayer? = null

    private var sessionActive = false

    private var clock = RunClock()

    private var lastTickMs = 0L

    private var paused = false

    private var speedMps = 0.0

    /** Speed actually applied on the last tick (constant config, or measured from steps). */
    private var lastEffectiveSpeed = 0.0

    private var sensorMode = false
    private var stepSource: StepSource? = null

    private var lastPosition: LatLng? = null

    override fun onCreate() {
        super.onCreate()
        locationManager = getSystemService(LocationManager::class.java)
        notificationManager = getSystemService(NotificationManager::class.java)
        createChannel()
        Diagnostics.log("I", "service created")
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                Diagnostics.log("I", "action STOP")
                stopSession(null)
                return START_NOT_STICKY
            }

            ACTION_PAUSE -> {
                Diagnostics.log("I", "action PAUSE")
                pauseSimulation()
                return START_NOT_STICKY
            }

            ACTION_RESUME -> {
                Diagnostics.log("I", "action RESUME")
                resumeSimulation()
                return START_NOT_STICKY
            }
        }

        // Guard against a second start request while a session already exists.
        if (plan != null) {
            Diagnostics.log("W", "duplicate ACTION_START ignored")
            return START_NOT_STICKY
        }

        val request = Engine.plan
        if (request == null) {
            Diagnostics.log("E", "ACTION_START without a plan")
            Engine.reportError("没有可运行的模拟任务")
            stopSelf()
            return START_NOT_STICKY
        }
        Diagnostics.log("I", "action START site=${request.siteName}")

        if (!startInForeground("正在准备模拟…")) return START_NOT_STICKY

        if (!MockPermission.isGranted(this)) {
            failAndStop("未授权模拟位置。请在系统「开发者选项 → 选择模拟位置信息应用」中选择本应用")
            return START_NOT_STICKY
        }

        if (!installProviders()) return START_NOT_STICKY
        beginSession(request)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        tickJob?.cancel()
        tickJob = null
        releaseProviders()
        releaseWakeLock()
        stopStepSource()
        Engine.plan = null
        Engine.state.value = Engine.state.value.copy(
            active = false,
            paused = false,
            position = null,
            speedMps = 0.0
        )
        Diagnostics.setService(false, false)
        Diagnostics.log("I", "service destroyed")
        scope.cancel()
        super.onDestroy()
    }

    // ---------------------------------------------------------------- session

    private fun beginSession(request: SimPlan) {
        val ring = if (request.config.clockwise) request.route else request.route.reversed()
        val routePath = try {
            RoutePath(ring)
        } catch (t: Throwable) {
            failAndStop("路线无效：${t.message ?: "无法构建路线"}")
            return
        }

        plan = request
        path = routePath
        player = RoutePlayer(routePath.lengthM, request.config.cycles)
        speedMps = (request.config.speedKmh / 3.6).coerceAtLeast(0.1)
        sensorMode = request.config.sensorMode
        clock = RunClock()
        clock.start(SystemClock.elapsedRealtime())
        lastTickMs = SystemClock.elapsedRealtime()
        paused = false
        sessionActive = true
        Diagnostics.setService(true, false, request.config.intervalMs)
        Diagnostics.log(
            "I",
            "session begin site=${request.siteName} route=${routePath.lengthM.toInt()}m " +
                "speed=${request.config.speedKmh}km/h interval=${request.config.intervalMs}ms " +
                "cycles=${request.config.cycles}"
        )
        acquireWakeLock()
        GoogleMockLocation.start(applicationContext)
        startStepSource()
        // In sensor mode the tester has not walked yet, so report 0 until the first steps land.
        lastEffectiveSpeed = if (sensorMode) 0.0 else speedMps

        val first = routePath.pointAt(0.0)
        lastPosition = first.position
        if (!inject(first, lastEffectiveSpeed)) return
        updateNotification("模拟中 · ${request.siteName}")
        publish()
        startTicking()
    }

    private fun startTicking() {
        val currentPlan = plan ?: return
        val interval = currentPlan.config.intervalMs.coerceIn(200L, 10_000L)
        tickJob?.cancel()
        Diagnostics.log("I", "tick loop start interval=${interval}ms")
        // Keep ticks and provider changes on the service thread so stop cannot race a write.
        tickJob = scope.launch {
            while (isActive) {
                delay(interval)
                val tickAt = SystemClock.elapsedRealtime()
                val gap = (tickAt - lastTickMs).coerceAtLeast(0L)
                val dt = gap / 1000.0
                lastTickMs = tickAt
                Diagnostics.recordTick(gap, interval)
                tick(dt)
                if (plan == null) break
            }
        }
    }

    private fun tick(dtSeconds: Double) {
        if (!sessionActive || paused) return
        val activePlayer = player ?: return
        val routePath = path ?: return

        val speed = if (sensorMode) {
            val steps = stepSource?.drainSteps() ?: 0
            Diagnostics.recordSteps(steps)
            stepSpeedMps(steps, dtSeconds)
        } else {
            speedMps
        }
        lastEffectiveSpeed = speed
        activePlayer.advance(dtSeconds, speed)
        val point = routePath.pointAt(activePlayer.travelledM)
        lastPosition = point.position
        if (!inject(point, speed)) return
        publish()

        if (activePlayer.finished) {
            stopSession("已完成 ${activePlayer.completedCycles} 圈，模拟已结束")
        }
    }

    private fun pauseSimulation() {
        if (plan == null || paused) return
        paused = true
        tickJob?.cancel()
        tickJob = null
        val now = SystemClock.elapsedRealtime()
        clock.pause(now)
        lastTickMs = now
        releaseWakeLock()
        stopStepSource()
        Diagnostics.setService(true, true)
        Diagnostics.log("I", "session paused")
        plan?.let { updateNotification("已暂停 · ${it.siteName}") }
        publish()
    }

    private fun resumeSimulation() {
        if (plan == null || !paused) return
        paused = false
        val now = SystemClock.elapsedRealtime()
        lastTickMs = now
        clock.start(now)
        acquireWakeLock()
        startStepSource()
        Diagnostics.setService(true, false)
        Diagnostics.log("I", "session resumed")
        plan?.let { updateNotification("模拟中 · ${it.siteName}") }
        publish()
        startTicking()
    }

    private fun stopSession(message: String?) {
        sessionActive = false
        val now = SystemClock.elapsedRealtime()
        clock.pause(now)
        tickJob?.cancel()
        tickJob = null
        releaseProviders()
        releaseWakeLock()
        stopStepSource()
        lastEffectiveSpeed = 0.0

        Engine.state.value = Engine.state.value.copy(
            active = false,
            paused = false,
            position = null,
            elapsedMs = clock.elapsedMs(now),
            speedMps = 0.0,
            message = message
        )
        Engine.plan = null
        plan = null
        path = null
        player = null
        paused = false
        lastPosition = null
        Diagnostics.setService(false, false)
        Diagnostics.log("I", "session stop message=${message ?: "-"}")

        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun failAndStop(message: String) {
        sessionActive = false
        tickJob?.cancel()
        tickJob = null
        releaseProviders()
        releaseWakeLock()
        stopStepSource()
        lastEffectiveSpeed = 0.0
        Engine.reportError(message)
        plan = null
        path = null
        player = null
        Diagnostics.setService(false, false)
        Diagnostics.log("E", "session fail: $message")
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun publish() {
        val now = SystemClock.elapsedRealtime()
        val activePlayer = player
        Engine.state.value = Engine.Snapshot(
            active = plan != null,
            paused = paused,
            position = lastPosition,
            distanceM = activePlayer?.totalDistanceM ?: 0.0,
            lapDistanceM = activePlayer?.travelledM ?: 0.0,
            elapsedMs = clock.elapsedMs(now),
            completedCycles = activePlayer?.completedCycles ?: 0,
            lapLengthM = path?.lengthM ?: 0.0,
            speedMps = if (paused) 0.0 else lastEffectiveSpeed,
            message = null
        )
    }

    // ---------------------------------------------------------------- step sensor

    /** Falls back to the constant speed when the device has no step detector or lacks permission. */
    private fun startStepSource() {
        if (!sensorMode || stepSource != null) return
        val source = StepSource(applicationContext)
        if (!source.available || !source.start()) {
            source.stop()
            sensorMode = false
            Diagnostics.log("W", "step sensor unavailable; using constant speed")
            return
        }
        stepSource = source
        Diagnostics.log("I", "step sensor started step=${STEP_LENGTH_M}m")
    }

    private fun stopStepSource() {
        stepSource?.stop()
        stepSource = null
    }

    // ---------------------------------------------------------------- test provider

    private fun installProviders(): Boolean {
        for (provider in frameworkMockProviders()) {
            if (!installProvider(provider) && provider == LocationManager.GPS_PROVIDER) {
                val error = Diagnostics.snapshot.value.providers[provider]?.lastError.orEmpty()
                failAndStop("无法创建 GPS 模拟位置提供器：$error")
                return false
            }
        }
        return true
    }

    @SuppressLint("WrongConstant")
    private fun installProvider(provider: String): Boolean {
        return try {
            val isGps = provider == LocationManager.GPS_PROVIDER
            val isNetwork = provider == LocationManager.NETWORK_PROVIDER
            @Suppress("DEPRECATION")
            locationManager.addTestProvider(
                provider,
                /* requiresNetwork = */ isNetwork,
                /* requiresSatellite = */ isGps,
                /* requiresCell = */ isNetwork,
                /* hasMonetaryCost = */ false,
                /* supportsAltitude = */ true,
                /* supportsSpeed = */ true,
                /* supportsBearing = */ true,
                Criteria.POWER_LOW,
                if (isNetwork) Criteria.ACCURACY_COARSE else Criteria.ACCURACY_FINE
            )
            installedProviders += provider
            locationManager.setTestProviderEnabled(provider, true)
            enabledProviders += provider
            Diagnostics.recordProvider(provider, true, true, "已启用")
            true
        } catch (error: RuntimeException) {
            releaseProvider(provider, "启用失败", error)
            false
        }
    }

    private fun releaseProviders() {
        GoogleMockLocation.stop()
        for (provider in installedProviders.toList().asReversed()) {
            releaseProvider(provider)
        }
    }

    private fun releaseProvider(provider: String, event: String = "已移除", cause: Throwable? = null) {
        val removalError = if (provider in installedProviders) {
            runCatching { locationManager.removeTestProvider(provider) }
                .onSuccess { installedProviders.remove(provider) }
                .exceptionOrNull()
        } else {
            null
        }
        enabledProviders.remove(provider)
        val error = listOfNotNull(cause?.message ?: cause?.javaClass?.simpleName,
            removalError?.let { "移除失败：${it.message ?: it.javaClass.simpleName}" })
            .takeIf { it.isNotEmpty() }?.joinToString(" · ")
        Diagnostics.recordProvider(provider, provider in installedProviders, false, event, error)
    }

    private fun inject(point: RoutePoint, speed: Double): Boolean {
        val location = Location(LocationManager.GPS_PROVIDER).apply {
            latitude = point.position.lat
            longitude = point.position.lon
            altitude = 20.0
            accuracy = 5f
            this.speed = speed.toFloat()
            bearing = point.bearingDeg.toFloat()
            time = System.currentTimeMillis()
            elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
            verticalAccuracyMeters = 5f
            speedAccuracyMetersPerSecond = 0.5f
            bearingAccuracyDegrees = 5f
        }
        for (provider in enabledProviders.toList()) {
            val fix = Location(location).apply { this.provider = provider }
            val startedNs = SystemClock.elapsedRealtimeNanos()
            val error = runCatching { locationManager.setTestProviderLocation(provider, fix) }
                .exceptionOrNull()
            recordMockInjection(provider, fix, startedNs, error)
            if (error != null) {
                if (provider == LocationManager.GPS_PROVIDER) {
                    failAndStop("写入 GPS 模拟位置失败：${error.message ?: error.javaClass.simpleName}")
                    return false
                }
                releaseProvider(provider, "写入失败，已停用", error)
            }
        }
        GoogleMockLocation.offer(location)
        return true
    }

    // ---------------------------------------------------------------- notification

    private fun createChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "模拟定位运行状态",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "显示模拟进度，并提供暂停、继续、停止操作"
            setShowBadge(false)
            enableLights(false)
            enableVibration(false)
        }
        notificationManager.createNotificationChannel(channel)
    }

    private fun startInForeground(text: String): Boolean {
        return try {
            startForeground(
                NOTIFICATION_ID,
                buildNotification(text),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            )
            Diagnostics.log("I", "foreground service started type=location")
            true
        } catch (t: Throwable) {
            val error = t.message ?: t.javaClass.simpleName
            Diagnostics.log("E", "foreground service failed: $error")
            Engine.reportError(
                "无法启动前台定位服务：$error。" +
                    "Android 14 及以上需要授予定位权限"
            )
            stopSelf()
            false
        }
    }

    private fun updateNotification(text: String) {
        notificationManager.notify(NOTIFICATION_ID, buildNotification(text))
    }

    private fun buildNotification(text: String): Notification {
        val contentIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_mock)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setContentIntent(contentIntent)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)

        if (paused) {
            builder.addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(this, R.drawable.ic_stat_mock),
                    "继续",
                    servicePendingIntent(ACTION_RESUME, 2)
                ).build()
            )
        } else {
            builder.addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(this, R.drawable.ic_stat_mock),
                    "暂停",
                    servicePendingIntent(ACTION_PAUSE, 1)
                ).build()
            )
        }
        builder.addAction(
            Notification.Action.Builder(
                Icon.createWithResource(this, R.drawable.ic_stat_mock),
                "停止",
                servicePendingIntent(ACTION_STOP, 3)
            ).build()
        )
        return builder.build()
    }

    private fun servicePendingIntent(action: String, requestCode: Int): PendingIntent =
        PendingIntent.getService(
            this,
            requestCode,
            Intent(this, MockLocationService::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    // ---------------------------------------------------------------- power

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(PowerManager::class.java)
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG).apply {
            setReferenceCounted(false)
            // Renewed by relaunching a session; the timeout prevents a leaked lock after a crash.
            acquire(6 * 60 * 60 * 1000L)
        }
    }

    private fun releaseWakeLock() {
        val lock = wakeLock ?: return
        runCatching { if (lock.isHeld) lock.release() }
        wakeLock = null
    }
}
