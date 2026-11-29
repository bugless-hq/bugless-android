package com.zerobugs

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test

class DiagnosticsTest {
    @Test
    fun captureKeepsOrdinaryContextAndRedactsCredentials() {
        BugReporter.init("synthetic-local-project")
        BugReporter.log("Login retry")
        BugReporter.log("Authorization: Bearer hidden-header\ncontinued secret")
        BugReporter.log("request https://example.test/login?q=hidden-query")
        BugReporter.log("config synthetic-local-project")
        BugReporter.log("Cookie: synthetic-cookie")
        BugReporter.log("{\"password\":\"synthetic-password\"}")
        BugReporter.log("X-ZeroBugs-Project-Key: synthetic-other-key")
        BugReporter.setUserAttributes(mapOf(
            "user_handle" to "example_user",
            "refresh_token" to "hidden-attribute",
            "screen" to "example"
        ))

        assertEquals(listOf("Login retry", "[REDACTED]", "request [REDACTED]") + List(4) { "[REDACTED]" },
            BugReporter.getLogs().takeLast(7).map { it.message })
        assertEquals(mapOf("user_handle" to "example_user", "screen" to "example"), BugReporter.getUserAttributes())
    }

    @Test
    fun capturesNetworkMetadataWithoutChangingRequestOrReadingResponse() {
        BugReporter.init("synthetic-network-project")
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(401)
                .setHeader("Set-Cookie", "hidden-response-cookie").setBody("hidden response body"))
            val request = Request.Builder()
                .url(server.url("/private/hidden-path?secret=hidden-query"))
                .header("Authorization", "Bearer hidden-header")
                .header("Cookie", "hidden-request-cookie")
                .header("X-ZeroBugs-Project-Key", "hidden-project-key")
                .post("hidden request body".toRequestBody())
                .build()
            val client = OkHttpClient.Builder().addInterceptor(NetworkLogger()).build()
            client.newCall(request).execute().use { response ->
                assertEquals("hidden response body", response.body!!.string())
            }
            assertEquals("hidden request body", server.takeRequest().body.readUtf8())
            val entry = BugReporter.getNetworkLogs().single()
            assertEquals(server.url("/").toString().removeSuffix("/"), entry.url)
            assertEquals("POST", entry.method)
            assertEquals(401, entry.responseStatus)
            assertNull(entry.requestHeaders)
            assertNull(entry.requestBody)
            assertNull(entry.responseHeaders)
            assertNull(entry.responseBody)
        }
    }

    @Test
    fun aCategoryDraftCannotSubmitAfterAProjectSwitch() {
        BugReporter.init("synthetic-draft-project-a")
        val openingGeneration = BugReporter.diagnosticsGeneration()
        BugReporter.init("synthetic-draft-project-b")
        val result = kotlinx.coroutines.runBlocking {
            BugReporter.uploadForGeneration(
                "", "Synthetic draft", null, null, openingGeneration, ReportType.QUESTION
            )
        }
        assertEquals(
            "The feedback project changed. Close this form and reopen it.",
            result.exceptionOrNull()?.message
        )
    }

    @Test
    fun keepsBoundedHistoryAndClearsPriorProjectContext() {
        BugReporter.init("synthetic-project-a")
        repeat(101) { BugReporter.log("event $it") }
        BugReporter.log("x".repeat(2049))
        BugReporter.setUserAttributes(mapOf("screen" to "home"))
        val generation = BugReporter.diagnosticsGeneration()
        val entry = NetworkLogEntry("GET", "https://example.test", null, null, 201, null, null, 0, null)
        repeat(101) { BugReporter.recordNetwork(entry.copy(timestamp = it.toLong()), generation) }
        assertEquals(100, BugReporter.getLogs().size)
        assertEquals("event 2", BugReporter.getLogs().first().message)
        assertEquals("[OMITTED: diagnostic exceeds 2048 characters]", BugReporter.getLogs().last().message)
        assertEquals(100, BugReporter.getNetworkLogs().size)
        assertEquals(1L, BugReporter.getNetworkLogs().first().timestamp)

        BugReporter.init("synthetic-project-b")
        BugReporter.recordNetwork(entry, generation)
        assertTrue(BugReporter.getLogs().isEmpty())
        assertTrue(BugReporter.getNetworkLogs().isEmpty())
        assertTrue(BugReporter.getUserAttributes().isEmpty())
    }
}
