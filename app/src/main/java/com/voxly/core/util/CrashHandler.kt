package com.voxly.core.util

import android.content.Context
import timber.log.Timber

/**
 * Global uncaught-exception handler.
 *
 * V5 flow: logs the fatal, saves a report (stack + all-thread dump + log timeline),
 * records the persistent pending marker (so the report page shows on next launch),
 * then **chains to the system default handler** — the system shows its own
 * "keeps stopping" dialog and kills the process. No in-process launch + kill dance:
 * the report is written synchronously before we return, so the marker and file are on
 * disk before the system kills; if anything fails, the default handler still runs and
 * the exit is recovered next launch via [CrashReporter.checkPreviousExit].
 *
 * Falls back to the default handler when the report cannot be saved, to avoid an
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
                if (reportFile != null) {
                    CrashReporter.recordPending(appContext, reportFile, CrashReportType.JAVA_CRASH)
                }
            }
        } catch (t: Throwable) {
            Timber.e(t, "Crash handler failed")
        }
        // Let the system show the dialog and kill the process (REASON_CRASH is then
        // converted by checkPreviousExit if the pending marker was lost).
        defaultHandler?.uncaughtException(thread, throwable)
    }
}
