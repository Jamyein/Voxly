package com.voxly.domain.repository

/** Phase of a progress-tracked library scan. */
enum class LibraryScanPhase {
    /** Setting up the scan before any file count is known. */
    PREPARING,
    /** Walking the selected directories to find audio files. */
    FINDING_FILES,
    /** Parsing tags / metadata for the files that need it. */
    READING_METADATA,
    /** Writing the scanned rows into the library cache. */
    SAVING,
}

/** File counts shown when a progress-tracked scan finishes. */
data class LibraryScanSummary(
    val addedFiles: Int = 0,
    val updatedFiles: Int = 0,
    val removedFiles: Int = 0,
    val failedFiles: Int = 0,
)

/**
 * UI state of the progress-tracked library refresh requested through
 * [LibraryRepository.refreshWithProgress]. Untracked scans never touch it.
 */
sealed interface LibraryScanState {
    data object Idle : LibraryScanState

    data class Running(
        val phase: LibraryScanPhase = LibraryScanPhase.PREPARING,
        val processedFiles: Int = 0,
        /** Null while the file total is still unknown (indeterminate progress). */
        val totalFiles: Int? = null,
        val currentFile: String? = null,
        val processedDirectories: Int = 0,
        val totalDirectories: Int = 0,
    ) : LibraryScanState {
        /** Fraction in 0..1, or null when the total is unknown. */
        val fraction: Float?
            get() = totalFiles?.let { total ->
                if (total <= 0) 1f else (processedFiles.toFloat() / total).coerceIn(0f, 1f)
            }
    }

    data class Completed(
        val summary: LibraryScanSummary = LibraryScanSummary(),
        val durationMs: Long = 0L,
    ) : LibraryScanState

    data class Failed(val message: String) : LibraryScanState
}
