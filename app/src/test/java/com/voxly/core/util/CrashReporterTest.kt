package com.voxly.core.util

import android.content.Context
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Unit tests for the crash-report state machine in [CrashReporter].
 *
 * These cover the hard rules documented in AGENTS.md: the pending marker must
 * survive process death (`commit()` before kill), the crash page is ONE-SHOT
 * (acknowledge anchors lastAckTs past the causing exit, `isAlreadyShown` guards
 * re-launch), and the `crash_page_attempts` counter caps a boot-loop across
 * process recreations.
 *
 * JVM notes: `Build.VERSION.SDK_INT` is 0 in unit tests, so `checkPreviousExit`
 * restores the persistent pending marker and early-returns before touching
 * ActivityManager — which is exactly the restore path we want to exercise.
 */
class CrashReporterTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context
    private lateinit var prefs: InMemorySharedPreferences

    @Before
    fun setUp() {
        prefs = InMemorySharedPreferences()
        context = mockk<Context>(relaxed = true)
        every { context.getSharedPreferences(any(), any()) } returns prefs
        every { context.filesDir } returns tempFolder.root
        // Reset process-local state between tests (object singleton).
        CrashReporter.consumePendingReport()
    }

    private fun crashFile(): File =
        tempFolder.newFile("crash_test_${System.nanoTime()}.log")

    /** Records a pending report with a controlled timestamp via file mtime. */
    private fun recordPending(file: File, type: CrashReportType, timestamp: Long) {
        file.setLastModified(timestamp)
        CrashReporter.recordPending(context, file, type)
    }

    // ===================== pending marker =====================

    @Test
    fun `recordPending persists marker and serves it via consumePendingReport`() {
        val file = crashFile()
        val ts = 123456789L
        recordPending(file, CrashReportType.JAVA_CRASH, ts)

        val pending = CrashReporter.consumePendingReport()
        assertNotNull(pending)
        assertEquals(file, pending!!.file)
        assertEquals(CrashReportType.JAVA_CRASH, pending.type)
        assertEquals(ts, pending.timestamp)
        // Marker consumed — second consume returns null.
        assertNull(CrashReporter.consumePendingReport())
    }

    @Test
    fun `checkPreviousExit restores persistent pending marker after process death`() {
        val file = crashFile()
        recordPending(file, CrashReportType.ANR, 999L)
        // Simulate process death: process-local slot is gone, only prefs remain.
        CrashReporter.consumePendingReport()

        CrashReporter.checkPreviousExit(context)

        val restored = CrashReporter.consumePendingReport()
        assertNotNull("pending marker must be restored from disk", restored)
        assertEquals(file, restored!!.file)
        assertEquals(CrashReportType.ANR, restored.type)
    }

    @Test
    fun `checkPreviousExit clears stale marker when report file is gone`() {
        val file = crashFile()
        CrashReporter.recordPending(context, file, CrashReportType.JAVA_CRASH)
        CrashReporter.consumePendingReport()
        file.delete()

        CrashReporter.checkPreviousExit(context)

        assertNull("missing report file must not restore a pending marker", CrashReporter.consumePendingReport())
    }

    // ===================== one-shot acknowledgement =====================

    @Test
    fun `acknowledgeReport clears pending and anchors lastAckTs past the exit`() {
        val file = crashFile()
        val ts = 5000L
        recordPending(file, CrashReportType.NATIVE_CRASH, ts)
        CrashReporter.consumePendingReport()

        CrashReporter.acknowledgeReport(context, ts)

        // Pending marker cleared from prefs.
        assertFalse(prefs.contains("pending_report_path"))
        assertFalse(prefs.contains("pending_report_type"))
        // lastAckTs anchored past the exit so the system-exit check can't re-surface it.
        assertTrue(prefs.getLong("last_ack_ts", 0L) >= ts)
        // One-shot: a re-launched page for this report must be recognized as already shown.
        assertTrue(CrashReporter.isAlreadyShown(context, ts))
    }

    @Test
    fun `isAlreadyShown is false while a report is still pending`() {
        val file = crashFile()
        recordPending(file, CrashReportType.JAVA_CRASH, 100L)

        // processPending != null → not "already shown" → the page must show.
        assertFalse(CrashReporter.isAlreadyShown(context, 100L))
    }

    @Test
    fun `isAlreadyShown is false for an unacknowledged exit`() {
        // No pending marker, lastAckTs is 0 → the exit was never surfaced.
        assertFalse(CrashReporter.isAlreadyShown(context, 100L))
    }

    @Test
    fun `isAlreadyShown true only when acked and no newer pending exists`() {
        val file = crashFile()
        recordPending(file, CrashReportType.JAVA_CRASH, 200L)
        CrashReporter.consumePendingReport()
        CrashReporter.acknowledgeReport(context, 200L)

        assertTrue(CrashReporter.isAlreadyShown(context, 200L))
        // A NEWER event (ts 300) is not covered by the ack anchor — must show.
        recordPending(crashFile(), CrashReportType.JAVA_CRASH, 300L)
        assertFalse(CrashReporter.isAlreadyShown(context, 300L))
    }

    // ===================== boot-loop guard =====================

    @Test
    fun `shouldLaunchCrashPage caps at two attempts then gives up`() {
        assertTrue(CrashReporter.shouldLaunchCrashPage(context))
        assertTrue(CrashReporter.shouldLaunchCrashPage(context))
        assertFalse("third consecutive launch attempt must be refused", CrashReporter.shouldLaunchCrashPage(context))
        // Counter is reset after refusing, so the next cycle can start fresh.
        assertTrue(CrashReporter.shouldLaunchCrashPage(context))
    }

    @Test
    fun `acknowledgeReport resets the crash page attempt counter`() {
        val file = crashFile()
        recordPending(file, CrashReportType.JAVA_CRASH, 1L)
        CrashReporter.consumePendingReport()

        assertTrue(CrashReporter.shouldLaunchCrashPage(context))
        CrashReporter.acknowledgeReport(context, 1L)
        // Counter reset to 0 by acknowledgement → still allowed next time.
        assertTrue(CrashReporter.shouldLaunchCrashPage(context))
    }

    // ===================== report file creation =====================

    @Test
    fun `saveJavaCrashReport writes crash file with stack trace`() {
        val throwable = RuntimeException("boom")
        val file = CrashReporter.saveJavaCrashReport(context, throwable, Thread.currentThread())

        assertNotNull(file)
        assertTrue(file!!.name.startsWith("crash_"))
        assertTrue(file.name.endsWith(".log"))
        val content = file.readText()
        assertTrue(content.contains("RuntimeException"))
        assertTrue(content.contains("Stack Trace:"))
    }

    @Test
    fun `saveStallReport writes anr file with honest stall info`() {
        val file = CrashReporter.saveStallReport(context, 5000L, true, "Settings", "proc=100ms")

        assertNotNull(file)
        assertTrue(file!!.name.startsWith("anr_"))
        assertTrue(file.name.endsWith(".log"))
        val content = file.readText()
        // Honest label: detected in-app, system not confirmed → no thread dump that
        // would show a recovered idle main thread.
        assertTrue(content.contains("FreezeSentinel (system not confirmed)"))
        assertTrue(content.contains("Route: Settings"))
        assertTrue(content.contains("proc=100ms"))
    }

    @Test
    fun `saveSystemExitReport writes crash file for native crash`() {
        val exit = mockk<android.app.ApplicationExitInfo>(relaxed = true)
        every { exit.reason } returns android.app.ApplicationExitInfo.REASON_CRASH_NATIVE
        every { exit.description } returns "native crash"

        val file = CrashReporter.saveSystemExitReport(context, exit)

        assertNotNull(file)
        assertTrue(file!!.name.startsWith("crash_"))
        assertTrue(file.readText().contains("native crash"))
    }

    // ===================== log timeline windowing =====================

    @Test
    fun `windowLogLines keeps only lines around the event timestamp`() {
        val base = 1_700_000_000_000L
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", java.util.Locale.US)
        val line = { offsetMs: Long ->
            "[${fmt.format(java.util.Date(base + offsetMs))}] [INFO] [Voxly       ] event $offsetMs"
        }
        val text = buildString {
            appendLine(line(-60_000)) // 60s before — outside window
            appendLine(line(-10_000)) // inside
            appendLine(line(-5_000))
            appendLine(line(0))      // the event itself
            appendLine(line(60_000)) // 60s after — outside window
        }

        val windowed = CrashReporter.windowLogLines(text, base)

        // 30s before .. 5s after → exactly the three middle lines.
        assertEquals(listOf(line(-10_000), line(-5_000), line(0)), windowed)
    }
}
