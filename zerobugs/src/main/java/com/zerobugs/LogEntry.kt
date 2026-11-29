package com.zerobugs

/**
 * A retained application diagnostic.
 *
 * @property message Diagnostic text after applying the SDK's redaction rules.
 * @property level Severity assigned by the app.
 * @property timestamp Capture time in milliseconds since the Unix epoch.
 */
data class LogEntry(
    val message: String,
    val level: LogLevel,
    val timestamp: Long = System.currentTimeMillis()
)

/** Severity of an app diagnostic. */
enum class LogLevel {
    /** Fine-grained trace information. */
    VERBOSE,
    /** Developer troubleshooting information. */
    DEBUG,
    /** A routine application event. */
    INFO,
    /** A recoverable problem. */
    WARNING,
    /** An application failure. */
    ERROR
}
