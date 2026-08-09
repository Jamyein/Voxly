package com.voxly.core.util

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import timber.log.Timber
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Detects a frozen main thread ("卡死") independently of the system ANR dialog.
 *
 * A heartbeat runnable is posted to the main looper on a fixed interval; if the main
 * thread fails to execute it within [freezeTimeoutMillis], it is considered stuck.
 * On detection a full all-threads dump is written as an ANR report and a persistent
 * pending marker is recorded, so the next app launch surfaces the report page.
 *
 * Pure observer: it never kills the process. A hard freeze is still left to the
 * system ANR handling; a soft freeze (main thread recovers) simply records the event.
 */
class MainThreadWatchdog(
    private val appContext: Context,
    private val freezeTimeoutMillis: Long = 5000L,
    private val checkIntervalMillis: Long = 1000L
) {

    /** Skip the app-start window (cold start, splash, first scan) to avoid false positives. */
    private val startGraceMillis: Long = 10_000L

    private val handler = Handler(Looper.getMainLooper())
    @Volatile
    private var lastHeartbeat = SystemClock.uptimeMillis()
    private val beatRunnable = Runnable {
        lastHeartbeat = SystemClock.uptimeMillis()
        // A heartbeat after a reported freeze means the main thread recovered —
        // allow a future freeze to be detected again.
        if (reported.get()) reported.set(false)
    }
    private val reported = AtomicBoolean(false)
    private var thread: Thread? = null

    @Synchronized
    fun start() {
        if (thread?.isAlive == true) return
        reported.set(false)
        lastHeartbeat = SystemClock.uptimeMillis()
        handler.post(beatRunnable)
        thread = Thread(::watchLoop, "Voxly-FreezeWatchdog").apply {
            isDaemon = true
            start()
        }
        Timber.i("MainThreadWatchdog started (freezeTimeout=${freezeTimeoutMillis}ms)")
    }

    private fun watchLoop() {
        try {
            Thread.sleep(startGraceMillis)
        } catch (_: InterruptedException) {
            return
        }
        while (!Thread.currentThread().isInterrupted) {
            try {
                Thread.sleep(checkIntervalMillis)
            } catch (_: InterruptedException) {
                return
            }
            val blockedFor = SystemClock.uptimeMillis() - lastHeartbeat
            if (blockedFor >= freezeTimeoutMillis && reported.compareAndSet(false, true)) {
                onFreezeDetected(blockedFor)
            }
        }
    }

    private fun onFreezeDetected(blockedForMillis: Long) {
        try {
            if (!LogManager.isCrashReportingEnabled) return
            val reportFile = CrashReporter.saveAnrReport(appContext, blockedForMillis, captureThreadDumps())
            if (reportFile != null) {
                CrashReporter.recordPending(appContext, reportFile, CrashReportType.ANR)
                Timber.e("Main thread frozen for ${blockedForMillis}ms — ANR report saved")
            }
        } catch (t: Throwable) {
            Timber.e(t, "Failed to record ANR report")
        }
    }

    private fun captureThreadDumps(): String {
        val mainThread = Looper.getMainLooper().thread
        return buildString {
            val all = Thread.getAllStackTraces().toMutableMap()
            // Main thread first (the frozen one), the rest sorted by name.
            val mainStack = all.remove(mainThread)
            if (mainStack != null) {
                append(dumpThread(mainThread, mainStack))
            }
            all.toSortedMap(compareBy { it.name })
                .forEach { (thread, stack) ->
                    appendLine()
                    append(dumpThread(thread, stack))
                }
        }
    }

    private fun dumpThread(thread: Thread, stack: Array<StackTraceElement>): String = buildString {
        appendLine("Thread \"${thread.name}\" (${thread.state})")
        appendLine("    " + stack.joinToString("\n    "))
    }
}
