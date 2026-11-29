package com.bugless

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import androidx.annotation.RequiresApi
import java.lang.ref.WeakReference

internal object ReportTriggers : Application.ActivityLifecycleCallbacks {
    private var application: Application? = null
    private var mode = ReportTrigger.MANUAL
    private var generation: String? = null
    private var resumed = WeakReference<Activity>(null)
    private var subscription: Any? = null
    private var unregister: (() -> Unit)? = null
    private var lastOpenedAt: Long? = null

    fun configure(app: Application, trigger: ReportTrigger, projectGeneration: String) {
        if (application !== app) {
            clear()
            application = app
            app.registerActivityLifecycleCallbacks(this)
        }
        mode = trigger
        generation = projectGeneration
        observeForeground()
    }

    fun clear() {
        stopObserving()
        application?.unregisterActivityLifecycleCallbacks(this)
        application = null
        generation = null
        resumed.clear()
        mode = ReportTrigger.MANUAL
        lastOpenedAt = null
    }

    fun preference(context: Context, projectGeneration: String): TriggerPreference? {
        val app = application ?: return null
        if (context.applicationContext !== app || generation != projectGeneration) return null
        val supported = when (mode) {
            ReportTrigger.MANUAL -> false
            ReportTrigger.SHAKE -> accelerometer(app) != null
            ReportTrigger.SCREENSHOT -> ScreenshotSignal.supported(app)
        }
        return if (supported) TriggerPreference(app, mode) else null
    }

    private fun observeForeground() {
        stopObserving()
        val activity = resumed.get() ?: return
        val expectedGeneration = generation ?: return
        val preference = preference(activity, expectedGeneration) ?: return
        if (!preference.enabled) return

        val current = Any()
        subscription = current
        fun canOpen() = subscription === current && resumed.get() === activity &&
            !activity.isFinishing && !activity.isDestroyed && activity.hasWindowFocus() &&
            generation == expectedGeneration && BugReporter.diagnosticsGeneration() == expectedGeneration &&
            preference.enabled && !ReportPresentation.active &&
            (preference.mode != ReportTrigger.SCREENSHOT ||
                activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE == 0)

        val signal = signal@{
            if (!canOpen()) return@signal
            val now = SystemClock.elapsedRealtime()
            if (lastOpenedAt?.let { now - it < 1_500 } == true) return@signal
            lastOpenedAt = now
            BugReporter.showAutomaticReport(activity, expectedGeneration, preference.mode, ::canOpen)
        }
        unregister = when (preference.mode) {
            ReportTrigger.SHAKE -> listenForShake(activity, signal)
            ReportTrigger.SCREENSHOT -> ScreenshotSignal.register(activity, signal)
            ReportTrigger.MANUAL -> null
        }
        if (unregister == null) subscription = null
    }

    private fun stopObserving() {
        subscription = null
        unregister?.invoke()
        unregister = null
    }

    override fun onActivityResumed(activity: Activity) {
        if (activity is ReportActivity) return
        resumed = WeakReference(activity)
        observeForeground()
    }

    override fun onActivityPaused(activity: Activity) {
        if (resumed.get() !== activity) return
        resumed.clear()
        stopObserving()
    }

    override fun onActivityDestroyed(activity: Activity) = onActivityPaused(activity)
    override fun onActivityStopped(activity: Activity) = onActivityPaused(activity)
    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
    override fun onActivityStarted(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
}

internal data class TriggerPreference(private val context: Context, val mode: ReportTrigger) {
    // Keep existing trigger choices when an app upgrades from 0.1.0.
    private val preferences get() = context.getSharedPreferences("com.zerobugs.report_triggers", Context.MODE_PRIVATE)

    val enabled: Boolean get() = preferences.getBoolean(mode.name, true)

    fun setEnabled(enabled: Boolean) {
        preferences.edit().putBoolean(mode.name, enabled).apply()
    }
}

private fun accelerometer(context: Context): Sensor? =
    (context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager)
        ?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

private fun listenForShake(activity: Activity, onShake: () -> Unit): (() -> Unit)? {
    val manager = activity.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return null
    val sensor = manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return null
    val detector = ShakeDetector()
    val listener = object : SensorEventListener {
        override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit

        override fun onSensorChanged(event: SensorEvent) {
            val (x, y, z) = event.values
            if (detector.sample(x * x + y * y + z * z, event.timestamp)) onShake()
        }
    }
    if (!manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)) return null
    return { manager.unregisterListener(listener) }
}

internal class ShakeDetector {
    private var previousPeak: Long? = null
    private var ready = true

    fun sample(squaredAcceleration: Float, nanos: Long): Boolean {
        if (squaredAcceleration < 170f) ready = true
        if (!ready || squaredAcceleration < 400f) return false
        ready = false
        val previous = previousPeak
        previousPeak = nanos
        if (previous == null || nanos - previous !in 80_000_000L..700_000_000L) return false
        previousPeak = null
        return true
    }
}

internal object ScreenshotSignal {
    private const val permission = "android.permission.DETECT_SCREEN_CAPTURE"

    fun supported(context: Context): Boolean = Build.VERSION.SDK_INT >= 34 &&
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    fun register(activity: Activity, onScreenshot: () -> Unit): (() -> Unit)? =
        if (Build.VERSION.SDK_INT >= 34 && supported(activity)) registerOnApi34(activity, onScreenshot) else null

    @RequiresApi(34)
    private fun registerOnApi34(activity: Activity, onScreenshot: () -> Unit): (() -> Unit)? {
        val callback = Activity.ScreenCaptureCallback { onScreenshot() }
        return try {
            activity.registerScreenCaptureCallback(activity.mainExecutor, callback)
            val dispose: () -> Unit = { activity.unregisterScreenCaptureCallback(callback) }
            dispose
        } catch (_: SecurityException) {
            null
        }
    }
}
