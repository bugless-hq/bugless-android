package com.zerobugs

/**
 * A report validation or submission failure with a safe, actionable message.
 *
 * @property statusCode HTTP status when a response was received.
 * @property serverCode Recognized machine-readable ingestion error, when supplied by the server.
 */
class ReportSubmissionException internal constructor(
    message: String,
    val statusCode: Int? = null,
    val serverCode: String? = null
) : Exception(message)
