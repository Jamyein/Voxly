package com.voxly.presentation.viewmodel

import android.content.Context
import android.provider.DocumentsContract
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.voxly.data.local.UiStateDataStore
import com.voxly.data.local.DirFileSortOption
import com.voxly.data.local.FileSortOption
import com.voxly.data.local.toFileSortOption
import com.voxly.data.local.toDirFileSortOption
import com.voxly.data.local.saf.SafWriteAccessService
import com.voxly.domain.model.AudioFile
import com.voxly.domain.model.WhitelistDirectory
import com.voxly.domain.repository.AudioRepository
import com.voxly.domain.repository.LibraryRepository
import com.voxly.domain.repository.RefreshStrategy
import com.voxly.domain.repository.WhitelistRepository
import com.voxly.presentation.ui.CoverPreloadManager
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

/**
 * Thin presentation pass-through for library scanning data.
 *
 * All scan coordination (event-bus merge, scan jobs, version short-circuit,
 * initial-load signal) lives in [LibraryRepository] on the application scope;
 * all display-ready projections (sortedAllAudios, directoryFiles, ...) live in
 * [AudioFileScanner] as app-scope Eagerly StateFlows (lesson #29). This
 * ViewModel only:
 *  - exposes those flows unchanged (no re-wrap, no empty-initial state),
 *  - aggregates the UI-shaped [fileBrowserUiState],
 *  - delegates refresh entry points to [LibraryRepository],
 *  - keeps UI-triggered single-file operations (rename/delete).
 */
@HiltViewModel
class LibraryScanViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val audioFileScanner: com.voxly.data.local.AudioFileScanner,
    private val musicLibraryCache: com.voxly.data.local.MusicLibraryCache,
    private val uiStateDataStore: UiStateDataStore,
    private val libraryRepository: LibraryRepository,
    private val whitelistRepository: WhitelistRepository,
    private val safWriteAccessService: SafWriteAccessService,
    private val audioRepository: AudioRepository,
    private val coverPreloadManager: CoverPreloadManager
) : ViewModel() {

    companion object {
        private const val TAG = "LibraryScanViewModel"
        private const val STATE_FLOW_TIMEOUT_MS = 5000L
    }

    // ─── Display data (data-layer-owned, hot before navigation — lesson #29) ─

    // allAudios reads the shared filtered library (filteredAllAudios) so the
    // Files page respects whitelist/blacklist/min-duration settings exactly like
    // Albums/Artists. Files without album/artist metadata remain visible here —
    // they are only grouped out of the album-artist aggregator.
    val allAudios: StateFlow<List<AudioFile>> = audioFileScanner.filteredAllAudios

    /** True once the library's initial build finished (data rendered or empty). */
    val libraryInitialized: StateFlow<Boolean> = audioFileScanner.libraryInitialized

    /** All audios sorted by the persisted file-browser sort option. */
    val sortedAllAudios: StateFlow<List<AudioFile>> = audioFileScanner.sortedAllAudios

    /** Files grouped by the selected (whitelist) directories. */
    val directoryFiles: StateFlow<Map<String, List<AudioFile>>> = audioFileScanner.directoryFiles

    /** Directory contents sorted by the persisted directory-file sort option. */
    val sortedDirectoryFiles: StateFlow<Map<String, List<AudioFile>>> = audioFileScanner.sortedDirectoryFiles

    /** True while any scan is in flight. */
    val isRefreshing: StateFlow<Boolean> = libraryRepository.isRefreshing

    /** Directories currently being scanned (URI set). */
    val directoryLoadingState: StateFlow<Set<String>> = libraryRepository.directoryLoadingState

    /** Persisted file-browser sort option (Files ALL tab). */
    val currentFileSortOption: StateFlow<FileSortOption> = uiStateDataStore.fileBrowserSortOption
        .map { toFileSortOption(it) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STATE_FLOW_TIMEOUT_MS),
            initialValue = FileSortOption.NAME_ASC
        )

    /** Persisted directory-file sort option (directory contents). */
    val currentDirectorySortOption: StateFlow<DirFileSortOption> = uiStateDataStore.directoryFileSortOption
        .map { it.toDirFileSortOption() }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STATE_FLOW_TIMEOUT_MS),
            initialValue = DirFileSortOption.NAME_ASC
        )

    /**
     * Unified library search — the ONLY search path in the app (Files tab,
     * directory contents, Albums, Artists, Home all go through this).
     *
     * Filters [allAudios] — the same filtered library flow the UI renders — so
     * search always sees exactly what the user sees (whitelist/blacklist/
     * min-duration settings respected by construction, no SQL duplication).
     * Matching is a case-insensitive substring check over filename, title,
     * artist and album; works for every script (CJK included) and every
     * substring position. Filtering runs on [Dispatchers.Default], never on the
     * main thread; the sheet debounces keystrokes by 250ms before calling.
     */
    fun searchFiles(query: String): Flow<List<AudioFile>> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return flowOf(emptyList())
        return allAudios.map { files ->
            files.filter { it.matchesLibrarySearch(q) }
        }.flowOn(Dispatchers.Default)
    }

    data class FileBrowserUiState(
        val allAudios: List<AudioFile> = emptyList(),
        val selectedDirectories: List<WhitelistDirectory> = emptyList(),
        val directoryFiles: Map<String, List<AudioFile>> = emptyMap(),
        val isRefreshing: Boolean = false,
        val hasWhitelistDirectories: Boolean = false,
        val isInitialLoad: Boolean = true
    )

    /**
     * UI-shaped aggregate for the Files page. Every input is a hot
     * data-layer flow (scanner Eagerly projections / repository StateFlows),
     * so re-subscription emits current values immediately — no empty-first-frame
     * flash, and the selection is the WhitelistRepository itself (zero-copy,
     * synchronously published on add/remove — lesson #24).
     */
    val fileBrowserUiState: StateFlow<FileBrowserUiState> = combine(
        allAudios,
        whitelistRepository.getWhitelistDirectories(),
        directoryFiles,
        isRefreshing,
        libraryRepository.isInitialLoad
    ) { audios, dirs, filesByDir, refreshing, initialLoad ->
        FileBrowserUiState(
            allAudios = audios,
            selectedDirectories = dirs,
            directoryFiles = filesByDir,
            isRefreshing = refreshing,
            hasWhitelistDirectories = dirs.isNotEmpty(),
            isInitialLoad = initialLoad
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STATE_FLOW_TIMEOUT_MS),
        initialValue = FileBrowserUiState()
    )

    // ─── Entry points → delegated to the data layer ──────────────────────

    /**
     * Unified refresh entry point for all screens.
     * - forceRefresh=true: Full rescan, ignores cache
     * - forceRefresh=false: Incremental scan, detects new/modified files
     */
    fun refresh(forceRefresh: Boolean = false) {
        libraryRepository.refresh(
            if (forceRefresh) RefreshStrategy.FORCE else RefreshStrategy.INCREMENTAL
        )
    }

    /** Incremental refresh on activity resume (throttled; SAF purge point). */
    fun refreshOnResume() {
        libraryRepository.refreshOnResume()
    }

    /** Incremental scan of a single whitelist directory. */
    fun refreshDirectoryIncremental(directoryUri: String) {
        libraryRepository.refreshDirectoryIncremental(directoryUri)
    }

    /**
     * Warms the first screen of a folder's cover row while its tile is visible, so opening the
     * folder's song list paints the covers on the first frame instead of flashing placeholders.
     */
    fun prewarmDirectoryCovers(directoryUri: String) {
        coverPreloadManager.prewarmDirectory(directoryUri)
    }

    /** Cold-start entry: request the initial snapshot-check scan. */
    fun initializeApp() {
        libraryRepository.initializeApp()
    }

    // ─── UI-triggered single-file operations ─────────────────────────────

    fun renameSingleFile(
        filePath: String,
        targetName: String,
        onComplete: (success: Boolean, message: String?) -> Unit = { _, _ -> }
    ) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val file = File(filePath)
                    var processedName = targetName
                    if (targetName.contains(Regex("\\{.*\\}"))) {
                        val metadata = audioRepository.readMetadata(filePath).getOrNull()
                        processedName = targetName
                            .replace("{title}", metadata?.title ?: file.nameWithoutExtension)
                            .replace("{artist}", metadata?.artist ?: "Unknown")
                            .replace("{album}", metadata?.album ?: "Unknown")
                            .replace("{track}", (metadata?.trackNumber ?: 1).toString().padStart(2, '0'))
                            .replace("{track00}", (metadata?.trackNumber ?: 1).toString().padStart(2, '0'))
                            .replace("{track000}", (metadata?.trackNumber ?: 1).toString().padStart(3, '0'))
                    }

                    val sanitizedName = processedName.trim()
                        .replace(Regex("[\\\\/:*?\"<>|]"), "_")
                    if (sanitizedName.isBlank()) {
                        return@runCatching false to "File name cannot be empty"
                    }

                    val extension = file.extension
                    val finalName = if (
                        extension.isNotBlank() &&
                        !sanitizedName.endsWith(".$extension", ignoreCase = true)
                    ) {
                        "$sanitizedName.$extension"
                    } else {
                        sanitizedName
                    }

                    if (file.name.equals(finalName, ignoreCase = true)) {
                        return@runCatching true to null
                    }

                    val targetFile = File(file.parentFile, finalName)
                    if (targetFile.absolutePath.equals(file.absolutePath, ignoreCase = true)) {
                        return@runCatching true to null
                    }
                    if (targetFile.exists()) {
                        return@runCatching false to "Target file already exists"
                    }

                    if (file.exists() && file.renameTo(targetFile)) {
                        return@runCatching true to null
                    }

                    val safResult = renameFileViaSaf(filePath, finalName)
                    safResult.fold(
                        onSuccess = { true to null },
                        onFailure = { false to (it.message ?: "Failed to rename file") }
                    )
                }.getOrElse { false to (it.message ?: "Failed to rename file") }
            }

            onComplete(result.first, result.second)
            if (result.first) {
                // Incremental: remove the old path from cache so the next scan
                // does a complete re-index of the renamed file, but skip the
                // expensive full-rescan path.
                viewModelScope.launch {
                    musicLibraryCache.removeFromCache(filePath)
                }
                libraryRepository.refresh(RefreshStrategy.INCREMENTAL)
            }
        }
    }

    fun deleteSingleFile(
        filePath: String,
        onComplete: (success: Boolean, message: String?) -> Unit = { _, _ -> }
    ) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val file = File(filePath)
                    if (file.exists() && file.delete()) {
                        return@runCatching true to null
                    }
                    val safResult = deleteFileViaSaf(filePath)
                    safResult.fold(
                        onSuccess = { true to null },
                        onFailure = { false to (it.message ?: "Failed to delete file") }
                    )
                }.getOrElse { false to (it.message ?: "Failed to delete file") }
            }

            onComplete(result.first, result.second)
            if (result.first) {
                viewModelScope.launch {
                    musicLibraryCache.removeFromCache(filePath)
                }
                libraryRepository.refresh(RefreshStrategy.INCREMENTAL)
            }
        }
    }

    private fun renameFileViaSaf(filePath: String, targetDisplayName: String): Result<Unit> {
        val targetDocUri = safWriteAccessService.resolveWritableDocumentUri(filePath)
            ?: return Result.failure(IllegalStateException("No SAF write permission for this file"))

        return runCatching {
            val renamed = DocumentsContract.renameDocument(
                context.contentResolver,
                targetDocUri,
                targetDisplayName
            )
            if (renamed == null) {
                throw IllegalStateException("Failed to rename file")
            }
        }
    }

    private fun deleteFileViaSaf(filePath: String): Result<Unit> {
        val targetDocUri = safWriteAccessService.resolveWritableDocumentUri(filePath)
            ?: return Result.failure(IllegalStateException("No SAF write permission for this file"))

        return runCatching {
            val deleted = DocumentsContract.deleteDocument(context.contentResolver, targetDocUri)
            if (!deleted) {
                throw IllegalStateException("Failed to delete file")
            }
        }
    }
}

/**
 * Case-insensitive substring match used by the unified library search.
 * [query] must already be trimmed + lowercased. Compares the filename, title,
 * artist and album; null metadata fields simply don't match.
 */
private fun AudioFile.matchesLibrarySearch(query: String): Boolean {
    if (name.lowercase().contains(query)) return true
    val metadata = metadata
    return metadata.title?.lowercase()?.contains(query) == true ||
        metadata.artist?.lowercase()?.contains(query) == true ||
        metadata.album?.lowercase()?.contains(query) == true
}
