package com.voxly.core.util

import android.os.SystemClock
import timber.log.Timber

/**
 * Temporary latency probes for the index/edit path investigation
 * (docs/索引与编辑更新路径优化方向-2026-11.md §8.5).
 *
 * Every line carries the stage name and the monotonic milliseconds since the
 * process started, so a cold-start trace (app.onCreate → first frame →
 * aggregator build → scan stages → first list) can be read end to end without
 * correlating separate log files. Durations use [SystemClock.elapsedRealtime],
 * never wall-clock time, so they are immune to clock changes.
 *
 * Tag is "Perf": filter the log page / logcat with `Perf` to collect a trace.
 * This file exists only for the measurement phase; delete it once the D-series
 * optimizations land.
 */
object PerfLog {
    private const val TAG = "Perf"

    /** Monotonic timestamp captured when this object is first touched (= app start). */
    private val processStart = SystemClock.elapsedRealtime()

    /** Current monotonic clock reading, for callers measuring their own spans. */
    fun now(): Long = SystemClock.elapsedRealtime()

    /** A point-in-time marker. */
    fun at(stage: String, detail: String = "") {
        val at = SystemClock.elapsedRealtime() - processStart
        Timber.tag(TAG).i("$stage +${at}ms${suffix(detail)}")
    }

    /** A completed span started at [startedAt] (a [now] value). */
    fun took(stage: String, startedAt: Long, detail: String = "") {
        val now = SystemClock.elapsedRealtime()
        Timber.tag(TAG).i("$stage took=${now - startedAt}ms at=+${now - processStart}ms${suffix(detail)}")
    }

    private fun suffix(detail: String): String = if (detail.isBlank()) "" else " $detail"
}
