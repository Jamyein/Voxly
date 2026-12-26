package com.voxly.data.local.cover

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import com.voxly.core.util.MEDIA_STORE_ALBUM_ART_URI
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.File
import java.util.LinkedHashMap
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CoverUriProvider @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val contentResolver: ContentResolver = context.contentResolver
    // Created lazily: this class is constructed during composition by list rows, and mkdirs()
    // must not run on the main thread.
    private val coverCacheDir by lazy { File(context.cacheDir, "covers").apply { mkdirs() } }

    /**
     * Resolves the cover for a single file, closest source first:
     *
     * 1. A cover image in the file's own folder (`cover.jpg`, `folder.jpg`, ...)
     * 2. MediaStore album artwork — only when [albumId] is a *real* album. Callers pass
     *    [com.voxly.domain.model.AudioFile.coverAlbumId]: MediaStore synthesizes the album
     *    from the folder name for untagged files, so its artwork can belong to unrelated songs.
     * 3. The file's own embedded picture
     */
    suspend fun getCoverUri(
        albumId: Long?,
        filePath: String? = null
    ): Uri? = withContext(Dispatchers.IO) {
        val uri = resolveCoverUri(albumId, filePath)
        // Remember "this file has no artwork" too: rows on the first screen then render their
        // steady no-cover placeholder from the first frame instead of waiting out a second
        // async resolution just to learn there is nothing to draw.
        if (!filePath.isNullOrBlank()) rememberResolution(filePath, uri)
        uri
    }

    private fun resolveCoverUri(albumId: Long?, filePath: String?): Uri? {
        if (!filePath.isNullOrBlank()) {
            findFolderCoverCached(filePath)?.let { return it }
        }

        if (albumId != null && albumId > 0) {
            val uri = ContentUris.withAppendedId(MEDIA_STORE_ALBUM_ART_URI, albumId)
            if (uriExistsCached(uri)) {
                if (!filePath.isNullOrBlank()) {
                    synchronized(albumArtUriByPath) {
                        albumArtUriByPath[filePath] = uri
                        while (albumArtUriByPath.size > MAX_ALBUM_ART_BY_PATH_CACHE) {
                            val eldest = albumArtUriByPath.keys.firstOrNull() ?: break
                            albumArtUriByPath.remove(eldest)
                        }
                    }
                }
                return uri
            }
        }

        if (!filePath.isNullOrBlank()) {
            extractEmbeddedCoverArt(filePath)?.let { return it }
        }

        return null
    }

    /**
     * Cache-only, synchronous lookup that also distinguishes "resolved, no artwork" from
     * "not resolved yet".
     */
    fun peekCover(albumId: Long?, filePath: String? = null): PeekResult {
        peekCoverUri(albumId, filePath)?.let { return PeekResult.Found(it) }
        if (!filePath.isNullOrBlank()) {
            val knownMiss = synchronized(noCoverPaths) { noCoverPaths.containsKey(filePath) }
            if (knownMiss) return PeekResult.None
        }
        return PeekResult.Unknown
    }

    sealed interface PeekResult {
        data class Found(val uri: Uri) : PeekResult
        /** Resolution completed and found no artwork for this file. */
        data object None : PeekResult
        /** Not looked up yet; the async resolver still has to run. */
        data object Unknown : PeekResult
    }

    /**
     * Cache-only, synchronous variant of [getCoverUri] for navigation call sites: never reads
     * files, never touches MediaStore. Returns null when nothing is cached yet — the caller
     * should navigate immediately anyway and let the destination resolve its own fallback.
     * Waiting on [getCoverUri] before navigating was the single biggest source of "tap, then
     * nothing happens for a beat" on first open.
     */
    fun peekCoverUri(albumId: Long?, filePath: String? = null): Uri? {
        if (!filePath.isNullOrBlank()) {
            synchronized(folderCoverCache) { folderCoverCache[filePath] }?.let { return it }
        }

        if (albumId != null && albumId > 0) {
            val uri = ContentUris.withAppendedId(MEDIA_STORE_ALBUM_ART_URI, albumId)
            val exists = synchronized(uriExistsCache) { uriExistsCache[uri] }
            if (exists == true) return uri
        }

        // A row that resolved MediaStore album art (real album tag, no folder/embedded cover)
        // recorded its URI by path. Without this, navigation with albumId = null could not hand
        // that URI (and thus the palette identity) to the editor, so its dynamic color would
        // only be resolved after the metadata load finished.
        if (!filePath.isNullOrBlank()) {
            val mediaStoreUri = synchronized(albumArtUriByPath) { albumArtUriByPath[filePath] }
            if (mediaStoreUri != null) {
                val exists = synchronized(uriExistsCache) { uriExistsCache[mediaStoreUri] }
                if (exists == true) return mediaStoreUri
            }
        }

        if (!filePath.isNullOrBlank()) {
            val cached = synchronized(embeddedCoverCache) { embeddedCoverCache[filePath] }
            // `cached.uri` is a FileProvider content URI (content://<authority>/cache/covers/…),
            // so its `path` is NOT a filesystem path and `File(uri.path)` never exists. Check
            // the real backing file written in [extractEmbeddedCoverArt] instead.
            if (cached != null && cached.file.exists()) return cached.uri
        }

        return null
    }

    private fun uriExistsCached(uri: Uri): Boolean = synchronized(uriExistsCache) {
        val exists = uriExistsCache.getOrPut(uri) {
            runCatching { contentResolver.openInputStream(uri)?.use { true } }.getOrNull() ?: false
        }
        trimUriExistsCache()
        exists
    }

    private fun findFolderCoverCached(filePath: String): Uri? {
        return synchronized(folderCoverCache) {
            val cover = folderCoverCache.getOrPut(filePath) {
                val folder = File(filePath).parentFile ?: return@getOrPut null
                if (!folder.exists() || !folder.isDirectory) return@getOrPut null

                val coverNames = listOf(
                    "cover.jpg", "folder.jpg", "cover.png", "folder.png",
                    "album.jpg", "album.png", "cover.webp", "folder.webp"
                )

                for (name in coverNames) {
                    val file = File(folder, name)
                    if (file.exists()) {
                        return@getOrPut Uri.fromFile(file)
                    }
                }

                return@getOrPut null
            }
            trimFolderCoverCache()
            cover
        }
    }

    private fun trimUriExistsCache() {
        while (uriExistsCache.size > MAX_URI_EXISTS_CACHE) {
            uriExistsCache.keys.firstOrNull()?.let { uriExistsCache.remove(it) } ?: break
        }
    }

    private fun trimFolderCoverCache() {
        while (folderCoverCache.size > MAX_FOLDER_COVER_CACHE) {
            folderCoverCache.keys.firstOrNull()?.let { folderCoverCache.remove(it) } ?: break
        }
    }

    private fun rememberResolution(filePath: String, uri: Uri?) {
        synchronized(noCoverPaths) {
            if (uri == null) {
                noCoverPaths[filePath] = Unit
                while (noCoverPaths.size > MAX_NO_COVER_CACHE) {
                    val eldest = noCoverPaths.keys.firstOrNull() ?: break
                    noCoverPaths.remove(eldest)
                }
            } else {
                noCoverPaths.remove(filePath)
            }
        }
    }

    fun getMediaStoreUri(albumId: Long): Uri? {
        if (albumId <= 0) return null
        val uri = ContentUris.withAppendedId(MEDIA_STORE_ALBUM_ART_URI, albumId)
        return if (uriExistsCached(uri)) uri else null
    }

    /**
     * Extracts embedded cover art from audio file using MediaMetadataRetriever.
     * Creates a temporary file in app's cache directory for Coil to load.
     * Uses LRU caching to avoid repeated extraction.
     * Generates content:// URI via FileProvider for better Android compatibility.
     */
    private fun extractEmbeddedCoverArt(filePath: String): Uri? {
        // Check cache first
        synchronized(embeddedCoverCache) {
            embeddedCoverCache[filePath]?.let { cached ->
                if (cached.file.exists()) {
                    return cached.uri
                }
                // Cache hit but file deleted, remove from cache
                embeddedCoverCache.remove(filePath)
            }
        }

        return try {
            val retriever = android.media.MediaMetadataRetriever()
            try {
                retriever.setDataSource(filePath)
                val artBytes = retriever.embeddedPicture
                if (artBytes != null && artBytes.isNotEmpty()) {
                    // Save to cache directory with hash-based filename (stable)
                    // Stable filename ensures consistent URI across sessions and
                    // different scenes, enabling Coil memory cache sharing.
                    // When cover is edited, invalidateFilePath() clears the cache
                    // and the file will be overwritten on next extraction.
                    val hash = java.security.MessageDigest.getInstance("SHA-256")
                        .digest(artBytes)
                        .joinToString("") { "%02x".format(it) }
                    val cacheFile = File(coverCacheDir, "${hash}.jpg")
                    // Only write if file doesn't exist to avoid race conditions
                    // with Coil potentially reading the file. Same hash means
                    // identical content, so reuse is safe.
                    if (!cacheFile.exists()) {
                        cacheFile.writeBytes(artBytes)
                    }
                    
                    // Use FileProvider to generate content:// URI
                    val uri = FileProvider.getUriForFile(
                        context,
                        "${context.packageName}.fileprovider",
                        cacheFile
                    )
                    synchronized(embeddedCoverCache) {
                        embeddedCoverCache[filePath] = CachedEmbeddedCover(uri = uri, file = cacheFile)
                        trimEmbeddedCoverCache()
                    }
                    uri
                } else {
                    null
                }
            } finally {
                retriever.release()
            }
        } catch (e: Exception) {
            Timber.w("Failed to extract embedded cover art from: $filePath", e)
            null
        }
    }
    
    companion object {
        /** FileProvider URI plus the real cache file it serves; existence checks use [file]. */
        private data class CachedEmbeddedCover(val uri: Uri, val file: File)

        // Sized for 10k+ track libraries: these caches hold only booleans / Uri
        // references (no decoded bytes), so large capacities are cheap and stop
        // repeated MediaMetadataRetriever extraction while scrolling a big grid.
        private const val MAX_URI_EXISTS_CACHE = 5000
        private const val MAX_FOLDER_COVER_CACHE = 5000
        private const val MAX_EMBEDDED_COVER_CACHE = 3000
        private const val MAX_ALBUM_ART_BY_PATH_CACHE = 5000
        private const val MAX_NO_COVER_CACHE = 5000

        private val uriExistsCache = LinkedHashMap<Uri, Boolean>(MAX_URI_EXISTS_CACHE, 0.75f, true)
        private val folderCoverCache = LinkedHashMap<String, Uri?>(MAX_FOLDER_COVER_CACHE, 0.75f, true)
        private val embeddedCoverCache =
            LinkedHashMap<String, CachedEmbeddedCover>(MAX_EMBEDDED_COVER_CACHE, 0.75f, true)
        // filePath → MediaStore album-art URI remembered when a row resolved it via getCoverUri.
        private val albumArtUriByPath =
            LinkedHashMap<String, Uri>(MAX_ALBUM_ART_BY_PATH_CACHE, 0.75f, true)
        // filePath → resolved without artwork (negative cache so peekCover can answer None).
        private val noCoverPaths =
            LinkedHashMap<String, Unit>(MAX_NO_COVER_CACHE, 0.75f, true)

        /**
         * Global cache invalidation version counter.
         * Incremented whenever cache is invalidated, used by AlbumArtImage to detect cache changes.
         */
        private val _cacheInvalidationVersion = kotlinx.coroutines.flow.MutableStateFlow(0)
        val cacheInvalidationVersion: kotlinx.coroutines.flow.StateFlow<Int> = _cacheInvalidationVersion

        fun clearCaches() {
            synchronized(uriExistsCache) {
                uriExistsCache.clear()
            }
            synchronized(folderCoverCache) {
                folderCoverCache.clear()
            }
            synchronized(embeddedCoverCache) {
                embeddedCoverCache.clear()
            }
            synchronized(albumArtUriByPath) {
                albumArtUriByPath.clear()
            }
            synchronized(noCoverPaths) {
                noCoverPaths.clear()
            }
            _cacheInvalidationVersion.value++
        }

        fun invalidateAlbumId(albumId: Long) {
            if (albumId <= 0) return
            val uri = ContentUris.withAppendedId(MEDIA_STORE_ALBUM_ART_URI, albumId)
            synchronized(uriExistsCache) {
                uriExistsCache.remove(uri)
            }
            synchronized(albumArtUriByPath) {
                albumArtUriByPath.values.removeAll { it == uri }
            }
            // A negative entry may have been caused by this album having no artwork yet.
            synchronized(noCoverPaths) {
                noCoverPaths.clear()
            }
            _cacheInvalidationVersion.value++
        }

        /**
         * Invalidates embedded cover cache for a specific file path.
         * Call this after editing metadata to force re-extraction of cover art.
         */
        fun invalidateFilePath(filePath: String) {
            synchronized(embeddedCoverCache) {
                embeddedCoverCache.remove(filePath)
            }
            synchronized(noCoverPaths) {
                noCoverPaths.remove(filePath)
            }
            _cacheInvalidationVersion.value++
        }

        private fun trimEmbeddedCoverCache() {
            while (embeddedCoverCache.size > MAX_EMBEDDED_COVER_CACHE) {
                embeddedCoverCache.keys.firstOrNull()?.let { embeddedCoverCache.remove(it) } ?: break
            }
        }
    }
}
