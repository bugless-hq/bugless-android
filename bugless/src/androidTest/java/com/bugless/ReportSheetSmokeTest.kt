package com.bugless

import android.app.Activity
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.TextView
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReportSheetSmokeTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    @Test
    fun presentsCategoriesAndKeepsTheDraftAfterAcknowledgingFailure() {
        ActivityScenario.launch(SmokeHostActivity::class.java).use { host ->
            host.onActivity { BugReporter.showReportDialog(it, screenshot = null) }
            compose.onNodeWithText("Report an issue").assertIsDisplayed()
            compose.onNodeWithText("Suggest a feature").assertIsDisplayed()
            compose.onNodeWithText("Ask a question").performClick()
            val send = compose.onNodeWithText("Send")
            val email = compose.onNodeWithContentDescription("Email address")
            val description = compose.onNodeWithContentDescription("Description")
            compose.onNodeWithText("Ask your question here.").assertIsDisplayed()
            send.assertIsNotEnabled()
            description.performTextInput("Synthetic report")
            email.performTextInput("invalid-email")
            send.assertIsNotEnabled()
            email.performTextClearance()
            send.assertIsEnabled().performClick()
            compose.onNodeWithText("Couldn’t send the report").assertIsDisplayed()
            compose.onNodeWithText("Configure Bugless with a project SDK token before submitting.").assertIsDisplayed()
            compose.onNodeWithText("OK").performClick()
            compose.onNodeWithText("Synthetic report").assertIsDisplayed()
            compose.onNodeWithText("Add screenshot").performScrollTo().assertIsDisplayed()
            send.assertIsEnabled()
            compose.onNodeWithContentDescription("Close").performClick()
            compose.onNodeWithText("Send").assertDoesNotExist()
        }
    }

    @Test
    fun theDefaultEntryPointPreviewsTheHostWindow() {
        assumeTrue(Build.VERSION.SDK_INT >= 26)
        ActivityScenario.launch(SmokeHostActivity::class.java).use { host ->
            compose.waitUntil(timeoutMillis = 5_000) {
                var focused = false
                host.onActivity { focused = it.hasWindowFocus() }
                focused
            }
            host.onActivity { BugReporter.showReportDialog(it) }
            compose.onNodeWithText("Report an issue").performClick()
            compose.onNodeWithContentDescription("Screenshot preview").performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("Remove screenshot").performScrollTo().performClick()
            compose.onNodeWithContentDescription("Screenshot preview").assertDoesNotExist()
            compose.onNodeWithContentDescription("Close").performClick()
        }
    }

    @Test
    fun anExistingTriggerPreferenceSurvivesThePackageRename() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val legacy = context.getSharedPreferences("com.zerobugs.report_triggers", Context.MODE_PRIVATE)
        val key = ReportTrigger.SHAKE.name
        val previous = legacy.getBoolean(key, true).takeIf { legacy.contains(key) }
        try {
            legacy.edit().putBoolean(key, false).apply()
            val preference = TriggerPreference(context, ReportTrigger.SHAKE)
            assertFalse(preference.enabled)
            preference.setEnabled(true)
            assertTrue(legacy.getBoolean(key, false))
        } finally {
            val editor = legacy.edit()
            if (previous == null) editor.remove(key) else editor.putBoolean(key, previous)
            editor.apply()
        }
    }

    @Test
    fun aSecureHostWindowOpensWithoutAnAutomaticScreenshot() {
        ActivityScenario.launch(SmokeHostActivity::class.java).use { host ->
            host.onActivity {
                it.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                BugReporter.showReportDialog(it)
            }
            compose.onNodeWithText("Report an issue").performClick()
            compose.onNodeWithText("Add screenshot").performScrollTo().assertIsDisplayed()
            compose.onNodeWithContentDescription("Screenshot preview").assertDoesNotExist()
            compose.onNodeWithContentDescription("Close").performClick()
        }
    }
}

/** Plain host used to exercise the SDK entry point without Compose or AppCompat in the host. */
class SmokeHostActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(TextView(this).apply { text = "Synthetic host for the report sheet" })
    }
}
