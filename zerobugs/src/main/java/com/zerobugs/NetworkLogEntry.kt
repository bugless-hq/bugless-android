package com.zerobugs

/**
 * A record of an HTTP request. Automatic capture fills in the method, origin, status, timing, and failure.
 *
 * @property method HTTP method.
 * @property url HTTP origin for entries captured by [NetworkLogger].
 * @property requestHeaders Request headers, omitted by automatic capture.
 * @property requestBody Request body, omitted by automatic capture.
 * @property responseStatus HTTP status if a response was received.
 * @property responseHeaders Response headers, omitted by automatic capture.
 * @property responseBody Response body, omitted by automatic capture.
 * @property durationMs Elapsed request time in milliseconds.
 * @property error Sanitized transport failure description, if applicable.
 * @property timestamp Capture time in milliseconds since the Unix epoch.
 */
data class NetworkLogEntry(
    val method: String,
    val url: String,
    val requestHeaders: Map<String, String>?,
    val requestBody: String?,
    val responseStatus: Int?,
    val responseHeaders: Map<String, String>?,
    val responseBody: String?,
    val durationMs: Long?,
    val error: String?,
    val timestamp: Long = System.currentTimeMillis()
)
