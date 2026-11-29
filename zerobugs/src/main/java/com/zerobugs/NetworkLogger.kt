package com.zerobugs

import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Captures bounded OkHttp request metadata. Paths, query strings, headers, and bodies are excluded. */
class NetworkLogger : Interceptor {
    /** Records an elapsed time and status (or transport failure) while forwarding the original request. */
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val generation = BugReporter.diagnosticsGeneration()
        val start = System.nanoTime()
        var status: Int? = null
        var failure: String? = null
        try {
            return chain.proceed(request).also { status = it.code }
        } catch (error: IOException) {
            failure = "Network request failed"
            throw error
        } finally {
            val url = request.url.newBuilder()
                .username("")
                .password("")
                .encodedPath("/")
                .query(null)
                .fragment(null)
                .build()
                .toString()
                .removeSuffix("/")
            BugReporter.recordNetwork(
                NetworkLogEntry(
                    method = request.method.takeIf { it in HTTP_METHODS } ?: "OTHER",
                    url = url,
                    requestHeaders = null,
                    requestBody = null,
                    responseStatus = status,
                    responseHeaders = null,
                    responseBody = null,
                    durationMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start),
                    error = failure
                ),
                generation
            )
        }
    }

    private companion object {
        val HTTP_METHODS = setOf("GET", "HEAD", "POST", "PUT", "DELETE", "CONNECT", "OPTIONS", "TRACE", "PATCH")
    }
}
