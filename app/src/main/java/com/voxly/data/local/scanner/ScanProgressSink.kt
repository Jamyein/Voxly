package com.voxly.data.local.scanner

import com.voxly.domain.repository.LibraryScanPhase
import com.voxly.domain.repository.LibraryScanSummary

/**
 * Reporting surface of the scan pipeline for a progress-tracked refresh.
 *
 * One sink is attached to a single scan. Pipeline components call it from IO
 * worker threads, so implementations must be thread-safe; every call is a
 * best-effort hint and must never influence the scan itself.
 */
interface ScanProgressSink {
    /** Enters [phase]. [totalFiles] is null while the file count is unknown. */
    fun onPhase(phase: LibraryScanPhase, totalFiles: Int? = null, totalDirectories: Int = 0)

    /** One selected directory finished enumeration ([done] of [total]). */
    fun onDirectoryEnumerated(done: Int, total: Int)

    /** One file finished processing ([processed] cumulative, [total] when known). */
    fun onFileProcessed(processed: Int, total: Int?, filePath: String)

    /** Counts for the scan that is about to complete. */
    fun onSummary(summary: LibraryScanSummary)
}
