package com.voxly.presentation.ui

import android.content.Context
import android.net.Uri
import coil3.imageLoader
import com.voxly.data.local.AudioFileScanner
import com.voxly.data.local.cover.CoverUriProvider
import com.voxly.domain.model.AlbumGroup
import com.voxly.domain.model.ArtistListItemState
import com.voxly.domain.model.AudioFile
import com.voxly.presentation.components.AlbumCoverDecodeSize
import com.voxly.presentation.components.coverImageRequest
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

/**
 * Keeps the first screen of the song list and Albums/Artists covers hot in Coil's memory cache.
 *
 * Unified with the display-data architecture: it observes the same app-scope
 * Eagerly projections the screens render ([AudioFileScanner.sortedAlbums],
 * [AudioFileScanner.artistListItems] and the song list
 * [AudioFileScanner.sortedAllAudios]) and maintains the invariant "the first
 * screen's cover bitmaps are in Coil's memory cache" — not a one-shot guess at
 * app start, but re-established whenever the lists change (start hydration,
 * scan results, sort/filter toggles). When the user first opens a tab, the
 * visible covers are memory-cache hits: AlbumArtImage draws the cached painter on
 * its first frame, no shimmer, no fade, no flash.
 *
 * The pre-warm requests go through the renderer's request factory
 * ([coverImageRequest]), so the memory key and
 * decoded pixel size match by construction. Scrolling beyond the first screen is
 * handled by the scroll-based
 * [com.voxly.presentation.components.CoverArtPreloader], which uses the same factory.
 *
 * Failure is silent: a cover that cannot be resolved is skipped; pre-warming
 * never blocks or delays startup (runs on [applicationScope], cancelled by
 * [collectLatest] when a newer list supersedes it).
 */
@Singleton
class CoverPreloadManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val audioFileScanner: AudioFileScanner,
    private val coverUriProvider: CoverUriProvider,
    @Named("ApplicationScope") private val applicationScope: CoroutineScope,
) {
    companion object {
        private const val TAG = "CoverPreloadManager"

        /** Covers kept warm ≈ first screen + one extra row per list. */
        private const val PREWARM_COUNT = 24

        /** Coalescing window for list updates after the first warm pass. */
        private const val PREWARM_DEBOUNCE_MS = 600L
    }

    private val imageLoader = context.imageLoader

    // Display sizes matched to the renderers so the cached bitmap is never
    // upscaled or downsized: song rows, AlbumGridItem and the detail hero all
    // request [AlbumCoverDecodeSize] (single shared decode size); ArtistListItem
    // uses 48.dp. roundToPx in AlbumArtImage uses the same density.
    private val coverPx = (AlbumCoverDecodeSize.value * context.resources.displayMetrics.density).roundToInt()
    private val artistPx = (48 * context.resources.displayMetrics.density).toInt()

    private var started = false

    /** Idempotent: call once from [android.app.Application.onCreate]. */
    fun start() {
        if (started) return
        started = true
        preloadCoalesced(audioFileScanner.sortedAlbums) { prewarmAlbums(it) }
        preloadCoalesced(audioFileScanner.artistListItems) { prewarmArtists(it) }
        preloadCoalesced(audioFileScanner.sortedAllAudios) { prewarmSongs(it) }
    }

    /**
     * Keeps [source]'s first screen warm. The first non-empty snapshot is warmed immediately —
     * waiting out the coalescing window on cold start would let the first entry race the
     * pre-warm and bring the placeholder flash back. Later snapshots (progressive scan batches,
     * sort/filter changes) wait [PREWARM_DEBOUNCE_MS] so a batch storm collapses into one pass,
     * and [collectLatest] cancels a superseded pass before it does redundant work.
     */
    private fun <T> preloadCoalesced(
        source: Flow<List<T>>,
        preload: suspend (List<T>) -> Unit
    ) {
        applicationScope.launch {
            var warmedOnce = false
            source.filter { it.isNotEmpty() }.collectLatest { items ->
                if (warmedOnce) delay(PREWARM_DEBOUNCE_MS)
                warmedOnce = true
                preload(items.take(PREWARM_COUNT))
            }
        }
    }

    /**
     * On-demand warm-up for one folder's song list (Files → directory). Called while the folder's
     * tile is visible so the page it opens is already warm on first entry; reads the same sorted
     * projection the DirectoryContent screen renders.
     */
    fun prewarmDirectory(directoryUri: String) {
        val files = audioFileScanner.sortedDirectoryFiles.value[directoryUri] ?: return
        if (files.isEmpty()) return
        applicationScope.launch { prewarmSongs(files.take(PREWARM_COUNT)) }
    }

    private suspend fun prewarmAlbums(albums: List<AlbumGroup>) {
        if (albums.isEmpty()) return
        coroutineScope {
            val uris = albums
                .map { album -> coverFileOf(album) }
                .filterNotNull()
                .map { file ->
                    async(Dispatchers.IO) {
                        coverUriProvider.getCoverUri(file.coverAlbumId, file.path)
                    }
                }
                .awaitAll()
            uris.filterNotNull().distinct().forEach { uri -> enqueue(uri, coverPx) }
        }
    }

    private suspend fun prewarmArtists(artists: List<ArtistListItemState>) {
        if (artists.isEmpty()) return
        coroutineScope {
            val uris = artists
                .map { item -> item.coverPath to item.coverAlbumId }
                .filter { (path, _) -> !path.isNullOrBlank() }
                .map { (path, albumId) ->
                    async(Dispatchers.IO) {
                        coverUriProvider.getCoverUri(albumId, path)
                    }
                }
                .awaitAll()
            uris.filterNotNull().distinct().forEach { uri -> enqueue(uri, artistPx) }
        }
    }

    /**
     * First screen of the song list (Files → All songs). Row covers decode at
     * [AlbumCoverDecodeSize], the same pixel size as albums; deduplicating URIs avoids queueing
     * one request per track when a whole album shares a single folder cover or MediaStore id.
     */
    private suspend fun prewarmSongs(songs: List<AudioFile>) {
        if (songs.isEmpty()) return
        coroutineScope {
            val uris = songs
                .filter { it.path.isNotBlank() }
                .map { file ->
                    async(Dispatchers.IO) {
                        coverUriProvider.getCoverUri(file.coverAlbumId, file.path)
                    }
                }
                .awaitAll()
            uris.filterNotNull().distinct().forEach { uri -> enqueue(uri, coverPx) }
        }
    }

    /** Best cover source for an album — mirrors AlbumScreenContent.coverFile(). */
    private fun coverFileOf(album: AlbumGroup): AudioFile? =
        album.files.firstOrNull { it.coverAlbumId != null }
            ?: album.files.firstOrNull()

    private fun enqueue(uri: Uri, px: Int) {
        try {
            imageLoader.enqueue(coverImageRequest(context, uri, px))
        } catch (e: Exception) {
            Timber.w(TAG, "Cover pre-warm enqueue failed: $uri", e)
        }
    }
}
