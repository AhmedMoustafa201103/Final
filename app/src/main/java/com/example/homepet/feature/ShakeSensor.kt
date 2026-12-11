package com.example.homepet.feature

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.HandlerThread
import android.os.Process

/**
 * Accelerometer wrapper. Samples are processed on a private background thread that exists ONLY while listening;
 * the main thread is only touched when a shake is actually detected. No camera, microphone or screenshots involved.
 */
class ShakeSensor(ctx: Context, private val main: Handler, private val onShake: (Int) -> Unit) : SensorEventListener {
    private val sm = ctx.applicationContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val accel: Sensor? = sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val detector = ShakeDetector()
    private var thread: HandlerThread? = null

    val available: Boolean get() = accel != null
    val listening: Boolean get() = thread != null

    /** Starts listening (or just updates the thresholds when already listening). Returns false without a sensor. */
    fun start(sensitivity: Float, cooldownMs: Long): Boolean {
        val s = sm ?: return false
        val a = accel ?: return false
        detector.threshold = ShakeDetector.thresholdFor(sensitivity)
        detector.cooldownMs = cooldownMs
        if (thread != null) return true
        detector.reset()
        val t = HandlerThread("MimoShake", Process.THREAD_PRIORITY_BACKGROUND).also { it.start() }
        val ok = try { s.registerListener(this, a, SensorManager.SENSOR_DELAY_GAME, Handler(t.looper)) } catch (e: Exception) { false }
        if (!ok) { t.quitSafely(); return false }
        thread = t
        return true
    }

    fun stop() {
        val t = thread ?: return
        thread = null
        try { sm?.unregisterListener(this) } catch (_: Exception) {}
        t.quitSafely()
    }

    override fun onSensorChanged(e: SensorEvent) {
        val v = e.values
        if (v.size < 3) return
        val level = detector.onSample(v[0], v[1], v[2], e.timestamp / 1_000_000L)
        if (level > 0) main.post { onShake(level) }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}
