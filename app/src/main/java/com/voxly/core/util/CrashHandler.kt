package com.voxly.core.util

import android.content.Context
import timber.log.Timber

/**
 * Global uncaught-exception handler.
 *
 * On a crash: logs to Timber, saves the report, records a persistent pending marker
 * (so the page also surfaces next launch if it cannot be shown now), launches the
 * crash page, then kills the process after a short delay — the main thread is dead,
 * so the crash page has to be recreated by the system in a fresh process.
 *
 * Falls back to the default handler (system "keeps stopping" dialog) when the report
 * cannot be saved or the page is already being shown (recursive crash), to avoid an
 * infinite crash-page loop.
 */
class CrashHandler(
    private val appContext: Context
) : Thread.UncaughtExceptionHandler {

    private val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()

    override fun uncaughtException(thread: Thread, throwable: Throwable) {
        Timber.wtf(
            throwable,
            "Uncaught exception thread=${thread.name} id=${thread.threadId()}"
        )
        try {
            if (LogManager.isCrashReportingEnabled) {
                val reportFile = CrashReporter.saveJavaCrashReport(appContext, throwable, thread)
                if (reportFile != null &&
                    CrashReporter.tryBeginShowingCrashPage() &&
                    CrashReporter.shouldLaunchCrashPage(appContext)
                ) {
                    CrashReporter.recordPending(appContext, reportFile, CrashReportType.JAVA_CRASH)
                    CrashReporter.launchCrashPage(appContext, reportFile, CrashReportType.JAVA_CRASH)
                    // Let the startActivity binder transaction land, then die so
                    // system_server recreates the crash page in a fresh process.
                    CrashReporter.killProcessAfterDelay()
                    return
                }
            }
        } catch (t: Throwable) {
            Timber.e(t, "Crash handler failed")
        }
        defaultHandler?.uncaughtException(thread, throwable)
    }
}
