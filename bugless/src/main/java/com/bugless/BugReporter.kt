package com.bugless

import android.app.Activity
import android.app.Application
import androidx.annotation.MainThread
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.util.UUID

/** Configures Bugless, retains diagnostics in memory, and presents or submits reports. */
object BugReporter {
    private val lock = Any()
    private val logs = ArrayDeque<LogEntry>()
    private val networkLogs = ArrayDeque<NetworkLogEntry>()
    private var userAttributes: UserAttributes = emptyMap()
    private var sdkToken: String? = null
    private var generation = UUID.randomUUID().toString()

    /** Configures the project SDK token. Switching projects clears the previous project's diagnostics. */
    fun init(sdkToken: String) {
        val token = sdkToken.trim()
        require(token.isNotEmpty() && token.all { it in '!'..'~' }) { "A valid 0bugs SDK token is required." }
        synchronized(lock) {
            if (this.sdkToken != token) generation = UUID.randomUUID().toString()
            if (this.sdkToken != null && this.sdkToken != token) {
                logs.clear()
                networkLogs.clear()
                userAttributes = emptyMap()
            }
            if (this.sdkToken == null) {
                logs.indices.forEach { index ->
                    val entry = logs[index]
                    logs[index] = entry.copy(message = redact(entry.message, token))
                }
                networkLogs.indices.forEach { index ->
                    val entry = networkLogs[index]
                    networkLogs[index] = entry.copy(url = redact(entry.url, token))
                }
                userAttributes = userAttributes.filterKeys { !containsCredential(it, token) }
                    .mapValues { (_, value) -> redact(value, token) }
            }
            this.sdkToken = token
        }
    }

    /**
     * Configures a project and its automatic report trigger. Call from Application.onCreate on the main thread.
     *
     * @param application Host application used to watch foreground activity changes.
     * @param sdkToken Project SDK token.
     * @param trigger The one automatic event to observe, or [ReportTrigger.MANUAL].
     */
    @MainThread
    fun init(application: Application, sdkToken: String, trigger: ReportTrigger) {
        init(sdkToken)
        ReportTriggers.configure(application, trigger, diagnosticsGeneration())
    }

    /** Stops watching automatic events. Saved choices and manual report presentation remain available. */
    @MainThread
    fun stopAutomaticReporting() = ReportTriggers.clear()

    /** Replaces custom attributes. Credential fields are discarded and unsupported values are bounded. */
    fun setUserAttributes(attrs: Map<String, String>) = synchronized(lock) {
        userAttributes = attrs.asSequence()
            .filter { (key, _) -> key.isNotBlank() && key.length <= 128 && !containsCredential(key, sdkToken) }
            .take(50)
            .associate { (key, value) -> key to redact(value, sdkToken) }
    }

    /** Records an app diagnostic. Supply messages that are safe for your project to receive. */
    fun log(message: String, level: LogLevel = LogLevel.INFO) = synchronized(lock) {
        val entry = LogEntry(redact(message, sdkToken), level)
        if (logs.size == 100) logs.removeFirst()
        logs.addLast(entry)
    }

    /** Returns a snapshot of retained app diagnostics, oldest first. */
    fun getLogs(): List<LogEntry> = synchronized(lock) { logs.toList() }

    /** Returns a snapshot of retained network diagnostics, oldest first. */
    fun getNetworkLogs(): List<NetworkLogEntry> = synchronized(lock) { networkLogs.toList() }

    /** Returns a snapshot of sanitized custom reporter attributes. */
    fun getUserAttributes(): UserAttributes = synchronized(lock) { userAttributes.toMap() }

    /** Submits a new report with an optional title, email, and PNG screenshot. Success requires a valid report receipt. */
    suspend fun uploadBugReport(
        title: String,
        description: String,
        email: String?,
        screenshot: Bitmap?
    ): Result<Unit> = uploadForGeneration(title, description, email, screenshot, expectedGeneration = null)

    internal suspend fun uploadForGeneration(
        title: String,
        description: String,
        email: String?,
        screenshot: Bitmap?,
        expectedGeneration: String?,
        type: ReportType = ReportType.BUG,
        draft: ReportDraft = ReportDraft()
    ): Result<Unit> {
        val snapshot = reportDiagnostics(expectedGeneration).getOrElse { return Result.failure(it) }
        return try {
            withContext(Dispatchers.IO) {
                val report = ReportFields.prepare(title, description, email, type)
                ReportTransport.submit(report, snapshot, screenshot?.toPng(), draft = draft)
            }
            Result.success(Unit)
        } catch (error: CancellationException) {
            throw error
        } catch (error: IOException) {
            Result.failure(ReportSubmissionException("Could not reach Bugless. Check your connection and retry."))
        } catch (error: ReportSubmissionException) {
            Result.failure(error)
        }
    }

    internal fun reportDiagnostics(expectedGeneration: String?): Result<ReportDiagnostics> = synchronized(lock) {
        if (expectedGeneration != null && expectedGeneration != generation) {
            return Result.failure(ReportSubmissionException("The feedback project changed. Close this form and reopen it."))
        }
        val token = sdkToken ?: return Result.failure(
            IllegalStateException("Configure Bugless with a project SDK token before submitting.")
        )
        Result.success(ReportDiagnostics(token, logs.toList(), networkLogs.toList(), userAttributes))
    }

    /**
     * Opens the report category selector from a foreground activity on the main thread.
     *
     * On Android API 26 and later, the SDK attempts to preview the app window before opening the sheet.
     * Secure windows and window-copy failures open without an automatic screenshot. The reporter can
     * review or remove a preview before sending. Use the overload with a null screenshot to opt out.
     */
    fun showReportDialog(activity: Activity) {
        if (ReportPresentation.active) return
        val openingGeneration = diagnosticsGeneration()
        ReportWindowCapture.capture(activity, openingGeneration) { captureId ->
            launchReport(activity, openingGeneration, screenshot = null, captureId = captureId)
        }
    }

    /**
     * Opens the report category selector with an explicitly supplied screenshot.
     *
     * @param activity Foreground host activity. Call on the main thread.
     * @param screenshot Readable content URI, or null to open without automatic capture. The screenshot
     * is uploaded only if the reporter sends the form with the image still attached.
     */
    fun showReportDialog(activity: Activity, screenshot: Uri?) {
        launchReport(activity, diagnosticsGeneration(), screenshot, captureId = null)
    }

    internal fun showAutomaticReport(
        activity: Activity,
        generation: String,
        trigger: ReportTrigger,
        isCurrent: () -> Boolean
    ) {
        if (trigger == ReportTrigger.SCREENSHOT) {
            if (isCurrent()) launchReport(activity, generation, screenshot = null, captureId = null)
        } else {
            ReportWindowCapture.capture(activity, generation) { captureId ->
                if (isCurrent()) launchReport(activity, generation, screenshot = null, captureId = captureId)
            }
        }
    }

    private fun launchReport(activity: Activity, generation: String, screenshot: Uri?, captureId: String?) {
        if (activity.isFinishing || activity.isDestroyed || diagnosticsGeneration() != generation) return
        val presentationId = ReportPresentation.reserve() ?: return
        try {
            activity.startActivity(
                Intent(activity, ReportActivity::class.java)
                    .setData(screenshot?.takeIf { it.scheme == "content" })
                    .putExtra(ReportActivity.OPENING_GENERATION, generation)
                    .putExtra(ReportActivity.CAPTURE_ID, captureId)
                    .putExtra(ReportActivity.PRESENTATION_ID, presentationId)
            )
        } catch (error: RuntimeException) {
            ReportPresentation.release(presentationId)
            throw error
        }
    }

    internal fun diagnosticsGeneration(): String = synchronized(lock) { generation }

    internal fun recordNetwork(entry: NetworkLogEntry, requestGeneration: String) = synchronized(lock) {
        if (requestGeneration == generation) {
            if (networkLogs.size == 100) networkLogs.removeFirst()
            networkLogs.addLast(entry.copy(url = redact(entry.url, sdkToken)))
        }
    }
}

private val credentialLabel = Regex(
    """(?i)(?:authorization|cookies?|password|passwd|passphrase|pwd|token|api[\s_.-]*key|project[\s_.-]*key|secret|bearer|credentials?|session[\s_.-]*id)"""
)
private val unsafeUrl = Regex("""(?i)\b(?:https?|wss?)://[^\s<>"']+""")
private val safeOrigin = Regex("""https?://(?:[a-zA-Z0-9.-]+|\[[a-fA-F0-9:]+\])(?::[0-9]+)?""")
private const val REDACTION = "[REDACTED]"

private fun containsCredential(value: String, token: String?): Boolean =
    credentialLabel.containsMatchIn(value) || (token != null && value.contains(token))

private fun redact(value: String, token: String?): String {
    // Redact whole credential-bearing messages, including multi-line headers or bodies.
    if (value.length > 2048) return "[OMITTED: diagnostic exceeds 2048 characters]"
    if (value == REDACTION || containsCredential(value, token)) return REDACTION
    return value.replace(unsafeUrl) { match ->
        // Network entries contain only a sanitized host and optional port.
        match.value.takeIf(safeOrigin::matches) ?: REDACTION
    }
}

private fun Bitmap.toPng(): ByteArray {
    if (isRecycled || width.toLong() * height > 16_000_000) {
        throw ReportSubmissionException("Choose a smaller screenshot.")
    }
    val bytes = ByteArrayOutputStream()
    val output = object : OutputStream() {
        override fun write(value: Int) {
            checkSize(1)
            bytes.write(value)
        }

        override fun write(buffer: ByteArray, offset: Int, length: Int) {
            checkSize(length)
            bytes.write(buffer, offset, length)
        }

        private fun checkSize(length: Int) {
            if (length > MAX_SCREENSHOT_BYTES - bytes.size()) {
                throw ReportSubmissionException("Screenshot exceeds 10 MB. Choose a smaller image.")
            }
        }
    }
    val encoded = try {
        compress(Bitmap.CompressFormat.PNG, 100, output)
    } catch (error: IllegalStateException) {
        throw ReportSubmissionException("The screenshot could not be encoded. Choose another image.")
    }
    if (!encoded) throw ReportSubmissionException("The screenshot could not be encoded. Choose another image.")
    return bytes.toByteArray()
}
