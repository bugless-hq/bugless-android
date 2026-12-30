package com.bugless

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONException
import org.json.JSONTokener
import java.util.UUID
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal const val MAX_REPORT_DESCRIPTION_LENGTH = 2500
internal const val MAX_SCREENSHOT_BYTES = 10 * 1024 * 1024

internal data class ReportFields(
    val description: String,
    val email: String?,
    val type: ReportType = ReportType.BUG
) {
    companion object {
        private val emailPattern = Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}""")

        fun isValidEmail(email: String?): Boolean {
            val value = email?.trim().orEmpty()
            return value.isEmpty() || (value.length <= 191 && emailPattern.matches(value))
        }

        fun prepare(
            title: String,
            description: String,
            email: String?,
            type: ReportType = ReportType.BUG
        ): ReportFields {
            val body = description.trim()
            val heading = title.trim()
            val reporterEmail = email?.trim()?.takeIf { it.isNotEmpty() }
            val combined = if (heading.isEmpty()) body else "$heading\n\n$body"
            if (body.isEmpty()) throw ReportSubmissionException("Enter a description before submitting.")
            if (combined.length > MAX_REPORT_DESCRIPTION_LENGTH) {
                throw ReportSubmissionException("Shorten the title and description to 2,500 characters combined.")
            }
            if (!isValidEmail(reporterEmail)) {
                throw ReportSubmissionException("Enter a valid email address or leave it blank.")
            }
            return ReportFields(combined, reporterEmail, type)
        }
    }
}

internal data class ReportDiagnostics(
    val sdkToken: String,
    val logs: List<LogEntry>,
    val networkLogs: List<NetworkLogEntry>,
    val userAttributes: UserAttributes
)

// Owned by a single open sheet. A retry keeps the original boundary, logs and screenshot.
internal class ReportDraft(private val now: () -> Long = System::nanoTime) {
    private var started = 0L
    private var fields: ReportFields? = null
    private var image: ByteArray? = null
    private var pending: Request? = null

    fun request(report: ReportFields, diagnostics: ReportDiagnostics, screenshot: ByteArray?): Request {
        pending?.let {
            if (report == fields && image.contentEquals(screenshot) &&
                it.header("X-ZeroBugs-Project-Key") == diagnostics.sdkToken) {
                if (now() - started >= TimeUnit.DAYS.toNanos(7)) {
                    throw ReportSubmissionException(
                        "The retry window closed. Check for the original report before starting another."
                    )
                }
                return it
            }
        }
        val snapshot = screenshot?.copyOf()
        val request = ReportTransport.makeRequest(report, diagnostics, snapshot)
        started = now()
        pending = request
        image = snapshot
        fields = report
        return request
    }

    fun clear() {
        pending = null
        fields = null
        image = null
    }
}

internal object ReportTransport {
    private const val ENDPOINT = "https://zerobugs-api-production.up.railway.app/api/reports"

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .callTimeout(45, TimeUnit.SECONDS)
        .followRedirects(false)
        .retryOnConnectionFailure(false)
        .build()

    suspend fun submit(
        report: ReportFields,
        diagnostics: ReportDiagnostics,
        screenshot: ByteArray?,
        calls: Call.Factory = client,
        draft: ReportDraft = ReportDraft()
    ) {
        val call = calls.newCall(draft.request(report, diagnostics, screenshot))
        suspendCancellableCoroutine<Unit> { continuation ->
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    continuation.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    val outcome = runCatching {
                        response.use {
                            if (!it.isSuccessful) throw it.submissionFailure()
                            if (it.code != 201 || !it.hasReceipt()) throw ReportSubmissionException(
                                "Bugless could not confirm delivery. Retry this report.", it.code
                            )
                        }
                    }
                    continuation.resumeWith(outcome)
                }
            })
        }
        draft.clear()
    }

    private fun Response.hasReceipt(): Boolean {
        val limit = 16_384L
        val receipt = peekBody(limit + 1)
        if (receipt.contentLength() > limit) return false
        return try {
            val json = JSONTokener(receipt.string())
            val obj = json.nextValue() as? JSONObject ?: return false
            val id = obj.opt("reportId") as? String ?: return false
            val number = id.toLongOrNull() ?: return false
            number > 0 && number.toString() == id && json.nextClean() == '\u0000'
        } catch (_: JSONException) {
            false
        }
    }

    internal fun makeRequest(report: ReportFields, diagnostics: ReportDiagnostics, screenshot: ByteArray?): Request {
        val form = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("description", report.description)
            .addFormDataPart("report_type", report.type.wireValue)
            .addFormDataPart("platform", "android")
        report.email?.let { form.addFormDataPart("user_email", it) }
        if (diagnostics.userAttributes.isNotEmpty()) {
            form.addFormDataPart("user_attributes", JSONObject(diagnostics.userAttributes).toString())
        }
        if (diagnostics.logs.isNotEmpty() || diagnostics.networkLogs.isNotEmpty()) {
            form.addFormDataPart("logs", diagnostics.encodeLogs())
        }
        if (screenshot != null) {
            if (screenshot.size > MAX_SCREENSHOT_BYTES) {
                throw ReportSubmissionException("Screenshot exceeds 10 MB. Choose a smaller image.")
            }
            form.addFormDataPart("screenshots", "screenshot.png", screenshot.toRequestBody("image/png".toMediaType()))
        }
        return Request.Builder()
            .url(ENDPOINT)
            .header("X-ZeroBugs-Project-Key", diagnostics.sdkToken)
            .header("Idempotency-Key", UUID.randomUUID().toString())
            .post(form.build())
            .build()
    }

    private fun ReportDiagnostics.encodeLogs(): String {
        val dateFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
            .apply { timeZone = TimeZone.getTimeZone("UTC") }
        val entries = logs.map { log ->
            log.timestamp to JSONObject()
                .put("ty", "regular")
                .put("ts", dateFormat.format(Date(log.timestamp)))
                .put("msg", log.message)
                .put("lvl", log.level.name.lowercase(Locale.ROOT))
        } + networkLogs.map { log ->
            log.timestamp to JSONObject()
                .put("ty", "network")
                .put("ts", dateFormat.format(Date(log.timestamp)))
                .put("url", log.url)
                .put("mtd", log.method)
                .put("res", log.responseStatus)
                .put("dur", log.durationMs)
                .put("err", log.error)
        }
        return JSONArray(entries.sortedBy { it.first }.map { it.second }).toString()
    }

    private fun Response.submissionFailure(): ReportSubmissionException {
        // The server's free-text message and request context can contain reporter data.
        val serverCode = runCatching { JSONObject(peekBody(4096).string()).optString("code") }.getOrNull()
        val recognizedCode = serverCode?.takeIf { it in errorMessages }
        val message = errorMessages[recognizedCode] ?: when (code) {
            400 -> "0bugs rejected the report. Check the description and email, then retry."
            401, 403 -> "0bugs rejected the project SDK token. Check the SDK configuration."
            413 -> "The report is too large. Choose a smaller screenshot."
            415 -> "The screenshot format was rejected. Choose another image."
            429 -> "0bugs is limiting submissions. Wait before retrying."
            in 500..599 -> "0bugs is temporarily unavailable. Try again later."
            else -> "0bugs could not submit the report (HTTP $code)."
        }
        return ReportSubmissionException(message, code, recognizedCode)
    }

    private val errorMessages = mapOf(
        "invalid_request" to "0bugs rejected the report. Check the description and email, then retry.",
        "project_key_invalid" to "The project SDK token is invalid or revoked. Check the SDK configuration.",
        "tenant_suspended" to "This 0bugs organization cannot receive reports. Contact its administrator.",
        "payload_too_large" to "The report is too large. Choose a smaller screenshot.",
        "unsupported_file_type" to "The screenshot format was rejected. Choose another image.",
        "rate_limited" to "Too many reports were submitted. Wait before retrying.",
        "report_quota_exceeded" to "This 0bugs organization has reached its report quota. Contact its administrator.",
        "storage_quota_exceeded" to "This 0bugs organization has reached its storage quota. Contact its administrator.",
        "internal_error" to "0bugs is temporarily unavailable. Try again later."
    )
}
