package com.zerobugs

import android.os.Handler
import android.os.Looper
import java.util.UUID

/** Owns the report activity slot on the main thread, including its transition into view. */
internal object ReportPresentation {
    private var id: String? = null
    private var started = false
    val active: Boolean get() = id != null

    fun reserve(): String? {
        if (active) return null
        val requestId = UUID.randomUUID().toString()
        id = requestId
        started = false
        Handler(Looper.getMainLooper()).postDelayed({
            if (!started) release(requestId)
        }, 10_000)
        return requestId
    }

    fun attach(requestId: String): Boolean {
        if (id != null && id != requestId) return false
        id = requestId
        started = true
        return true
    }

    fun release(requestId: String) {
        if (id == requestId) id = null
    }
}
