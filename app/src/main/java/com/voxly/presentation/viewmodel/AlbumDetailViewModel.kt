package com.voxly.presentation.viewmodel

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.palette.graphics.Palette
import com.voxly.data.local.AudioFileScanner
import com.voxly.domain.repository.LibraryRepository
import com.voxly.domain.repository.RefreshStrategy
import com.voxly.data.local.cover.CoverUriProvider
import com.voxly.data.local.metadata.TagLibMetadataProcessor
import com.voxly.domain.model.AlbumGroup
import com.voxly.domain.model.AudioFile
import com.voxly.presentation.navigation.AlbumDetail
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import androidx.compose.ui.graphics.Color

data class AlbumDetailUiState(
    val albumName: String = "",
    val albumArtist: String? = null,
    val albumYear: String? = null,
    val albumBitrate: Int = 0,
    val albumSampleRate: Int = 0,
    val coverPath: String? = null,
    val coverUri: Uri? = null,
    val files: List<AudioFile> = emptyList(),
)

@HiltViewModel(assistedFactory = AlbumDetailViewModel.Factory::class)
class AlbumDetailViewModel @AssistedInject constructor(
    @Assisted val navKey: AlbumDetail,
    @ApplicationContext private val context: Context,
    private val audioFileScanner: AudioFileScanner,
    private val metadataProcessor: TagLibMetadataProcessor,
    private val coverUriProvider: CoverUriProvider,
    private val libraryRepository: LibraryRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(AlbumDetailUiState())
    val uiState: StateFlow<AlbumDetailUiState> = _uiState.asStateFlow()

    // Split out so async palette extraction doesn't recompose the whole screen
    // (tracks list, header) — only consumers of the color recompose.
    private val _dominantColor = MutableStateFlow<Color?>(null)
    val dominantColor: StateFlow<Color?> = _dominantColor.asStateFlow()

    /**
     * Mirrors the global scan activity maintained by [LibraryRepository].
     * A VM created mid-scan picks up the current spinner state immediately
     * on subscribe, with no missed-trigger edge case.
     */
    val isRefreshing: StateFlow<Boolean> = libraryRepository.isRefreshing

    private var refreshJob: Job? = null

    /**
     * Disc numbers recovered from tags when the cached [AudioFile] has none
     * (fast scans can skip disc tags). Keyed by path and bound to the exact
     * snapshot instance that produced the read: once the file changes in the
     * aggregator (e.g. the user clears its disc number in the editor), the
     * snapshot instance differs and the stale tag value must not resurrect.
     */
    private data class DiscTagFallback(val source: AudioFile, val discNumber: Int?)
    private val tagLibReadCache = mutableMapOf<String, DiscTagFallback>()

    /** File paths currently shown, used to re-find the album if its identity is edited. */
    private var trackedPaths: Set<String> = emptySet()

    /** Cover inputs (folder cover path + MediaStore album id) last resolved. */
    private var appliedCoverInputs: Pair<String?, Long?>? = null

    init {
        // Pre-populate from navKey so UI shows correct name/artist from first frame
        _uiState.update {
            it.copy(
                albumName = navKey.albumName,
                albumArtist = navKey.albumArtist.takeIf { a -> a.isNotEmpty() }
            )
        }
        observeAlbum()
    }

    /**
     * Follows the aggregator so tag edits and rescans show up while this page is
     * open. Matches the navigation identity first; if that identity was edited
     * away, falls back to the group holding the files this page already shows.
     */
    private fun observeAlbum() {
        viewModelScope.launch {
            audioFileScanner.albums.collect { albums ->
                try {
                    applyAlbumSnapshot(albums)
                } catch (e: Exception) {
                    Timber.e(e, "Error applying album snapshot")
                }
            }
        }
    }

    /**
     * Applies the current aggregator snapshot to the page.
     *
     * Year and rates are derived from the live files; missing disc numbers are
     * read from tags (cached). Cover URI and palette are only recomputed when
     * the cover inputs change, so ordinary edits don't flicker the artwork.
     */
    private suspend fun applyAlbumSnapshot(albums: List<AlbumGroup>) {
        val navAlbumArtist = navKey.albumArtist.takeIf { it.isNotEmpty() }
        val albumGroup = findAlbumForDetail(
            albums = albums,
            albumName = navKey.albumName,
            albumArtist = navAlbumArtist,
            trackedPaths = trackedPaths
        )

        if (albumGroup == null) {
            // The album lost its last matching file, e.g. its identity was edited.
            if (trackedPaths.isNotEmpty()) {
                trackedPaths = emptySet()
                appliedCoverInputs = null
                _dominantColor.value = null
                _uiState.update {
                    it.copy(
                        albumName = navKey.albumName,
                        albumArtist = navAlbumArtist,
                        coverPath = null,
                        coverUri = null,
                        files = emptyList(),
                        albumYear = null,
                        albumSampleRate = 0,
                        albumBitrate = 0
                    )
                }
            }
            return
        }

        trackedPaths = albumGroup.files.mapTo(mutableSetOf()) { it.path }

        val filesWithDiscNumber = withContext(Dispatchers.Default) {
            albumGroup.files.map { file ->
                if (file.metadata.discNumber == null) {
                    val cached = tagLibReadCache[file.path]
                    val fallback = if (cached != null && cached.source === file) {
                        cached
                    } else {
                        val readDiscNumber = metadataProcessor.readMetadata(file.path)?.discNumber
                        DiscTagFallback(file, readDiscNumber).also {
                            tagLibReadCache[file.path] = it
                        }
                    }
                    if (fallback.discNumber != null) {
                        file.copy(metadata = file.metadata.copy(discNumber = fallback.discNumber))
                    } else {
                        file
                    }
                } else {
                    file
                }
            }
        }

        val firstFile = albumGroup.files.firstOrNull()
        val coverInputs = albumGroup.coverPath to firstFile?.coverAlbumId
        val coverChanged = coverInputs != appliedCoverInputs
        val resolvedUri = if (coverChanged) {
            coverUriProvider.getCoverUri(
                albumId = firstFile?.coverAlbumId,
                filePath = albumGroup.coverPath ?: firstFile?.path
            )
        } else {
            _uiState.value.coverUri
        }
        appliedCoverInputs = coverInputs

        _uiState.update {
            it.copy(
                albumName = albumGroup.name,
                albumArtist = albumGroup.albumArtist,
                coverPath = albumGroup.coverPath,
                coverUri = resolvedUri,
                files = filesWithDiscNumber,
                albumYear = albumGroup.files.mapNotNull { file ->
                    file.metadata.year?.trim()?.takeIf { year -> year.isNotBlank() }
                }.maxOrNull(),
                albumSampleRate = albumGroup.files.maxOfOrNull { it.sampleRate } ?: 0,
                albumBitrate = albumGroup.files.maxOfOrNull { it.bitrate } ?: 0
            )
        }

        if (coverChanged) {
            withContext(Dispatchers.Default) {
                extractDominantColor(albumGroup)
            }
        }
    }

    /**
     * Refresh album data. Routes the scan request through [LibraryRepository]
     * (single fan-in) so concurrent refreshes from other screens collapse into
     * one scan via the repository's conflated SharedFlow + the collector's
     * `collectLatest`. The aggregator emits when the rebuild finishes and
     * [observeAlbum] applies it.
     */
    fun refresh(forceRefresh: Boolean = false) {
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            // bypassVersionCache = true: user-initiated refresh should always
            // trigger a real scan attempt, not short-circuit on MediaStore
            // version equality.
            libraryRepository.refresh(
                if (forceRefresh) RefreshStrategy.FORCE else RefreshStrategy.INCREMENTAL
            )
        }
    }

    private suspend fun extractDominantColor(albumGroup: AlbumGroup) {
        val firstFile = albumGroup.files.firstOrNull() ?: return
        val mediaStoreUri = firstFile.getAlbumArtUri()
        val filePath = albumGroup.coverPath ?: firstFile.path
        val folder = java.io.File(filePath).parentFile
        val coverNames = listOf("cover.jpg", "folder.jpg", "cover.png", "folder.png", "album.jpg", "album.png")
        val fallbackUri = coverNames.firstNotNullOfOrNull { name ->
            java.io.File(folder, name).takeIf { it.exists() }?.let { android.net.Uri.fromFile(it) }
        }
        val uriToLoad = mediaStoreUri ?: fallbackUri ?: return

        try {
            val bitmap = context.contentResolver.openInputStream(uriToLoad)?.use { stream ->
                val options = BitmapFactory.Options().apply { inSampleSize = 4 }
                BitmapFactory.decodeStream(stream, null, options)
            }
            if (bitmap != null) {
                val palette = Palette.from(bitmap).generate()
                val color = palette.dominantSwatch?.rgb?.let { Color(it) }
                    ?: palette.vibrantSwatch?.rgb?.let { Color(it) }
                    ?: palette.mutedSwatch?.rgb?.let { Color(it) }
                _dominantColor.value = color
                bitmap.recycle()
            }
        } catch (_: Throwable) {
        }
    }

    @AssistedFactory
    interface Factory {
        fun create(navKey: AlbumDetail): AlbumDetailViewModel
    }
}

/**
 * Album this detail page should show: the navigation identity when it still
 * exists, otherwise the group holding most of the files already shown — the
 * album was renamed or re-tagged while the page was open.
 */
internal fun findAlbumForDetail(
    albums: List<AlbumGroup>,
    albumName: String,
    albumArtist: String?,
    trackedPaths: Set<String>
): AlbumGroup? = albums.find { album ->
    album.name == albumName && album.albumArtist == albumArtist
} ?: albums.map { group ->
    group to group.files.count { it.path in trackedPaths }
}.maxByOrNull { it.second }?.takeIf { it.second > 0 }?.first
