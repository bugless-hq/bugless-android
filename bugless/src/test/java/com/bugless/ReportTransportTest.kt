package com.bugless

import kotlinx.coroutines.runBlocking
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.ByteString.Companion.toByteString
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.util.Base64
import java.util.concurrent.TimeUnit

class ReportTransportTest {
    @get:Rule val server = MockWebServer()
    private val client = OkHttpClient()
    private val local = Call.Factory { request ->
        assertEquals("https", request.url.scheme)
        assertEquals("/api/reports", request.url.encodedPath)
        client.newCall(request.newBuilder().url(server.url(request.url.encodedPath)).build())
    }
    private val diagnostics = ReportDiagnostics(
        "synthetic-project-key",
        listOf(LogEntry("Screen opened", LogLevel.INFO, 0)),
        listOf(NetworkLogEntry("GET", "https://example.test", null, null, 200, null, null, 9, null, 1)),
        mapOf("user_handle" to "example_user")
    )

    @Test
    fun anonymousReportUsesProjectKeyAndMultipartEvenWithoutScreenshot() {
        server.enqueue(MockResponse().setResponseCode(201).setBody("""{"reportId":"1"}"""))
        runBlocking {
            ReportTransport.submit(ReportFields.prepare(" Example ", " Steps ", " "), diagnostics, null, local)
        }
        val request = checkNotNull(server.takeRequest(1, TimeUnit.SECONDS))
        assertEquals("POST", request.method)
        assertEquals("/api/reports", request.path)
        assertEquals(diagnostics.sdkToken, request.getHeader("X-ZeroBugs-Project-Key"))
        assertNull(request.getHeader("Authorization"))
        assertNull(request.getHeader("Cookie"))
        val contentType = request.getHeader("Content-Type").orEmpty()
        assertTrue(contentType.startsWith("multipart/form-data; boundary="))
        val boundary = contentType.substringAfter("boundary=")
        val fields = request.body.readUtf8().split("--$boundary")
            .filter { "name=\"" in it }
            .associate { part -> part.substringAfter("name=\"").substringBefore('"') to
                part.substringAfter("\r\n\r\n").removeSuffix("\r\n") }
        assertEquals(setOf("description", "report_type", "platform", "user_attributes", "logs"), fields.keys)
        assertEquals("Example\n\nSteps", fields["description"])
        assertEquals("android", fields["platform"])
        assertEquals("bug", fields["report_type"])
        assertEquals("""{"user_handle":"example_user"}""", fields["user_attributes"])
        val logs = JSONArray(fields.getValue("logs"))
        assertEquals("regular", logs.getJSONObject(0).getString("ty"))
        assertEquals("1970-01-01T00:00:00.000Z", logs.getJSONObject(0).getString("ts"))
        assertEquals("info", logs.getJSONObject(0).getString("lvl"))
        assertEquals("Screen opened", logs.getJSONObject(0).getString("msg"))
        assertEquals("network", logs.getJSONObject(1).getString("ty"))
        assertEquals(200, logs.getJSONObject(1).getInt("res"))
    }

    @Test
    fun addsTrimmedEmailAndPluralPngFileField() {
        server.enqueue(MockResponse().setResponseCode(201).setBody("""{"reportId":"1"}"""))
        val png = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAACklEQVR4nGMAAQAABQABDQottAAAAABJRU5ErkJggg=="
        )
        runBlocking {
            ReportTransport.submit(ReportFields.prepare("", "Steps", " a@example.test "), diagnostics, png, local)
        }
        val body = checkNotNull(server.takeRequest(1, TimeUnit.SECONDS)).body
        val wire = body.clone().readUtf8()
        val emailPart = wire.substringAfter("name=\"user_email\"").substringBefore("\r\n--")
        assertEquals("a@example.test", emailPart.substringAfter("\r\n\r\n"))
        assertTrue(wire.contains("name=\"screenshots\"; filename=\"screenshot.png\""))
        assertTrue(wire.contains("Content-Type: image/png"))
        assertTrue(body.indexOf(png.toByteString()) >= 0)
    }

    @Test
    fun mapsStableServerErrorsAndHandlesUnknownBodiesWithoutEchoingThem() {
        for ((status, code, messageFragment) in listOf(
            Triple(403, "project_key_invalid", "invalid or revoked"),
            Triple(403, "tenant_suspended", "cannot receive reports"),
            Triple(413, "payload_too_large", "too large"),
            Triple(429, "report_quota_exceeded", "report quota"),
            Triple(429, "rate_limited", "Wait before retrying"),
            Triple(500, "unknown_private_value", "temporarily unavailable")
        )) {
            server.enqueue(MockResponse().setResponseCode(status)
                .setBody("""{"code":"$code","error":"private response details"}"""))
            val error = assertThrows(ReportSubmissionException::class.java) {
                runBlocking { ReportTransport.submit(ReportFields.prepare("", "Steps", null), diagnostics, null, local) }
            }
            assertEquals(status, error.statusCode)
            assertEquals(code.takeUnless { it == "unknown_private_value" }, error.serverCode)
            assertTrue(error.message.orEmpty().contains(messageFragment))
            assertFalse(error.message.orEmpty().contains("private"))
        }
    }

    @Test
    fun sendsTheSelectedReportCategory() {
        for (type in ReportType.entries) {
            server.enqueue(MockResponse().setResponseCode(201).setBody("""{"reportId":"1"}"""))
            runBlocking {
                ReportTransport.submit(ReportFields.prepare("", "Steps", null, type), diagnostics, null, local)
            }
            val body = checkNotNull(server.takeRequest(1, TimeUnit.SECONDS)).body.readUtf8()
            val typePart = body.substringAfter("name=\"report_type\"").substringBefore("\r\n--")
            assertEquals(type.wireValue, typePart.substringAfter("\r\n\r\n"))
        }
    }

    @Test
    fun anExpiredRetryNeverSilentlyStartsAnotherReport() {
        var elapsed = 0L
        val draft = ReportDraft { elapsed }
        val fields = ReportFields("Steps", null)
        val first = draft.request(fields, diagnostics, null)
        elapsed = TimeUnit.DAYS.toNanos(7) - 1
        assertSame(first, draft.request(fields, diagnostics, null))
        elapsed++
        assertThrows(ReportSubmissionException::class.java) { draft.request(fields, diagnostics, null) }
        assertNotEquals(first.header("Idempotency-Key"),
            draft.request(fields.copy(description = "Edited"), diagnostics, null).header("Idempotency-Key"))
    }

    @Test
    fun successRequiresACanonicalProjectReportNumber() {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"reportId":"42"}"""))
        assertThrows(ReportSubmissionException::class.java) {
            runBlocking { ReportTransport.submit(ReportFields("Steps", null), diagnostics, null, local) }
        }
        for (invalid in listOf(
            "{}", "", "not json", "[]", """{"reportId":null}""", """{"reportId":1}""",
            """{"reportId":"0"}""", """{"reportId":"01"}""", """{"reportId":"-1"}""",
            """{"reportId":" 1"}""", """{"reportId":"+1"}""", """{"reportId":"1.0"}""",
            """{"reportId":"9223372036854775808"}""", """{"reportId":"1"} trailing""",
            """{"reportId":"private response details"}"""
        )) {
            server.enqueue(MockResponse().setResponseCode(201).setBody(invalid))
            val error = assertThrows(ReportSubmissionException::class.java) {
                runBlocking { ReportTransport.submit(ReportFields("Steps", null), diagnostics, null, local) }
            }
            assertEquals(201, error.statusCode)
            assertFalse(error.message.orEmpty().contains("private"))
        }
        server.enqueue(MockResponse().setResponseCode(201)
            .setBody("""{"reportId":"9223372036854775807","other":true}"""))
        runBlocking { ReportTransport.submit(ReportFields("Steps", null), diagnostics, null, local) }
    }

    @Test
    fun ambiguousResponsePreservesBytesAndKeyUntilReceipt() {
        val draft = ReportDraft()
        val fields = ReportFields("Steps", null)
        val image = byteArrayOf(1, 2, 3)
        server.enqueue(MockResponse().setResponseCode(201).setBody("{}"))
        assertThrows(ReportSubmissionException::class.java) {
            runBlocking { ReportTransport.submit(fields, diagnostics, image, local, draft) }
        }
        val original = server.takeRequest()
        val key = checkNotNull(original.getHeader("Idempotency-Key"))
        assertEquals(key, java.util.UUID.fromString(key).toString())
        server.enqueue(MockResponse().setResponseCode(201).setBody("""{"reportId":"42"}"""))
        runBlocking {
            ReportTransport.submit(fields, diagnostics.copy(logs = emptyList()), image.copyOf(), local, draft)
        }
        val retry = server.takeRequest()
        assertEquals(key, retry.getHeader("Idempotency-Key"))
        assertEquals(original.body.readByteString(), retry.body.readByteString())
        assertNotEquals(key, draft.request(fields, diagnostics, image).header("Idempotency-Key"))
    }

    @Test
    fun changesToContentOrProjectNeverReuseAnUpload() {
        val draft = ReportDraft()
        val fields = ReportFields("Steps", null)
        val image = byteArrayOf(1)
        val first = draft.request(fields, diagnostics, image)
        image[0] = 2
        val replacement = draft.request(fields, diagnostics, image)
        val edited = draft.request(fields.copy(email = "a@example.test"), diagnostics, image)
        val other = draft.request(fields.copy(email = "a@example.test"), diagnostics.copy(sdkToken = "other"), image)
        assertEquals(4, listOf(first, replacement, edited, other).map { it.header("Idempotency-Key") }.toSet().size)
    }

    @Test
    fun rejectsInvalidInputsBeforeTransport() {
        assertThrows(ReportSubmissionException::class.java) { ReportFields.prepare("Title", " ", null) }
        assertThrows(ReportSubmissionException::class.java) { ReportFields.prepare("Title", "x".repeat(2500), null) }
        assertThrows(ReportSubmissionException::class.java) { ReportFields.prepare("", "Steps", "invalid") }
        assertThrows(ReportSubmissionException::class.java) {
            runBlocking {
                ReportTransport.submit(
                    ReportFields.prepare("", "Steps", null), diagnostics, ByteArray(MAX_SCREENSHOT_BYTES + 1), local
                )
            }
        }
        assertEquals(0, server.requestCount)
    }
}
