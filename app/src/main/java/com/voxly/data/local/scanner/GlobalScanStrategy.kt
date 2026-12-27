package com.voxly.data.local.scanner

import com.voxly.domain.model.AudioFile
import com.voxly.domain.repository.LibraryScanPhase
import com.voxly.domain.repository.LibraryScanSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber
import javax.inject.Inject

class GlobalScanStrategy @Inject constructor(
    private val mediaStoreDataSource: MediaStoreDataSource,
    private val fastScanProcessor: FastScanProcessor
) : ScanStrategy {
    companion object {
        private const val TAG = "GlobalScanStrategy"
    }

    override suspend fun scan(): List<AudioFile> = scan(progress = null)

    suspend fun scan(
        progress: ScanProgressSink?,
        filterSettings: FilterEngine.FilterSettings = FilterEngine.FilterSettings.DISABLED
    ): List<AudioFile> = withContext(Dispatchers.IO) {
        Timber.tag("Voxly").i("GlobalScanStrategy scan started")

        progress?.onPhase(LibraryScanPhase.FINDING_FILES)
        val files = FilterEngine.filterByMinDuration(
            mediaStoreDataSource.queryAll(),
            filterSettings
        )
        val totalFiles = files.size
        progress?.onPhase(LibraryScanPhase.READING_METADATA, totalFiles = totalFiles)
        val enriched = fastScanProcessor.enrichAll(files) { processed, path ->
            progress?.onFileProcessed(processed, totalFiles, path)
        }.sortedByDisplayTitle()
        progress?.onPhase(LibraryScanPhase.SAVING, totalFiles = totalFiles)
        progress?.onSummary(LibraryScanSummary(addedFiles = enriched.size))
        enriched
    }
}
