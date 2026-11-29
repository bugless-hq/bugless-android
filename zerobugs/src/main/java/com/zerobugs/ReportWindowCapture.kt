package com.zerobugs

import android.app.Activity
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.WindowManager
import androidx.annotation.RequiresApi
import androidx.lifecycle.ViewModel
import java.util.UUID
import java.util.WeakHashMap
import kotlin.math.roundToInt

/** Window capture and one-shot, in-process handoff to the report activity. Main thread only. */
internal object ReportWindowCapture {
    private const val MAX_DIMENSION = 1536
    private val main = Handler(Looper.getMainLooper())
    private val inFlight = WeakHashMap<Activity, Unit>()
    private var pending: Pending? = null

    fun capture(activity: Activity, generation: String, onReady: (String?) -> Unit) {
        if (!activity.canShowReport()) return
        if (Build.VERSION.SDK_INT < 26 || activity.isSecure() || !activity.hasWindowFocus()) {
            onReady(null)
            return
        }
        if (inFlight.containsKey(activity)) return
        val decor = activity.window.peekDecorView()
        if (decor == null || !decor.isShown || decor.width <= 0 || decor.height <= 0) {
            onReady(null)
            return
        }
        val scale = minOf(1f, MAX_DIMENSION.toFloat() / maxOf(decor.width, decor.height))
        val bitmap = try {
            Bitmap.createBitmap(
                (decor.width * scale).roundToInt().coerceAtLeast(1),
                (decor.height * scale).roundToInt().coerceAtLeast(1),
                Bitmap.Config.ARGB_8888
            )
        } catch (_: OutOfMemoryError) {
            onReady(null)
            return
        }
        inFlight[activity] = Unit
        requestCopy(activity, bitmap) { copied ->
            inFlight.remove(activity)
            if (!activity.canShowReport() || !activity.hasWindowFocus() ||
                BugReporter.diagnosticsGeneration() != generation) return@requestCopy
            val id = if (copied && !activity.isSecure()) keep(generation, bitmap) else null
            onReady(id)
        }
    }

    fun take(id: String?, generation: String): Bitmap? {
        val current = pending?.takeIf { it.id == id } ?: return null
        pending = null
        return current.bitmap.takeIf {
            current.generation == generation && BugReporter.diagnosticsGeneration() == generation
        }
    }

    private fun keep(generation: String, bitmap: Bitmap): String {
        val id = UUID.randomUUID().toString()
        pending = Pending(id, generation, bitmap)
        main.postDelayed({ if (pending?.id == id) pending = null }, 10_000)
        return id
    }

    @RequiresApi(26)
    private fun requestCopy(activity: Activity, bitmap: Bitmap, onFinished: (Boolean) -> Unit) {
        try {
            PixelCopy.request(activity.window, bitmap, { onFinished(it == PixelCopy.SUCCESS) }, main)
        } catch (_: IllegalArgumentException) {
            onFinished(false)
        }
    }

    private fun Activity.canShowReport() = !isFinishing && !isDestroyed

    private fun Activity.isSecure() = window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0

    private data class Pending(val id: String, val generation: String, val bitmap: Bitmap)
}

/** Holds the initial bitmap across report activity recreation without writing image data to saved state. */
internal class ReportWindowImage : ViewModel() {
    var bitmap: Bitmap? = null
}
