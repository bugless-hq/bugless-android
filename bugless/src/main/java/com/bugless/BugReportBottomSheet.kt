package com.bugless

import android.content.ContentResolver
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException


/**
 * Presents the category selector and report flow in a Compose host.
 *
 * @param onSubmit Called after a successful upload. The first argument is empty because the report form
 * collects a description without a separate title.
 * @param onCancel Called when the sheet closes, including when the reporter acknowledges success.
 * @param loading Temporarily disables editing, submission, and dismissal while a host operation is in progress.
 */
@Composable
fun BugReportBottomSheet(
    onSubmit: (title: String, description: String, email: String?, screenshot: Bitmap?) -> Unit,
    onCancel: () -> Unit,
    loading: Boolean = false
) {
    val openingGeneration = rememberSaveable { BugReporter.diagnosticsGeneration() }
    ReportSheet(openingGeneration, null, null, onSubmit, onCancel, loading)
}

private val lightReportColors = lightColorScheme(
    primary = Color(0xFF007AFF), surface = Color.White, onSurface = Color.Black,
    surfaceVariant = Color(0xFFF2F2F7), onSurfaceVariant = Color(0xFF65656B), outlineVariant = Color(0xFFC6C6C8)
)
private val darkReportColors = darkColorScheme(
    primary = Color(0xFF0A84FF), surface = Color(0xFF1C1C1E), onSurface = Color.White,
    surfaceVariant = Color(0xFF2C2C2E), onSurfaceVariant = Color(0xFFAAAAAF), outlineVariant = Color(0xFF545458)
)
private val expandedReportShape = RoundedCornerShape(topStart = 36.dp, topEnd = 36.dp)
private val compactReportShape = RoundedCornerShape(36.dp)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
internal fun ReportSheet(
    openingGeneration: String,
    initialScreenshot: Uri?,
    capturedScreenshot: Bitmap?,
    onSubmit: (title: String, description: String, email: String?, screenshot: Bitmap?) -> Unit,
    onClose: () -> Unit,
    loading: Boolean
) {
    val context = LocalContext.current
    val hostAppName = remember(context) {
        context.applicationInfo.loadLabel(context.packageManager).toString()
    }
    val resolver = context.contentResolver
    var type by rememberSaveable { mutableStateOf<ReportType?>(null) }
    var description by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    var screenshotUri by rememberSaveable { mutableStateOf(initialScreenshot?.toString()) }
    var captureAttached by rememberSaveable { mutableStateOf(capturedScreenshot != null) }
    var screenshot by remember { mutableStateOf(capturedScreenshot.takeIf { captureAttached }) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var submitted by rememberSaveable { mutableStateOf(false) }
    var submitting by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val draft = remember(openingGeneration) { ReportDraft() }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val screenshotError = stringResource(R.string.bugless_screenshot_error)
    val sendError = stringResource(R.string.bugless_send_error)
    val busy = loading || submitting || (type != null && screenshotUri != null && screenshot == null)
    val preventDismissal by rememberUpdatedState(busy)
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true) {
        it != SheetValue.Hidden || !preventDismissal
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri?.scheme == "content") {
            error = null
            screenshotUri = uri.toString()
        } else if (uri != null) {
            error = screenshotError
        }
    }

    LaunchedEffect(screenshotUri, captureAttached) {
        val uri = screenshotUri
        screenshot = if (uri == null) {
            capturedScreenshot.takeIf { captureAttached }
        } else {
            withContext(Dispatchers.IO) { resolver.readScreenshot(Uri.parse(uri)) }
        }
        if (uri != null && screenshot == null) {
            screenshotUri = null
            error = screenshotError
        }
    }

    val darkAppearance = isSystemInDarkTheme()
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    MaterialTheme(colorScheme = if (darkAppearance) darkReportColors else lightReportColors) {
        ModalBottomSheet(
            onDismissRequest = { if (!busy) onClose() },
            sheetState = sheetState,
            containerColor = Color.Transparent,
            scrimColor = Color.Black.copy(alpha = if (darkAppearance) 0.38f else 0.20f),
            dragHandle = null
        ) {
            val selected = type
            val compact = submitted || selected == null
            val shape = if (compact) compactReportShape else expandedReportShape
            val insets = if (compact) {
                Modifier.padding(start = 8.dp, end = 8.dp, bottom = 8.dp)
            } else {
                Modifier.windowInsetsPadding(
                    WindowInsets.statusBars.union(WindowInsets.displayCutout)
                        .only(WindowInsetsSides.Top).union(WindowInsets(top = 24.dp))
                )
                    .padding(top = if (landscape) 0.dp else 38.dp)
            }
            val surface = when {
                !compact -> MaterialTheme.colorScheme.surface
                darkAppearance -> Color(0xFF383838)
                else -> Color(0xFFF3F3F3)
            }
            Box(
                Modifier.fillMaxWidth().then(insets).animateContentSize().clip(shape).background(surface)
            ) {
                when {
                    submitted -> ReportSuccess(onClose)
                    selected == null -> ReportSelector(
                        hostAppName, !busy, darkAppearance, ReportTriggers.preference(context, openingGeneration)
                    ) { type = it }
                    else -> ReportForm(
                        type = selected,
                        email = email,
                        onEmail = { email = it },
                        description = description,
                        onDescription = { if (it.length <= MAX_REPORT_DESCRIPTION_LENGTH) description = it },
                        screenshot = screenshot,
                        onAttachment = {
                            if (screenshot != null) {
                                screenshot = null
                                screenshotUri = null
                                captureAttached = false
                            } else {
                                launcher.launch("image/*")
                            }
                        },
                        busy = busy,
                        submitting = submitting || loading,
                        canSend = !busy && description.isNotBlank() && ReportFields.isValidEmail(email),
                        onClose = onClose,
                        onSend = send@{
                            if (submitting) return@send
                            submitting = true
                            focusManager.clearFocus()
                            keyboard?.hide()
                            scope.launch {
                                try {
                                    val reporterEmail = email.trim().takeIf { it.isNotEmpty() }
                                    val result = BugReporter.uploadForGeneration(
                                        "", description, reporterEmail, screenshot, openingGeneration, selected, draft
                                    )
                                    if (result.isSuccess) {
                                        submitted = true
                                        onSubmit("", description, reporterEmail, screenshot)
                                    } else {
                                        error = result.exceptionOrNull()?.message ?: sendError
                                    }
                                } finally {
                                    submitting = false
                                }
                            }
                        }
                    )
                }
            }
        }
        error?.let { ReportFailure(it) { error = null } }
    }
}

private fun ContentResolver.readScreenshot(uri: Uri): Bitmap? = try {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    if (options.outWidth <= 0 || options.outHeight <= 0) {
        null
    } else {
        val dimension = maxOf(options.outWidth, options.outHeight)
        var sample = 1
        while (dimension / sample > 1920) sample *= 2
        options.inSampleSize = sample
        options.inJustDecodeBounds = false
        openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    }
} catch (_: IOException) {
    null
} catch (_: SecurityException) {
    null
} catch (_: IllegalArgumentException) {
    null
}
