package com.voxly.data.local.scanner

import com.voxly.core.util.PerfLog
import com.voxly.data.local.MusicLibraryCache
import com.voxly.domain.model.AudioFile
import com.voxly.domain.repository.LibraryScanPhase
import com.voxly.domain.repository.LibraryScanSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject

class DirectoryScanStrategy @Inject constructor(
    private val mediaStoreDataSource: MediaStoreDataSource,
    private val libraryCache: MusicLibraryCache,
    private val fileProcessor: FileProcessor,
    private val fastScanProcessor: FastScanProcessor
) : ScanStrategy {
    companion object {
        private const val TAG = "DirectoryScanStrategy"
    }

    suspend fun scanDirectories(
        directoryPaths: List<String>,
        incremental: Boolean,
        forceRefresh: Boolean,
        progress: ScanProgressSink? = null,
        filterSettings: FilterEngine.FilterSettings = FilterEngine.FilterSettings.DISABLED
    ): List<AudioFile> {
        val normalizedDirs = directoryPaths
            .map { it.trimEnd('/', '\\') }
            .filter { it.isNotBlank() }
            .distinct()

        if (normalizedDirs.isEmpty()) return emptyList()

        // forceRefresh forces a full re-read; otherwise incremental skips
        // unchanged files. A non-incremental, non-forced request is a full scan.
        return if (incremental && !forceRefresh) {
            scanDirectoriesIncremental(normalizedDirs, progress, filterSettings)
        } else {
            scanDirectoriesFull(normalizedDirs, progress, filterSettings)
        }
    }

    private suspend fun scanDirectoriesFull(
        directoryPaths: List<String>,
        progress: ScanProgressSink?,
        filterSettings: FilterEngine.FilterSettings
    ): List<AudioFile> = withContext(Dispatchers.IO) {
        Timber.tag("Voxly").i("DirectoryScanStrategy scanDirectoriesFull: dirs=${directoryPaths.size}")
        val fullStart = PerfLog.now()
        // Full scans enumerate and enrich each directory in one pass, so the
        // total file count is only known at the end — report an indeterminate
        // reading phase with a running processed count.
        progress?.onPhase(
            LibraryScanPhase.READING_METADATA,
            totalFiles = null,
            totalDirectories = directoryPaths.size
        )
        val processed = AtomicInteger(0)
        val files = directoryPaths.filter { kotlinx.coroutines.currentCoroutineContext().isActive }.flatMap { dir ->
            scanDirectoryInternal(dir, filterSettings) { path ->
                progress?.onFileProcessed(processed.incrementAndGet(), null, path)
            }
        }.distinctBy { it.path }
            .sortedByDisplayTitle()
            .also { PerfLog.took("M2/dir.full", fullStart, "dirs=${directoryPaths.size} files=${it.size}") }
        progress?.onPhase(
            LibraryScanPhase.SAVING,
            totalFiles = processed.get(),
            totalDirectories = directoryPaths.size
        )
        progress?.onSummary(LibraryScanSummary(addedFiles = files.size))
        files
    }

    private suspend fun scanDirectoriesIncremental(
        directoryPaths: List<String>,
        progress: ScanProgressSink?,
        filterSettings: FilterEngine.FilterSettings
    ): List<AudioFile> = withContext(Dispatchers.IO) {
        Timber.tag("Voxly").i("DirectoryScanStrategy scanDirectoriesIncremental: dirs=${directoryPaths.size}")
        val scanStart = PerfLog.now()
        val totalDirectories = directoryPaths.size
        progress?.onPhase(LibraryScanPhase.FINDING_FILES, totalDirectories = totalDirectories)
        val currentFiles = mutableListOf<Pair<String, Long>>()
        // Directories whose tree was actually enumerated. An inaccessible dir
        // (scoped-storage File-walk failure, missing SAF tree URI) contributes
        // nothing to currentFiles and must NOT count as "empty" — purging its
        // cached files would delete valid entries. Lesson #24.
        val accessibleDirs = mutableSetOf<String>()

        // Single full-table mtime projection, reused by the MediaStore
        // completeness check below AND getFilesNeedingRescan — never loaded
        // twice per scan.
        val cachedPathsWithMtimes = libraryCache.getCachedPathsWithModificationTimes()

        directoryPaths.forEachIndexed { dirIndex, dir ->
            val dirFile = File(dir)
            // MediaStore-first: the audio table is indexed by RELATIVE_PATH, so
            // this resolves a few-hundred-file tree in ~50ms instead of the
            // ~1.9s recursive File stat walk that dominated cold-start scans
            // (it stats every directory entry, including non-audio files, on
            // the UI-critical path).
            var listing = mediaStoreDataSource.queryDirectoryPathsAndMtimesViaMediaStore(dirFile)
            // Completeness guard (lesson #24): MediaStore must not miss files
            // that exist on disk. If any cached path inside this dir is absent
            // from the MediaStore result AND still exists on the filesystem,
            // MediaStore is not indexing part of the tree (USB/SD volumes,
            // unindexed files) — purge against this result would delete valid
            // entries. Fall back to the authoritative File walk.
            if (listing != null && mediaStoreListingMissesExistingFiles(listing, dir, cachedPathsWithMtimes)) {
                listing = null
            }
            if (listing == null) {
                listing = mediaStoreDataSource.queryDirectoryFilePathsAndModificationTimes(dirFile)
            }
            if (listing.accessible) {
                currentFiles.addAll(listing.files)
                accessibleDirs.add(dir)
            } else {
                val safListing = mediaStoreDataSource.queryDirectoryViaSaf(dir)
                if (safListing.accessible) {
                    currentFiles.addAll(safListing.files)
                    accessibleDirs.add(dir)
                } else {
                    Timber.w(TAG, "Directory inaccessible (File walk + SAF both failed), skipping: $dir")
                }
            }
            progress?.onDirectoryEnumerated(dirIndex + 1, totalDirectories)
        }

        val currentPaths = currentFiles.map { it.first }.toSet()
        PerfLog.took("M2/dir.enumerate", scanStart, "dirs=${directoryPaths.size} files=${currentFiles.size}")
        val cachedPathSet = cachedPathsWithMtimes.mapTo(HashSet()) { it.first }
        val pathsNeedingRescan = libraryCache.getFilesNeedingRescan(currentFiles, cachedPathsWithMtimes)
        val newFileCount = pathsNeedingRescan.count { it !in cachedPathSet }
        val updatedFileCount = pathsNeedingRescan.size - newFileCount

        Timber.i(TAG, "Directory incremental scan: ${pathsNeedingRescan.size} files need rescanning")
        PerfLog.at("M2/dir.rescanDecide", "needRescan=${pathsNeedingRescan.size}")

        val cachedFiles = libraryCache.getCachedAudioFilesOnce()
        val cachedInDirs = cachedFiles.filter { cached ->
            directoryPaths.any { mediaStoreDataSource.isPathInsideDirectory(cached.path, it) }
        }

        // Only files under accessible dirs may be purged (see accessibleDirs).
        val purgeablePaths = cachedInDirs.filter { cached ->
            accessibleDirs.any { mediaStoreDataSource.isPathInsideDirectory(cached.path, it) }
        }

        val retainedFiles = cachedInDirs.filter { cached ->
            cached.path !in pathsNeedingRescan && cached.path in currentPaths
        }

        // pathsNeedingRescan already covers BOTH new (uncached) and modified
        // files — getFilesNeedingRescan returns cached == null || mtime differs.
        // A separate newFiles pass would re-read the same paths a second time
        // (R4 double-scan on first whitelist setup). One pass is complete:
        // every file on disk is either retained (cached & unchanged) or here.
        val parseStart = PerfLog.now()
        progress?.onPhase(
            LibraryScanPhase.READING_METADATA,
            totalFiles = pathsNeedingRescan.size,
            totalDirectories = totalDirectories
        )
        val scannedFiles = if (pathsNeedingRescan.isNotEmpty()) {
            val scanned = fileProcessor.scanFilesInParallel(pathsNeedingRescan) { processed, path ->
                progress?.onFileProcessed(processed, pathsNeedingRescan.size, path)
            }
            scanned
        } else {
            emptyList()
        }
        val updatedFiles = FilterEngine.filterByMinDuration(scannedFiles, filterSettings)
        PerfLog.took("M2/dir.parse", parseStart, "files=${updatedFiles.size}")

        val deletedPaths = purgeablePaths.map { it.path }.filter { it !in currentPaths }
        if (deletedPaths.isNotEmpty()) {
            libraryCache.removeFromCache(deletedPaths)
        }

        val allFiles = FilterEngine.filterByMinDuration(
            (retainedFiles + updatedFiles).distinctBy { it.path },
            filterSettings
        )

        // Only persist changed files. Retained (unchanged) files are already in
        // the DB; rewriting them would churn every FTS row via INSERT OR REPLACE.
        if (updatedFiles.isNotEmpty()) {
            progress?.onPhase(
                LibraryScanPhase.SAVING,
                totalFiles = pathsNeedingRescan.size,
                totalDirectories = totalDirectories
            )
            val writeStart = PerfLog.now()
            libraryCache.updateCache(updatedFiles)
            PerfLog.took("M2/dir.write", writeStart, "files=${updatedFiles.size}")
        }
        progress?.onSummary(
            LibraryScanSummary(
                addedFiles = newFileCount,
                updatedFiles = updatedFileCount,
                removedFiles = deletedPaths.size,
                failedFiles = (pathsNeedingRescan.size - scannedFiles.size).coerceAtLeast(0)
            )
        )

        PerfLog.took("M2/dir.total", scanStart, "dirs=${directoryPaths.size} files=${allFiles.size}")
        allFiles.sortedByDisplayTitle()
    }

    /**
     * True when the MediaStore enumeration is missing cached files that still
     * exist on disk inside [dir]. MediaStore does not index every tree (USB/SD
     * volumes, files never scanned into the provider), so a result that omits a
     * live cached path means the provider is incomplete — using it would purge
     * valid entries (lesson #24). The check is cheap in the common case: only
     * cached paths inside this dir that are absent from the MediaStore result
     * are stat'ed, and that set is empty when the provider is complete.
     */
    private fun mediaStoreListingMissesExistingFiles(
        listing: com.voxly.data.local.scanner.MediaStoreDataSource.DirectoryFileListing,
        dir: String,
        cachedPathsWithMtimes: List<Pair<String, Long>>
    ): Boolean {
        val mediaStorePaths = listing.files.mapTo(java.util.HashSet()) { it.first }
        return cachedPathsWithMtimes.any { (path, _) ->
            mediaStoreDataSource.isPathInsideDirectory(path, dir) &&
                path !in mediaStorePaths &&
                File(path).exists()
        }
    }

    private suspend fun scanDirectoryInternal(
        directoryPath: String,
        filterSettings: FilterEngine.FilterSettings,
        onFileProcessed: ((path: String) -> Unit)? = null
    ): List<AudioFile> = withContext(Dispatchers.IO) {
        val normalizedDir = directoryPath.trimEnd('/', '\\')

        val relativeDir = mediaStoreDataSource.getRelativePathFromAbsolute(normalizedDir)
        if (relativeDir != null) {
            val storeFiles = mediaStoreDataSource.queryFromDirectory(relativeDir)
            if (storeFiles.isNotEmpty()) {
                val scannable = FilterEngine.filterByMinDuration(storeFiles, filterSettings)
                return@withContext fastScanProcessor.enrichAll(scannable) { _, path ->
                    onFileProcessed?.invoke(path)
                }
            }
        }

        val dir = File(directoryPath)
        if (dir.exists() && dir.isDirectory) {
            val rawListed = mediaStoreDataSource.scanDirectoryRecursive(dir)
            if (rawListed.isNotEmpty()) {
                val listed = FilterEngine.filterByMinDuration(rawListed, filterSettings)
                listed.forEach { onFileProcessed?.invoke(it.path) }
                return@withContext listed
            }
            val safFiles = FilterEngine.filterByMinDuration(
                mediaStoreDataSource.scanDirectoryViaSaf(directoryPath),
                filterSettings
            )
            if (safFiles.isNotEmpty()) {
                safFiles.forEach { onFileProcessed?.invoke(it.path) }
                return@withContext safFiles
            }
            Timber.w(TAG, "Both File.listFiles() and SAF scan returned empty for $directoryPath")
        }
        emptyList()
    }

    override suspend fun scan(): List<AudioFile> {
        throw UnsupportedOperationException("Use scanDirectories() instead")
    }
}
