package com.voxly.data.local.scanner

import com.voxly.core.util.PerfLog
import com.voxly.data.local.MusicLibraryCache
import com.voxly.data.local.SettingsDataStore
import com.voxly.domain.model.AudioFile
import com.voxly.domain.repository.LibraryScanPhase
import com.voxly.domain.repository.LibraryScanSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import timber.log.Timber
import javax.inject.Inject

class IncrementalScanStrategy @Inject constructor(
    private val mediaStoreDataSource: MediaStoreDataSource,
    private val libraryCache: MusicLibraryCache,
    private val settingsDataStore: SettingsDataStore,
    private val fileProcessor: FileProcessor
) : ScanStrategy {
    companion object {
        private const val TAG = "IncrementalScanStrategy"
        private const val PROGRESS_BATCH_SIZE = 500
    }

    override suspend fun scan(): List<AudioFile> = scan(onProgress = {})

    /**
     * Progressive overload: [onProgress] is called with intermediate batches
     * as files complete scanning, before the final sorted list is returned.
     * The caller ([AudioFileScanner]) drives [MusicLibraryCache.updateCache]
     * from these callbacks, so the Room cache (and therefore the UI) receives
     * data in stages rather than all at once.
     *
     * Returns raw in-scope audio files; filtering happens at read stage in
     * [AlbumArtistAggregator.filteredAllAudios].
     *
     * @param progress optional per-phase / per-file progress sink for a
     *   progress-tracked scan.
     */
    suspend fun scan(
        onProgress: suspend (List<AudioFile>) -> Unit,
        progress: ScanProgressSink? = null,
        filterSettings: FilterEngine.FilterSettings = FilterEngine.FilterSettings.DISABLED
    ): List<AudioFile> = withContext(Dispatchers.IO) {
        Timber.tag("Voxly").i("IncrementalScanStrategy scan started")
        val scanStart = PerfLog.now()
        progress?.onPhase(LibraryScanPhase.FINDING_FILES)

        // 1. Determine the last scan baseline. The authoritative source is the
        //    persisted last-scan-completion time (a real scan boundary, not a
        //    per-row cache-write time). Fall back to MAX(lastScannedAt) for
        //    legacy caches that predate the key. MediaStore DATE_MODIFIED is in
        //    seconds, so divide by 1000 for the WHERE clause.
        val lastScanCompleted = settingsDataStore.lastScanCompletedAt.first()
        val lastScanTime = libraryCache.getLastScanTime()
        val lastScanTimeSecs = when {
            lastScanCompleted > 0L -> lastScanCompleted / 1000L
            lastScanTime != null && lastScanTime > 0L -> lastScanTime / 1000L
            else -> 0L
        }

        // 2. Query only files changed since the last scan (O(M) instead of O(N)).
        //    When the baseline is 0 (no scan history), falls back to the full query.
        val currentFiles = mediaStoreDataSource.queryFilesChangedSince(lastScanTimeSecs)
        val currentPaths = currentFiles.map { it.first }.toSet()
        Timber.i(TAG, "Incremental scan: ${currentFiles.size} files changed since last scan")
        PerfLog.took("M2/inc.queryChanged", scanStart, "changed=${currentFiles.size} baselineSecs=$lastScanTimeSecs")

        // 3. Load cached files and separate retained vs changed.
        val cachedFiles = libraryCache.getCachedAudioFilesOnce()
        PerfLog.at("M2/inc.cachedRead", "files=${cachedFiles.size}")
        val retainedFiles = cachedFiles.filter { it.path !in currentPaths }
        val cachedPathSet = cachedFiles.mapTo(HashSet()) { it.path }
        val newFileCount = currentFiles.count { it.first !in cachedPathSet }
        val updatedFileCount = currentFiles.size - newFileCount

        // 4. Re-scan changed files in parallel, emitting progress batches.
        //    Each batch is written to the cache immediately (by the caller)
        //    so the aggregator rebuilds incrementally and the UI sees results
        //    in stages — "progressive scan results".
        val parseStart = PerfLog.now()
        progress?.onPhase(LibraryScanPhase.READING_METADATA, totalFiles = currentFiles.size)
        val scannedFiles = if (currentFiles.isNotEmpty()) {
            val scanned = fileProcessor.scanFilesInParallel(
                currentFiles.map { it.first }
            ) { processed, path ->
                progress?.onFileProcessed(processed, currentFiles.size, path)
            }
            scanned
        } else {
            emptyList()
        }
        val updatedFiles = FilterEngine.filterByMinDuration(scannedFiles, filterSettings)
        updatedFiles.chunked(PROGRESS_BATCH_SIZE).forEach { batch -> onProgress(batch) }
        PerfLog.took("M2/inc.parse", parseStart, "files=${updatedFiles.size}")

        // 5. Deletion detection: files removed from MediaStore since the
        //    last scan must be purged from both the Room cache and the
        //    in-memory result, or updateCache will re-upsert them.
        //
        //    Uses a lightweight path-only query (2 columns, ~30ms for 10k
        //    files on modern hardware) and a single DELETE WHERE NOT IN.
        val purgeStart = PerfLog.now()
        val allCurrentPaths = mediaStoreDataSource.queryAllPaths()
        PerfLog.took("M2/inc.queryAllPaths", purgeStart, "paths=${allCurrentPaths.size}")
        val removedCount = cachedFiles.count { it.path !in allCurrentPaths }
        progress?.onPhase(LibraryScanPhase.SAVING, totalFiles = currentFiles.size)
        val cleanupStart = PerfLog.now()
        libraryCache.cleanupDeletedFiles(allCurrentPaths.toList())
        PerfLog.took("M2/inc.cleanup", cleanupStart, "staleRemoved")
        val validPathsSet = allCurrentPaths
        val retained = retainedFiles.filter { it.path in validPathsSet }
        settingsDataStore.setLastKnownFileCount(allCurrentPaths.size)
        progress?.onSummary(
            LibraryScanSummary(
                addedFiles = newFileCount,
                updatedFiles = updatedFileCount,
                removedFiles = removedCount,
                failedFiles = (currentFiles.size - scannedFiles.size).coerceAtLeast(0)
            )
        )

        // Record the scan boundary. A no-op diff (nothing changed) is still a
        // successful scan: the next comparison "DATE_MODIFIED > now" then only
        // catches changes that occur after this point.
        settingsDataStore.setLastScanCompletedAt(System.currentTimeMillis())
        PerfLog.took("M2/inc.total", scanStart, "changed=${currentFiles.size}")

        if (updatedFiles.isEmpty()) {
            return@withContext FilterEngine.filterByMinDuration(retained, filterSettings)
        }

        FilterEngine.filterByMinDuration(
            (retained + updatedFiles).distinctBy { it.path },
            filterSettings
        )
            .sortedByDisplayTitle()
    }
}
