package com.voxly.core.util

import android.app.Activity
import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Build
import android.os.Process
import com.voxly.presentation.screens.crash.CrashReportActivity
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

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
 * Flow:
 * - [CrashHandler] saves a Java crash report, records a persistent pending marker,
 *   launches [CrashReportActivity], then kills the process so the system recreates
 *   the crash page in a fresh, healthy process.
 * - [MainThreadWatchdog] detects a frozen main thread and saves an ANR report with a
 *   full all-threads dump. The system kills the process; the pending marker makes the
 *   next launch open the crash page.
 * - [checkPreviousExit] runs at startup and also converts system-confirmed exits
 *   (REASON_ANR / REASON_CRASH_NATIVE) that no one recorded into reports.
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

    private const val ANR_PREFIX = "anr_"
    private const val LOG_TAIL_LINES = 300
    private const val LOG_TAIL_READ_BYTES = 64L * 1024
    private const val MAX_SYSTEM_TRACE_BYTES = 256 * 1024

    private val fileNameFormat = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.getDefault())

    /** Process-local pending report consumed by the launcher activity on cold start. */
    @Volatile
    private var processPending: PendingReport? = null

    private val showingCrashPage = AtomicBoolean(false)

    // ===================== report creation =====================

    /**
     * Writes the Java crash report (header + stack trace + recent log tail).
     * Best-effort: returns null if the report could not be written.
     */
    fun saveJavaCrashReport(context: Context, throwable: Throwable, thread: Thread): File? {
        return try {
            val dir = resolveCrashDir(context)
            val file = File(dir, "crash_${fileNameFormat.format(Date())}.log")
            val logTail = readRecentLogTail()
            val content = buildString {
                append(LogManager.createCrashHeader(throwable))
                appendLine("Thread: ${thread.name}")
                appendLine()
                appendLine("Stack Trace:")
                appendLine(throwable.stackTraceToString())
                appendReportTail(this, logTail, "End of Crash Report")
            }
            file.writeText(content)
            file
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Writes an ANR report captured by [MainThreadWatchdog].
     */
    fun saveAnrReport(context: Context, blockedMillis: Long, allThreadStacks: String): File? {
        return try {
            val dir = resolveCrashDir(context)
            val file = File(dir, "$ANR_PREFIX${fileNameFormat.format(Date())}.log")
            val logTail = readRecentLogTail()
            val content = buildString {
                append(LogManager.createAnrHeader(blockedMillis, "Watchdog"))
                appendLine(allThreadStacks.trim())
                appendReportTail(this, logTail, "End of ANR Report")
            }
            file.writeText(content)
            file
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Writes a report from a system-confirmed process exit (ANR / native crash)
     * surfaced by [ApplicationExitInfo], including its trace.
     */
    fun saveSystemExitReport(context: Context, exit: ApplicationExitInfo): File? {
        return try {
            val dir = resolveCrashDir(context)
            val prefix = if (exit.reason == ApplicationExitInfo.REASON_ANR) ANR_PREFIX else "crash_"
            val file = File(dir, "$prefix${fileNameFormat.format(Date())}.log")
            val trace = try {
                exit.traceInputStream?.let { readBounded(it, MAX_SYSTEM_TRACE_BYTES) } ?: ""
            } catch (e: Exception) {
                ""
            }
            val content = buildString {
                append(LogManager.createSystemExitHeader(exit))
                if (trace.isNotBlank()) {
                    appendLine("System Trace:")
                    appendLine("================================================================================")
                    append(trace.trim())
                    appendLine()
                } else {
                    appendLine("(No system trace was captured for this exit.)")
                }
                appendLine()
                appendLine("================================================================================")
                appendLine("End of Report")
                appendLine("================================================================================")
            }
            file.writeText(content)
            file
        } catch (e: Exception) {
            null
        }
    }

    private fun appendReportTail(sb: StringBuilder, logTail: String, endLabel: String) {
        if (logTail.isNotBlank()) {
            sb.appendLine()
            sb.appendLine("================================================================================")
            sb.appendLine("Recent Log Entries")
            sb.appendLine("================================================================================")
            sb.append(logTail)
            sb.appendLine()
        }
        sb.appendLine()
        sb.appendLine("================================================================================")
        sb.appendLine(endLabel)
        sb.appendLine("================================================================================")
    }

    // ===================== pending / acknowledgement =====================

    /**
     * Runs at application startup: restores a pending report recorded by a previous
     * run (ANR watchdog report, or a Java crash whose page could not be shown), and
     * converts an unacknowledged system-confirmed ANR/native crash into a report.
     */
    fun checkPreviousExit(context: Context) {
        restorePersistentPending(context)

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        // A pending report already covers the newest event — don't double-record.
        if (prefs(context).contains(KEY_PENDING_PATH)) return

        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return
        val lastAckTs = prefs(context).getLong(KEY_LAST_ACK_TS, 0L)
        val reasons = runCatching {
            am.getHistoricalProcessExitReasons(context.packageName, 0, 1)
        }.getOrElse { emptyList() }
        val exit = reasons.firstOrNull() ?: return

        val relevant = exit.reason == ApplicationExitInfo.REASON_ANR ||
            exit.reason == ApplicationExitInfo.REASON_CRASH ||
            exit.reason == ApplicationExitInfo.REASON_CRASH_NATIVE
        if (!relevant || exit.timestamp <= lastAckTs) return

        val type = if (exit.reason == ApplicationExitInfo.REASON_ANR) {
            CrashReportType.ANR
        } else {
            CrashReportType.NATIVE_CRASH
        }
        val file = saveSystemExitReport(context, exit) ?: return
        recordPending(context, file, type, exit.timestamp)
    }

    /**
     * Records a pending report both persistently (survives process death) and in the
     * process-local slot consumed by the launcher activity. Uses [commit] so the
     * marker is on disk before the crashing process is killed.
     */
    fun recordPending(context: Context, file: File, type: CrashReportType) {
        recordPending(context, file, type, file.lastModified())
    }

    private fun recordPending(context: Context, file: File, type: CrashReportType, timestamp: Long) {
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

    /** Guards against a recursive crash relaunching the crash page forever. */
    fun tryBeginShowingCrashPage(): Boolean = showingCrashPage.compareAndSet(false, true)

    /**
     * Persistent guard against a crash-page-boot-loop: if the report page itself keeps
     * crashing (deterministic render bug), the relaunch counter grows across process
     * recreations. Past [MAX_CRASH_PAGE_ATTEMPTS] consecutive launches we give up and
     * fall back to the system dialog. Reset when the page is successfully shown.
     */
    fun shouldLaunchCrashPage(context: Context): Boolean {
        val p = prefs(context)
        val attempts = p.getInt(KEY_CRASH_PAGE_ATTEMPTS, 0)
        if (attempts >= MAX_CRASH_PAGE_ATTEMPTS) {
            p.edit().putInt(KEY_CRASH_PAGE_ATTEMPTS, 0).commit()
            return false
        }
        p.edit().putInt(KEY_CRASH_PAGE_ATTEMPTS, attempts + 1).commit()
        return true
    }

    private fun restorePersistentPending(context: Context) {
        val p = prefs(context)
        val path = p.getString(KEY_PENDING_PATH, null) ?: return
        val file = File(path)
        if (!file.exists()) {
            p.edit()
                .remove(KEY_PENDING_PATH)
                .remove(KEY_PENDING_TYPE)
                .remove(KEY_PENDING_TS)
                .apply()
            return
        }
        val type = CrashReportType.fromKey(p.getString(KEY_PENDING_TYPE, null)) ?: return
        val ts = p.getLong(KEY_PENDING_TS, file.lastModified())
        processPending = PendingReport(file, type, ts)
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
     * Kills the process after a short delay. Used by the crash handler: the
     * startActivity binder transaction must reach system_server before we die, so
     * the crash page is recreated in a fresh, healthy process.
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
     * Best-effort tail of the newest session log, for context around the crash.
     * Bounded read so it never stalls the dying main thread.
     */
    private fun readRecentLogTail(): String {
        return try {
            val files = runCatching { LogManager.getLogFiles() }.getOrElse { emptyList() }
            val newest = files.firstOrNull() ?: return ""
            val tail = RandomAccessFile(newest, "r").use { raf ->
                val fileLength = raf.length()
                val readFrom = maxOf(0L, fileLength - LOG_TAIL_READ_BYTES)
                raf.seek(readFrom)
                val bytes = ByteArray((fileLength - readFrom).toInt())
                raf.readFully(bytes)
                String(bytes, Charsets.UTF_8)
            }
            tail.lines().takeLast(LOG_TAIL_LINES).joinToString("\n")
        } catch (e: Exception) {
            ""
        }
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
