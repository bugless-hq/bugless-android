package com.zerobugs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class ReportGenerationTest {
    @Test
    fun rejectsDraftFromPreviousProjectOrProcessBeforeSubmitting() {
        BugReporter.init("synthetic-generation-a")
        val openingGeneration = BugReporter.diagnosticsGeneration()
        BugReporter.init("synthetic-generation-a")
        assertEquals(openingGeneration, BugReporter.diagnosticsGeneration())
        assertTrue(BugReporter.reportDiagnostics(openingGeneration).isSuccess)

        BugReporter.init("synthetic-generation-b")
        for (staleGeneration in listOf(openingGeneration, UUID.randomUUID().toString())) {
            val failure = BugReporter.reportDiagnostics(staleGeneration).exceptionOrNull()
            assertTrue(failure is ReportSubmissionException)
            assertEquals("The feedback project changed. Close this form and reopen it.", failure?.message)
        }
        assertTrue(BugReporter.reportDiagnostics(BugReporter.diagnosticsGeneration()).isSuccess)
    }
}
