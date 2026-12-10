package com.voxly.core.util

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Debug
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import timber.log.Timber
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/**
 * Main-thread freeze ("卡死") sentinel — V5 of the freeze watchdog.
 *
 * Unlike the old heartbeat watchdog (a daemon thread polling a `lastHeartbeat`
 * timestamp), this is a **self-rescheduling message on the very looper it monitors**:
 *
 *     postDelayed(interval) → run → postDelayed(interval) → run → …
 *
 * A message that runs on time proves the main looper is processing events — the
 * definition of "卡死" (the app stops responding to the SYSTEM; a static screen that
 * still processes events is NOT frozen). When a tick runs LATE by `stallMs`, the main
 * looper was stalled for at least that long: mechanism == definition, no translation
 * layer, no polling thread, no discretization error (the delay is measured exactly).
 *
 * Zero steady-state cost: no threads, no timers. The only cost is one ~empty message
 * on the main looper every [intervalMillis].
 *
 * Detection is honest by construction: the tick runs post-recovery, so a thread dump
 * would show an idle main thread (the old watchdog's "blocked 9.9s / main idle"
 * contradiction). We therefore never dump stacks; the authoritative stuck-state comes
 * from the system ANR trace ([CrashReporter.checkPreviousExit] + ApplicationExitInfo),
 * and the report is labeled "system not confirmed" when only we saw the stall.
 */
class FreezeSentinel(
    private val appContext: Context,
    private val intervalMillis: Long = 2500L,
    private val hardThresholdMillis: Long = 5000L,
    private val reportThresholdMillis: Long = 10_000L
) {

    /** Stall levels: SOFT = recorded to history only, HARD = also flagged, HARD_REPORT = pending page. */
    enum class StallLevel { SOFT, HARD, HARD_REPORT }

    /**
     * Stalls shorter than this are scheduling jitter, not user-facing freezes.
     * Must stay well below [intervalMillis] (normal tick gaps == intervalMillis).
     */
    private val minStallMillis = 500L

    /** Skip the cold-start window (splash, first scan) — first ticks are naturally late. */
    private val startGraceMillis = 10_000L

    private val handler = Handler(Looper.getMainLooper())
    private val powerManager = appContext.getSystemService(Context.POWER_SERVICE) as PowerManager
    private val processStart = SystemClock.uptimeMillis()
    /** CPU baseline at sentinel start, so stall-time samples report the stall-window delta. */
    private val startProcTicks = ProcessStat.readSelfStat().utimeStimeTicks

    /** Uptime of the last executed tick (on main thread; last write happens in the tick). */
    @Volatile
    private var lastExecUptime = processStart
    private var started = false

    private val tick = object : Runnable {
        override fun run() {
            val now = SystemClock.uptimeMillis()
            val gap = now - lastExecUptime
            lastExecUptime = now
            // A stall that ended before the grace window is startup work, not a freeze.
            if (now - processStart > startGraceMillis) {
                val stallMs = gap - intervalMillis
                if (stallMs >= minStallMillis) onStallDetected(stallMs)
            }
            handler.postDelayed(this, intervalMillis)
        }
    }

    @Synchronized
    fun start() {
        if (started) return
        started = true
        handler.postDelayed(tick, intervalMillis)
        Timber.i("FreezeSentinel started (interval=${intervalMillis}ms hard=${hardThresholdMillis}ms report=${reportThresholdMillis}ms)")
    }

    private fun onStallDetected(stallMs: Long) {
        try {
            if (!LogManager.isCrashReportingEnabled) return
            val foreground = ForegroundTracker.isForeground && powerManager.isInteractive
            val route = LogManager.currentRoute
            val cpu = if (stallMs >= hardThresholdMillis) ProcessStat.sample(startProcTicks) else null
            val level = classify(stallMs, foreground)
            val stallStartWall = System.currentTimeMillis() - stallMs

            LogManager.markStall(level.name, stallMs, foreground, route, cpu?.toString())
            CrashReporter.recordFreezeHistory(appContext, level, stallMs, foreground, route, cpu?.toString())

            if (level == StallLevel.HARD_REPORT) {
                // In-app evidence only — the system has not confirmed an ANR (yet).
                val file = CrashReporter.saveStallReport(
                    context = appContext,
                    stallMs = stallMs,
                    foreground = foreground,
                    route = route,
                    cpu = cpu?.toString()
                )
                if (file != null) {
                    CrashReporter.recordPending(appContext, file, CrashReportType.ANR, stallStartWall)
                }
            }
        } catch (t: Throwable) {
            Timber.e(t, "FreezeSentinel failed to record stall")
        }
    }

    /** Pure classification so it can be unit-tested on the JVM. */
    fun classify(stallMs: Long, foreground: Boolean): StallLevel =
        classify(stallMs, foreground, hardThresholdMillis, reportThresholdMillis)

    companion object {
        /** Pure classification (static thresholds — unit-testable without a Context). */
        fun classify(
            stallMs: Long,
            foreground: Boolean,
            hardThresholdMillis: Long,
            reportThresholdMillis: Long
        ): StallLevel = when {
            stallMs >= reportThresholdMillis && foreground -> StallLevel.HARD_REPORT
            stallMs >= hardThresholdMillis -> StallLevel.HARD
            else -> StallLevel.SOFT
        }
    }

    // ===================== process / CPU sampling (lazy: only on a real stall) =====================

    /** Process CPU + system load + RSS snapshot, formatted for the report/history line. */
    class ProcessStat private constructor(
        val procCpuMillis: Long,
        val mainThreadCpuMillis: Long,
        val loadAvg: String,
        val rssKb: Long
    ) {
        override fun toString(): String =
            "proc=${procCpuMillis}ms main=${mainThreadCpuMillis}ms load=${loadAvg} rss=${rssKb}KB"

        companion object {
            /** Sample process/main-thread CPU since [startTicks] (the sentinel-start baseline). */
            fun sample(startTicks: Long): ProcessStat {
                val proc = (readSelfStat().utimeStimeTicks - startTicks).coerceAtLeast(0L)
                // Called on the main thread (from the sentinel tick) → main-thread CPU.
                val mainThread = Debug.threadCpuTimeNanos() / 1_000_000
                return ProcessStat(
                    procCpuMillis = proc,
                    mainThreadCpuMillis = mainThread,
                    loadAvg = readLoadAvg() ?: "unknown",
                    rssKb = readRssKb() ?: -1
                )
            }

            /**
             * /proc/self/stat → utime+stime in ms. Ticks are in CLK_TCK (100/s) so ×10.
             * comm is wrapped in parens and may contain spaces — skip past the last ')'.
             */
            fun readSelfStat(): SelfStat = try {
                SelfStat(utimeStimeTicks = parseSelfStat(File("/proc/self/stat").readText()))
            } catch (e: Exception) {
                SelfStat(utimeStimeTicks = 0L)
            }

            /** Pure parser of the /proc/self/stat text (unit-testable on the JVM). */
            fun parseSelfStat(raw: String): Long {
                val afterComm = raw.substringAfterLast(')').trim().split(' ')
                // Fields after comm: state(3)…utime(14) stime(15) — utime/stime at indices 11/12.
                val utime = afterComm.getOrNull(11)?.toLongOrNull() ?: 0L
                val stime = afterComm.getOrNull(12)?.toLongOrNull() ?: 0L
                return (utime + stime) * 10
            }

            private fun readLoadAvg(): String? = try {
                val parts = File("/proc/loadavg").readText().trim().split(' ')
                parts.take(3).joinToString(" ")
            } catch (e: Exception) {
                null
            }

            private fun readRssKb(): Long? = try {
                // VmRSS in /proc/self/status — kB.
                File("/proc/self/status").readLines()
                    .firstOrNull { it.startsWith("VmRSS:") }
                    ?.split(' ', '\t')?.getOrNull(1)?.toLongOrNull()
            } catch (e: Exception) {
                null
            }
        }

        data class SelfStat(val utimeStimeTicks: Long)
    }
}

/**
 * Tracks whether any activity of this app is visible (foreground). Stall classification
 * uses it so background stalls (often deliberate: doze, OEM freezer) are recorded but
 * never treated as user-facing freezes.
 */
object ForegroundTracker {

    @Volatile
    var isForeground: Boolean = false
        private set

    private val startedCount = AtomicInteger(0)

    fun register(application: Application) {
        application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                if (startedCount.incrementAndGet() == 1) isForeground = true
            }

            override fun onActivityStopped(activity: Activity) {
                if (startedCount.decrementAndGet() == 0) isForeground = false
            }

            // Remaining callbacks intentionally no-ops.
            override fun onActivityCreated(activity: Activity, savedInstanceState: android.os.Bundle?) {}
            override fun onActivityResumed(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: android.os.Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
    }
}
