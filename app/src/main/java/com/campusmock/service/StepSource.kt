package com.campusmock.service

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.HandlerThread
import java.util.concurrent.atomic.AtomicInteger

/**
 * Reads TYPE_STEP_DETECTOR from the real sensor framework and counts steps for the tick loop.
 * Read-only: nothing is written back to SensorManager.
 *
 * Callbacks run on their own HandlerThread and only bump an atomic counter, so the service can
 * drain it from the tick loop without sharing a lock with the sensor thread.
 */
class StepSource(context: Context) {

    private val manager: SensorManager? = context.getSystemService(SensorManager::class.java)
    private val sensor: Sensor? = manager?.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)
    private val pending = AtomicInteger(0)
    private var thread: HandlerThread? = null

    private val listener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            if (event.sensor.type == Sensor.TYPE_STEP_DETECTOR) pending.incrementAndGet()
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    val available: Boolean get() = sensor != null

    /** False when the device has no step detector or the listener cannot be registered. */
    fun start(): Boolean {
        val s = sensor ?: return false
        val m = manager ?: return false
        val t = thread ?: HandlerThread("campusmock-steps").also { it.start() }.also { thread = it }
        return m.registerListener(listener, s, SensorManager.SENSOR_DELAY_NORMAL, Handler(t.looper))
    }

    fun stop() {
        runCatching { manager?.unregisterListener(listener) }
        thread?.quitSafely()
        thread = null
        pending.set(0)
    }

    /** Steps since the previous call. */
    fun drainSteps(): Int = pending.getAndSet(0)
}
