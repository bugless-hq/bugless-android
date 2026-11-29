package com.zerobugs

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.lifecycle.ViewModelProvider

internal class ReportActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val presentationId = intent.getStringExtra(PRESENTATION_ID)
        if (presentationId == null || !ReportPresentation.attach(presentationId)) {
            finish()
            return
        }
        val openingGeneration = intent.getStringExtra(OPENING_GENERATION).orEmpty()
        val capture = ViewModelProvider(this)[ReportWindowImage::class.java]
        ReportWindowCapture.take(intent.getStringExtra(CAPTURE_ID), openingGeneration)?.let {
            capture.bitmap = it
        }
        setContent {
            ReportSheet(
                openingGeneration = openingGeneration,
                initialScreenshot = intent.data,
                capturedScreenshot = capture.bitmap,
                onSubmit = { _, _, _, _ -> },
                onClose = ::finish,
                loading = false
            )
        }
    }

    override fun onDestroy() {
        if (!isChangingConfigurations) {
            intent.getStringExtra(PRESENTATION_ID)?.let(ReportPresentation::release)
        }
        super.onDestroy()
    }

    companion object {
        const val PRESENTATION_ID = "com.zerobugs.PRESENTATION_ID"
        const val OPENING_GENERATION = "com.zerobugs.OPENING_GENERATION"
        const val CAPTURE_ID = "com.zerobugs.CAPTURE_ID"
    }
}
