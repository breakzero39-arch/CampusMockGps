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
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import com.campusmock.MainActivity
import com.campusmock.R
import com.campusmock.core.LatLng
import com.campusmock.core.RoutePath
import com.campusmock.core.RoutePlayer
import com.campusmock.core.RoutePoint
import com.campusmock.core.RunClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Foreground service that owns the Android test provider. It injects locations through the
 * official LocationManager test API only; it never touches location flags or integrity checks.
 */
class MockLocationService : Service() {

    companion object {
        const val ACTION_START = "com.campusmock.action.START"
        const val ACTION_PAUSE = "com.campusmock.action.PAUSE"
        const val ACTION_RESUME = "com.campusmock.action.RESUME"
        const val ACTION_STOP = "com.campusmock.action.STOP"

        private const val CHANNEL_ID = "mock_simulation"
        private const val NOTIFICATION_ID = 4301
        private const val PROVIDER = LocationManager.GPS_PROVIDER
        private const val WAKE_LOCK_TAG = "CampusMockGps:simulation"
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())
    private lateinit var locationManager: LocationManager
    private lateinit var notificationManager: NotificationManager

    private var tickJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var providerInstalled = false

    @Volatile
    private var plan: SimPlan? = null

    @Volatile
    private var path: RoutePath? = null

    @Volatile
    private var player: RoutePlayer? = null

    @Volatile
    private var sessionActive = false

    private var clock = RunClock()

    @Volatile
    private var lastTickMs = 0L

    @Volatile
    private var paused = false

    @Volatile
    private var speedMps = 0.0

    @Volatile
    private var lastPosition: LatLng? = null

    override fun onCreate() {
        super.onCreate()
        locationManager = getSystemService(LocationManager::class.java)
        notificationManager = getSystemService(NotificationManager::class.java)
        createChannel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSession(null)
                return START_NOT_STICKY
            }

            ACTION_PAUSE -> {
                pauseSimulation()
                return START_NOT_STICKY
            }

            ACTION_RESUME -> {
                resumeSimulation()
                return START_NOT_STICKY
            }
        }

        // Guard against a second start request while a session already exists.
        if (plan != null) return START_NOT_STICKY

        val request = Engine.plan
        if (request == null) {
            Engine.reportError("没有可运行的模拟任务")
            stopSelf()
            return START_NOT_STICKY
        }

        if (!startInForeground("正在准备模拟…")) return START_NOT_STICKY

        if (!MockPermission.isGranted(this)) {
            failAndStop("未授权模拟位置。请在系统「开发者选项 → 选择模拟位置信息应用」中选择本应用")
            return START_NOT_STICKY
        }

        if (!installProvider()) return START_NOT_STICKY
        beginSession(request)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        tickJob?.cancel()
        tickJob = null
        releaseProvider()
        releaseWakeLock()
        Engine.plan = null
        Engine.state.value = Engine.state.value.copy(
            active = false,
            paused = false,
            position = null,
            speedMps = 0.0
        )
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
        clock = RunClock()
        clock.start(SystemClock.elapsedRealtime())
        lastTickMs = SystemClock.elapsedRealtime()
        paused = false
        sessionActive = true
        acquireWakeLock()

        val first = routePath.pointAt(0.0)
        lastPosition = first.position
        inject(first, speedMps)
        updateNotification("模拟中 · ${request.siteName}")
        publish()
        startTicking()
    }

    private fun startTicking() {
        val currentPlan = plan ?: return
        val interval = currentPlan.config.intervalMs.coerceIn(200L, 10_000L)
        tickJob?.cancel()
        tickJob = scope.launch(Dispatchers.Default) {
            while (isActive) {
                delay(interval)
                val tickAt = SystemClock.elapsedRealtime()
                val dt = ((tickAt - lastTickMs).coerceAtLeast(0L)) / 1000.0
                lastTickMs = tickAt
                tick(dt)
                if (plan == null) break
            }
        }
    }

    private fun tick(dtSeconds: Double) {
        if (!sessionActive || paused) return
        val activePlayer = player ?: return
        val routePath = path ?: return

        activePlayer.advance(dtSeconds, speedMps)
        val point = routePath.pointAt(activePlayer.travelledM)
        lastPosition = point.position
        inject(point, speedMps)
        if (!sessionActive) return
        publish()

        if (activePlayer.finished) {
            onMain {
                stopSession("已完成 ${activePlayer.completedCycles} 圈，模拟已结束")
            }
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
        releaseProvider()
        releaseWakeLock()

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

        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun failAndStop(message: String) {
        sessionActive = false
        tickJob?.cancel()
        tickJob = null
        releaseProvider()
        releaseWakeLock()
        Engine.reportError(message)
        plan = null
        path = null
        player = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /** Runs a service/notification operation on the main thread regardless of the caller. */
    private fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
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
            speedMps = if (paused) 0.0 else speedMps,
            message = null
        )
    }

    // ---------------------------------------------------------------- test provider

    @SuppressLint("WrongConstant")
    private fun installProvider(): Boolean {
        return try {
            // A stale provider can survive a previous crash; clear it before adding.
            runCatching { locationManager.removeTestProvider(PROVIDER) }
            @Suppress("DEPRECATION")
            locationManager.addTestProvider(
                PROVIDER,
                /* requiresNetwork = */ false,
                /* requiresSatellite = */ true,
                /* requiresCell = */ false,
                /* hasMonetaryCost = */ false,
                /* supportsAltitude = */ true,
                /* supportsSpeed = */ true,
                /* supportsBearing = */ true,
                Criteria.POWER_LOW,
                Criteria.ACCURACY_FINE
            )
            locationManager.setTestProviderEnabled(PROVIDER, true)
            providerInstalled = true
            true
        } catch (t: Throwable) {
            failAndStop("无法创建模拟位置提供器：${t.message ?: t.javaClass.simpleName}")
            false
        }
    }

    private fun releaseProvider() {
        if (!providerInstalled) return
        runCatching { locationManager.setTestProviderEnabled(PROVIDER, false) }
        runCatching { locationManager.removeTestProvider(PROVIDER) }
        providerInstalled = false
    }

    private fun inject(point: RoutePoint, speed: Double) {
        val location = Location(PROVIDER).apply {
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
        try {
            locationManager.setTestProviderLocation(PROVIDER, location)
        } catch (t: Throwable) {
            onMain { failAndStop("写入模拟位置失败：${t.message ?: t.javaClass.simpleName}") }
        }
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
            true
        } catch (t: Throwable) {
            Engine.reportError(
                "无法启动前台定位服务：${t.message ?: t.javaClass.simpleName}。" +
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
