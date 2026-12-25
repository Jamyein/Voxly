package com.voxly.domain.model

import androidx.compose.runtime.Immutable

sealed class CacheChange {
    abstract val timestamp: Long

    data class FileUpdated(
        val filePath: String,
        val albumKey: String?,
        override val timestamp: Long = System.currentTimeMillis()
    ) : CacheChange()

    data class FileDeleted(
        val filePath: String,
        val albumKey: String?,
        override val timestamp: Long = System.currentTimeMillis()
    ) : CacheChange()

    data class FilesBatchUpdated(
        val filePaths: List<String>,
        val albumKeys: Set<String>,
        override val timestamp: Long = System.currentTimeMillis()
    ) : CacheChange()

    data class FullRefresh(
        override val timestamp: Long = System.currentTimeMillis()
    ) : CacheChange()
}

@Immutable
object CacheChangeKeys {
    /**
     * Album key for files without a real album tag. Every such file belongs to the
     * single "Unknown album" group instead of falling back to MediaStore's
     * folder-name-derived album.
     */
    const val UNKNOWN_ALBUM_KEY = "unknown"

    /**
     * Album identity key: the album name together with the album-artist tag.
     *
     * The MediaStore album id is deliberately not part of the key — it can be
     * shared by same-name albums with different album artists, which merged
     * them into one row. Album artist is taken as tagged, with no fallback to
     * the track artist: a fallback would split an untagged compilation into one
     * "album" per track artist, while a blank tag groups by album name alone.
     */
    fun albumKey(albumName: String?, albumArtist: String?): String {
        val name = albumName?.trim().orEmpty()
        if (name.isEmpty()) return UNKNOWN_ALBUM_KEY
        return "str:$name|${albumArtist?.trim().orEmpty()}"
    }

    fun extractAlbumKey(file: AudioFile): String =
        albumKey(file.metadata.album, file.metadata.albumArtist)

    fun extractArtistKey(file: AudioFile): String? {
        val effectiveArtistId = file.mediaStoreArtistId?.takeIf { it > 0 }
        val effectiveArtistName = file.metadata.artist?.takeIf { it.isNotBlank() }

        return when {
            effectiveArtistId != null && effectiveArtistName != null -> "id:$effectiveArtistId"
            effectiveArtistName != null -> effectiveArtistName
            else -> null
        }
    }

    /**
     * Artist group keys for a file — mirrors the full-build split in
     * AlbumArtistAggregator so incremental single-file updates produce exactly
     * the same groups as a rebuild. Keys are always name-based: split by
     * [separators] when provided, otherwise the raw artist name. The MediaStore
     * artist id is never a group key (it only refines the display name).
     */
    fun extractArtistKeysWithSeparators(file: AudioFile, separators: Set<String>): List<String> {
        val artistName = file.metadata.artist?.takeIf { it.isNotBlank() } ?: return emptyList()

        if (separators.isEmpty()) {
            return listOf(artistName)
        }

        val regex = separators.sortedByDescending { it.length }
            .joinToString("|") { Regex.escape(it) }

        return artistName.split(Regex(regex))
            .map { it.trim() }
            .filter { it.isNotBlank() }
    }
}