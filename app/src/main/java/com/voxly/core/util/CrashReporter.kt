package com.voxly.core.util

import android.app.Activity
import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Build
import android.os.Looper
import android.os.Process
import com.voxly.presentation.screens.crash.CrashReportActivity
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Report category carried in the crash-page intent and stored in the pending marker.
 */
enum class CrashReportType(val storageKey: String) {
    JAVA_CRASH("crash"),
    ANR("anr"),
    NATIVE_CRASH("native_crash");

    companion object {
        fun fromKey(key: String?): CrashReportType? = entries.firstOrNull { it.storageKey == key }
    }
}

/**
 * A report that should be surfaced on the next app launch.
 */
data class PendingReport(
    val file: File,
    val type: CrashReportType,
    val timestamp: Long
)

/**
 * Owns crash / ANR report persistence and the "show the report page on next launch"
 * bookkeeping. Deliberately Hilt-free so it can run in the dying process (uncaught
 * exception handler) and during cold-start recovery.
 *
 * V5 flow (system-first):
 * - [CrashHandler] saves a Java crash report (stack + all-thread dump + log timeline),
 *   records a pending marker, then chains to the system default handler (which shows
 *   the system dialog and kills the process — no in-process kill dance).
 * - [FreezeSentinel] detects main-thread stalls via a self-rescheduling looper message.
 *   Recovered stalls go to the freeze-history file; long foreground stalls (≥10s) also
 *   record a pending report labeled "system not confirmed".
 * - [checkPreviousExit] runs at startup: scans the last N system exits (fixes the old
 *   "only the newest exit" blind spot), converts a system-confirmed ANR / native crash
 *   into a report with the official trace, and merges the official trace into an
 *   already-pending sentinel ANR report for the same event.
 */
object CrashReporter {

    private const val PREFS_NAME = "crash_reporter"
    private const val KEY_PENDING_PATH = "pending_report_path"
    private const val KEY_PENDING_TYPE = "pending_report_type"
    private const val KEY_PENDING_TS = "pending_report_ts"
    private const val KEY_LAST_ACK_TS = "last_ack_ts"
    private const val KEY_CRASH_PAGE_ATTEMPTS = "crash_page_attempts"

    /** Max consecutive crash-page launches before falling back to the system dialog. */
    private const val MAX_CRASH_PAGE_ATTEMPTS = 2

    /** How many historical exits to scan — the newest may be a benign kill (user swipe). */
    private const val MAX_EXITS_SCANNED = 5

    private const val ANR_PREFIX = "anr_"
    private const val CRASH_PREFIX = "crash_"
    private const val LOG_TAIL_LINES = 300
    private const val LOG_TAIL_READ_BYTES = 64L * 1024
    private const val MAX_SYSTEM_TRACE_BYTES = 256 * 1024

    /** Timeline window around an event: 30s before, 5s after. */
    private const val TIMELINE_BEFORE_MS = 30_000L
    private const val TIMELINE_AFTER_MS = 5_000L

    private const val FREEZE_HISTORY_FILE = "freeze_history.log"
    private const val FREEZE_HISTORY_MAX_BYTES = 512L * 1024

    private val fileNameFormat = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.getDefault())

    /** Process-local pending report consumed by the launcher activity on cold start. */
    @Volatile
    private var processPending: PendingReport? = null

    // ===================== report creation =====================

    /**
     * Shared write skeleton of the save*Report functions: resolves the crash dir, formats
     * the timestamped file name, builds content, writes it and returns the File — null on
     * any failure (best-effort). [aroundTimestamp] windows the appended log timeline.
     */
    private inline fun writeReportFile(
        context: Context,
        prefix: String,
        aroundTimestamp: Long?,
        tailLabel: String?,
        build: StringBuilder.() -> Unit
    ): File? = try {
        val file = File(resolveCrashDir(context), "$prefix${fileNameFormat.format(Date())}.log")
        val content = buildString {
            build()
            if (tailLabel != null) {
                appendReportTail(this, readLogTimeline(aroundTimestamp), tailLabel)
            }
        }
        file.writeText(content)
        file
    } catch (e: Exception) {
        null
    }

    /**
     * Writes the Java crash report: header, crashing-thread stack, all-thread dump (a
     * crash is often the victim of lock contention — the holder is another thread), and
     * the log timeline around the crash. Logs are flushed first so the tail is fresh.
     * Best-effort: returns null if the report could not be written.
     */
    fun saveJavaCrashReport(context: Context, throwable: Throwable, thread: Thread): File? {
        LogManager.flushLogsSynchronously()
        return writeReportFile(context, CRASH_PREFIX, System.currentTimeMillis(), "End of Crash Report") {
            append(LogManager.createCrashHeader(throwable))
            appendLine("Thread: ${thread.name}")
            appendLine()
            appendLine("Stack Trace:")
            appendLine(throwable.stackTraceToString())
            appendLine()
            appendLine("All Threads:")
            append(captureAllThreadDumps())
        }
    }

    /**
     * Writes a freeze-stall report captured by [FreezeSentinel]. Honest by construction:
     * the sentinel runs post-recovery, so there is NO thread dump (it would show an idle
     * main thread — the old watchdog's self-contradicting "blocked 9.9s / main idle"
     * reports). The authoritative stuck-state comes from the system trace merged later.
     */
    fun saveStallReport(
        context: Context,
        stallMs: Long,
        foreground: Boolean,
        route: String,
        cpu: String?
    ): File? {
        LogManager.flushLogsSynchronously()
        val stallStartWall = System.currentTimeMillis() - stallMs
        return writeReportFile(context, ANR_PREFIX, stallStartWall, "End of Stall Report") {
            append(LogManager.createStallHeader(stallMs, route, foreground, cpu))
        }
    }

    /**
     * Writes a report from a system-confirmed process exit (ANR / native crash)
     * surfaced by [ApplicationExitInfo], including its official trace and the app's
     * log timeline around the exit.
     */
    fun saveSystemExitReport(context: Context, exit: ApplicationExitInfo): File? {
        val prefix = if (exit.reason == ApplicationExitInfo.REASON_ANR) ANR_PREFIX else CRASH_PREFIX
        LogManager.flushLogsSynchronously()
        return writeReportFile(context, prefix, exit.timestamp, "End of Report") {
            append(LogManager.createSystemExitHeader(exit))
            val trace = try {
                exit.traceInputStream?.let { readBounded(it, MAX_SYSTEM_TRACE_BYTES) } ?: ""
            } catch (e: Exception) {
                ""
            }
            if (trace.isNotBlank()) {
                appendLine("System Trace:")
                appendLine("================================================================================")
                append(trace.trim())
                appendLine()
            } else {
                appendLine("(No system trace was captured for this exit.)")
            }
            appendLine()
        }
    }

    private fun appendReportTail(sb: StringBuilder, logTimeline: String, endLabel: String) {
        if (logTimeline.isNotBlank()) {
            sb.appendLine()
            sb.appendLine("================================================================================")
            sb.appendLine("Recent Log Entries")
            sb.appendLine("================================================================================")
            sb.append(logTimeline)
            sb.appendLine()
        }
        sb.appendLine()
        sb.appendLine("================================================================================")
        sb.appendLine(endLabel)
        sb.appendLine("================================================================================")
    }

    // ===================== pending / acknowledgement =====================

    /**
     * Runs at application startup: restores a pending report recorded by a previous run
     * and converts / merges a system-confirmed ANR or native crash.
     *
     * Scans the last [MAX_EXITS_SCANNED] exits (not just the newest): a benign latest
     * exit (user swipe = REASON_USER_REQUESTED, OEM kill = REASON_SIGNALED) used to hide
     * the real ANR behind it.
     */
    fun checkPreviousExit(context: Context) {
        restorePersistentPending(context)

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return

        val lastAckTs = prefs(context).getLong(KEY_LAST_ACK_TS, 0L)
        val exits = runCatching {
            am.getHistoricalProcessExitReasons(context.packageName, 0, MAX_EXITS_SCANNED)
        }.getOrElse { emptyList() }
        val exit = exits
            .filter { it.reason == ApplicationExitInfo.REASON_ANR ||
                it.reason == ApplicationExitInfo.REASON_CRASH ||
                it.reason == ApplicationExitInfo.REASON_CRASH_NATIVE }
            .maxByOrNull { it.timestamp }
            ?: return
        if (exit.timestamp <= lastAckTs) return

        val pendingPath = prefs(context).getString(KEY_PENDING_PATH, null)
        if (pendingPath != null) {
            val pendingFile = File(pendingPath)
            if (pendingFile.exists()) {
                // A pending ANR report already covers this event (sentinel stall, or a
                // previous conversion): merge the official system trace into it instead of
                // double-reporting. Java-crash pendings are the same event too — nothing to merge.
                if (exit.reason == ApplicationExitInfo.REASON_ANR &&
                    CrashReportType.fromKey(prefs(context).getString(KEY_PENDING_TYPE, null)) == CrashReportType.ANR
                ) {
                    appendSystemTraceToReport(exit, pendingFile)
                }
                return
            }
            clearStalePendingMarker(context)
        }

        // No pending report covers this event — convert the system exit into a fresh one.
        val type = if (exit.reason == ApplicationExitInfo.REASON_ANR) {
            CrashReportType.ANR
        } else {
            CrashReportType.NATIVE_CRASH
        }
        val file = saveSystemExitReport(context, exit) ?: return
        recordPending(context, file, type, exit.timestamp)
    }

    /** Appends the official ANR trace from a system-confirmed exit into an existing report file. */
    private fun appendSystemTraceToReport(exit: ApplicationExitInfo, reportFile: File) {
        try {
            val trace = exit.traceInputStream?.let { readBounded(it, MAX_SYSTEM_TRACE_BYTES) } ?: return
            if (trace.isBlank()) return
            reportFile.appendText(
                "\n\nSystem Trace (merged — system confirmed this event as ANR)\n" +
                    "================================================================================\n" +
                    trace.trim() + "\n"
            )
        } catch (e: Exception) {
            // Best-effort merge; the pending report already stands on its own.
        }
    }

    /** Appends a stall event to the freeze-history file (settings "冻结历史", best-effort). */
    fun recordFreezeHistory(
        context: Context,
        level: FreezeSentinel.StallLevel,
        durationMs: Long,
        foreground: Boolean,
        route: String,
        cpu: String?
    ) {
        try {
            val file = File(resolveCrashDir(context), FREEZE_HISTORY_FILE)
            if (file.length() > FREEZE_HISTORY_MAX_BYTES) {
                file.renameTo(File(file.parentFile, "freeze_history.old.log"))
            }
            val line = buildString {
                append(SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.getDefault()).format(Date()))
                append(" | ")
                append(level.name)
                append(" | duration=")
                append(durationMs)
                append("ms | foreground=")
                append(foreground)
                append(" | route=")
                append(route)
                cpu?.let {
                    append(" | cpu=")
                    append(it)
                }
                appendLine()
            }
            file.appendText(line)
        } catch (e: Exception) {
            // History is best-effort.
        }
    }

    /**
     * Records a pending report both persistently (survives process death) and in the
     * process-local slot consumed by the launcher activity. Uses [commit] so the
     * marker is on disk before the crashing process is killed.
     */
    fun recordPending(context: Context, file: File, type: CrashReportType) {
        recordPending(context, file, type, file.lastModified())
    }

    /** Timestamped variant — the caller supplies the EVENT time (e.g. stall start), which
     *  may be earlier than the file mtime (report written after recovery). */
    fun recordPending(context: Context, file: File, type: CrashReportType, timestamp: Long) {
        prefs(context).edit()
            .putString(KEY_PENDING_PATH, file.absolutePath)
            .putString(KEY_PENDING_TYPE, type.storageKey)
            .putLong(KEY_PENDING_TS, timestamp)
            .commit()
        processPending = PendingReport(file, type, timestamp)
    }

    /** Returns and clears the process-local pending report (called by the launcher activity). */
    fun consumePendingReport(): PendingReport? {
        val pending = processPending
        processPending = null
        return pending
    }

    /**
     * Marks [timestamp] as acknowledged and clears any pending marker covered by it.
     *
     * Includes "now" in the anchor so the page's display always covers the process exit
     * that caused this report — the exit timestamp can be newer than the report file's
     * mtime (e.g. a watchdog ANR report written while the process was still alive). This
     * guarantees the same event can never be re-surfaced by the system-exit check.
     */
    fun acknowledgeReport(context: Context, timestamp: Long) {
        if (timestamp <= 0L) return
        val p = prefs(context)
        val lastAck = p.getLong(KEY_LAST_ACK_TS, 0L)
        p.edit()
            .putLong(KEY_LAST_ACK_TS, maxOf(lastAck, timestamp, System.currentTimeMillis()))
            .putInt(KEY_CRASH_PAGE_ATTEMPTS, 0)
            .remove(KEY_PENDING_PATH)
            .remove(KEY_PENDING_TYPE)
            .remove(KEY_PENDING_TS)
            .apply()
        processPending = null
    }

    /**
     * One-time guard for the crash page: once a report has been acknowledged it must
     * never be shown again, even if the activity is recreated or its task is restored.
     * Returns true when the report was already displayed (acknowledged) and no newer
     * pending report exists to show instead.
     */
    fun isAlreadyShown(context: Context, reportTimestamp: Long): Boolean {
        if (reportTimestamp <= 0L) return false
        return processPending == null &&
            prefs(context).getLong(KEY_LAST_ACK_TS, 0L) >= reportTimestamp
    }

    /**
     * Persistent guard against a crash-page-boot-loop: if the report page itself keeps
     * crashing (deterministic render bug), the relaunch counter grows across process
     * recreations. Past [MAX_CRASH_PAGE_ATTEMPTS] consecutive launches we give up and
     * fall back to the system dialog. Reset when the page is successfully shown.
     */
    fun shouldLaunchCrashPage(context: Context): Boolean {
        val p = prefs(context)
        val attempts = p.getInt(KEY_CRASH_PAGE_ATTEMPTS, 0)
        // apply(), not commit(): this runs on the startup main thread, and the counter is only
        // read on the next launch, so it does not need a synchronous fsync here.
        if (attempts >= MAX_CRASH_PAGE_ATTEMPTS) {
            p.edit().putInt(KEY_CRASH_PAGE_ATTEMPTS, 0).apply()
            return false
        }
        p.edit().putInt(KEY_CRASH_PAGE_ATTEMPTS, attempts + 1).apply()
        return true
    }

    private fun restorePersistentPending(context: Context) {
        val p = prefs(context)
        val path = p.getString(KEY_PENDING_PATH, null) ?: return
        val file = File(path)
        if (!file.exists()) {
            clearStalePendingMarker(context)
            return
        }
        val type = CrashReportType.fromKey(p.getString(KEY_PENDING_TYPE, null)) ?: return
        val ts = p.getLong(KEY_PENDING_TS, file.lastModified())
        processPending = PendingReport(file, type, ts)
    }

    private fun clearStalePendingMarker(context: Context) {
        prefs(context).edit()
            .remove(KEY_PENDING_PATH)
            .remove(KEY_PENDING_TYPE)
            .remove(KEY_PENDING_TS)
            .apply()
    }

    // ===================== launching / process control =====================

    fun launchCrashPage(context: Context, report: File, type: CrashReportType) {
        val intent = Intent(context, CrashReportActivity::class.java).apply {
            putExtra(CrashReportActivity.EXTRA_REPORT_PATH, report.absolutePath)
            putExtra(CrashReportActivity.EXTRA_REPORT_TYPE, type.storageKey)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        }
        context.startActivity(intent)
    }

    /**
     * Kills the process after a short delay. Kept for the crash page's restart/exit
     * actions; the crash handler itself no longer kills (it chains to the default
     * handler, which lets the system do it).
     */
    fun killProcessAfterDelay(delayMillis: Long = 800L) {
        Thread {
            try {
                Thread.sleep(delayMillis)
            } catch (_: InterruptedException) {
            }
            Process.killProcess(Process.myPid())
        }.apply { isDaemon = true }.start()
    }

    /** Restarts the app through the launcher intent, then dies so it starts fresh. */
    fun restartApp(activity: Activity) {
        val launchIntent = activity.packageManager.getLaunchIntentForPackage(activity.packageName)
        if (launchIntent != null) {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            activity.startActivity(launchIntent)
        }
        killProcessAfterDelay(300L)
    }

    /** Exits the app cleanly. */
    fun exitApp(activity: Activity) {
        activity.finishAffinity()
        killProcessAfterDelay(100L)
    }

    // ===================== helpers =====================

    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun resolveCrashDir(context: Context): File =
        runCatching { LogManager.getCrashDirectory() }
            .getOrElse { File(context.filesDir, "crashes") }
            .apply { if (!exists()) mkdirs() }

    /**
     * Bounded slice of the newest session log: the last N lines when [aroundTs] is null,
     * otherwise the window [aroundTs-30s, aroundTs+5s]. Lines carry
     * "[yyyy-MM-dd HH:mm:ss.SSS] ..." prefixes; non-matching lines are skipped.
     */
    private fun readLogTimeline(aroundTs: Long?): String {
        return try {
            val files = runCatching { LogManager.getLogFiles() }.getOrElse { emptyList() }
            val newest = files.firstOrNull() ?: return ""
            val tail = readBoundedFileTail(newest, LOG_TAIL_READ_BYTES)
            if (aroundTs == null) {
                tail.lines().takeLast(LOG_TAIL_LINES).joinToString("\n")
            } else {
                windowLogLines(tail, aroundTs).takeLast(LOG_TAIL_LINES).joinToString("\n")
            }
        } catch (e: Exception) {
            ""
        }
    }

    private fun readBoundedFileTail(file: File, maxBytes: Long): String = RandomAccessFile(file, "r").use { raf ->
        val fileLength = raf.length()
        val readFrom = maxOf(0L, fileLength - maxBytes)
        raf.seek(readFrom)
        val bytes = ByteArray((fileLength - readFrom).toInt())
        raf.readFully(bytes)
        String(bytes, Charsets.UTF_8)
    }

    /** [yyyy-MM-dd HH:mm:ss.SSS] prefix = 24 chars, timestamp occupies [1, 24). */
    internal fun windowLogLines(text: String, aroundTs: Long): List<String> {
        val windowStart = aroundTs - TIMELINE_BEFORE_MS
        val windowEnd = aroundTs + TIMELINE_AFTER_MS
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.getDefault())
        return text.lines().mapNotNull { line ->
            if (line.length < 24 || line[0] != '[') return@mapNotNull null
            val ts = runCatching { fmt.parse(line.substring(1, 24))?.time }.getOrNull() ?: return@mapNotNull null
            if (ts in windowStart..windowEnd) line else null
        }
    }

    /** All-thread dump for Java crash reports (deadlock diagnosis). Main thread first. */
    private fun captureAllThreadDumps(): String {
        val mainThread = Looper.getMainLooper()?.thread
        return buildString {
            val all = Thread.getAllStackTraces().toMutableMap()
            if (mainThread != null) {
                val mainStack = all.remove(mainThread)
                if (mainStack != null) {
                    append(dumpThread(mainThread, mainStack))
                }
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

    private fun readBounded(stream: InputStream, maxBytes: Int): String {
        val buffer = ByteArrayOutputStream()
        val chunk = ByteArray(8192)
        var total = 0
        while (total < maxBytes) {
            val read = stream.read(chunk, 0, minOf(chunk.size, maxBytes - total))
            if (read <= 0) break
            buffer.write(chunk, 0, read)
            total += read
        }
        return buffer.toString(Charsets.UTF_8)
    }
}
