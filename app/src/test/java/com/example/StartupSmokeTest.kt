package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.core.diagnostics.CrashReporter
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class StartupSmokeTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @After
    fun tearDown() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        CrashReporter.clearLastCrash(ctx)
    }

    @Test
    fun `main activity launches and renders workbench memory strip without crashing`() {
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("experimental_workbench_root").assertIsDisplayed()
        composeRule.onNodeWithTag("memory_gauge_strip").assertIsDisplayed()
        composeRule.onNodeWithText("ByteLab").assertIsDisplayed()
        composeRule.onNodeWithTag("exp_command_palette_button").assertIsDisplayed()
        composeRule.onNodeWithTag("experimental_workbench_list")
            .performScrollToNode(hasTestTag("open_archive_button"))
        composeRule.onNodeWithTag("open_archive_button").assertIsDisplayed()
        composeRule.onNodeWithTag("exp_fab_import").assertIsDisplayed()
    }

    @Test
    fun `crash reporter persists reads and clears formatted stack traces`() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        CrashReporter.clearLastCrash(ctx)
        assertNull(CrashReporter.readLastCrash(ctx))

        val formatted = CrashReporter.formatReport(
            threadName = "main",
            throwable = IllegalStateException("Synthetic crash test"),
            appVersion = "1.0 (1)",
            deviceInfo = "TestDevice (API 36)",
            timestampMs = 0L
        )
        assertTrue(formatted.contains("IllegalStateException"))
        assertTrue(formatted.contains("Synthetic crash test"))
        assertTrue(formatted.contains("Thread  : main"))

        CrashReporter.saveReport(ctx, formatted)
        val loaded = CrashReporter.readLastCrash(ctx)
        assertNotNull(loaded)
        assertEquals(formatted.trim(), loaded)

        CrashReporter.clearLastCrash(ctx)
        assertNull(CrashReporter.readLastCrash(ctx))
    }
}
