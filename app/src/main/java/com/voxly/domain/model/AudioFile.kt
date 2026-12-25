package com.voxly.domain.model

import android.net.Uri
import androidx.compose.runtime.Immutable
import com.voxly.core.util.Constants
import com.voxly.core.util.MEDIA_STORE_ALBUM_ART_URI
import com.voxly.core.util.formatGainDb
import kotlinx.collections.immutable.ImmutableList
import java.io.Serializable

/**
 * Domain model representing an audio file with its metadata and replay gain information.
 *
 * NOTE: there is intentionally NO `id` field. The natural identity of a file in
 * this domain is its filesystem `path`. The previous `id: String` was generated
 * inconsistently across the codebase (MediaStore `_ID` at scan time, `path.hashCode()`
 * after the first save) which caused cross-workspace cache collisions once two
 * working directories happened to contain the same song at different paths.
 * See lesson.md #24 + #25.
 */
@Immutable
data class AudioFile(
    val path: String,
    val name: String,
    val size: Long,
    val duration: Long,
    val format: AudioFormat,
    val mimeType: String? = null,
    val bitrate: Int,
    val sampleRate: Int,
    val channels: Int,
    val metadata: AudioMetadata,
    val replayGainInfo: ReplayGainInfo? = null,
    val mediaStoreAlbumId: Long? = null,
    val mediaStoreArtistId: Long? = null,
    private val metadataStoreAlbumId: Long = 0,
    val dateAdded: Long = 0
) {

    /**
     * Returns the album art URI for fast thumbnail loading via MediaStore.
     * Use this with Coil/Glide for efficient image loading without file parsing.
     *
     * Only available when the album is a real tag ([coverAlbumId]); files without an
     * album tag would otherwise borrow the folder-name-derived album artwork.
     *
     * @return Uri for album art, or null if no album ID available
     */
    fun getAlbumArtUri(): Uri? {
        return coverAlbumId?.let { albumId ->
            Uri.withAppendedPath(MEDIA_STORE_ALBUM_ART_URI, albumId.toString())
        }
    }

    /**
     * MediaStore album id that may be used as a cover source.
     *
     * MediaStore synthesizes `ALBUM` (and therefore groups the album) from the parent
     * folder name for files without an album tag, so its album artwork is shared by
     * unrelated songs. Only trust the album id when the album is a real tag; otherwise
     * cover resolution must fall back to the folder cover / embedded picture.
     */
    val coverAlbumId: Long?
        get() = mediaStoreAlbumId?.takeIf { it > 0 && !metadata.album.isNullOrBlank() }

    /**
     * Returns a human-readable duration string.
     */
    fun getFormattedDuration(): String {
        val hours = duration / Constants.MS_PER_HOUR
        val minutes = (duration % Constants.MS_PER_HOUR) / Constants.MS_PER_MINUTE
        val seconds = (duration % Constants.MS_PER_MINUTE) / Constants.MS_PER_SECOND

        return if (hours > 0) {
            String.format("%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format("%d:%02d", minutes, seconds)
        }
    }

    /**
     * Returns a human-readable file size string.
     */
    fun getFormattedSize(): String {
        return when {
            size >= 1_000_000_000 -> String.format("%.2f GB", size / 1_000_000_000.0)
            size >= 1_000_000 -> String.format("%.2f MB", size / 1_000_000.0)
            size >= 1_000 -> String.format("%.2f KB", size / 1_000.0)
            else -> "$size B"
        }
    }
}

/**
 * Domain model representing audio metadata (ID3 tags, etc.).
 */
@Immutable
data class AudioMetadata(
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val albumArtist: String? = null,
    val year: String? = null,
    val genre: String? = null,
    val trackNumber: Int? = null,
    val totalTracks: Int? = null,
    val discNumber: Int? = null,
    val totalDiscs: Int? = null,
    val composer: String? = null,
    val lyricist: String? = null,
    val conductor: String? = null,
    val originalArtist: String? = null,
    val comment: String? = null,
    val lyrics: String? = null,
    val albumArt: ByteArray? = null,
    val customFields: Map<String, String> = emptyMap()
) : Serializable {
    /**
     * Returns a display-friendly title, falling back to filename if title is empty.
     */
    fun getDisplayTitle(fileName: String): String {
        return title?.takeIf { it.isNotBlank() } ?: fileName.substringBeforeLast(".")
    }

    /**
     * Returns a formatted track string (e.g., "3/12").
     */
    fun getFormattedTrackNumber(): String {
        return when {
            trackNumber != null && totalTracks != null -> "$trackNumber/$totalTracks"
            trackNumber != null -> trackNumber.toString()
            else -> ""
        }
    }

    /**
     * Returns a formatted disc string (e.g., "1/2").
     */
    fun getFormattedDiscNumber(): String {
        return when {
            discNumber != null && totalDiscs != null -> "$discNumber/$totalDiscs"
            discNumber != null -> discNumber.toString()
            else -> ""
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false

        other as AudioMetadata

        if (title != other.title) return false
        if (artist != other.artist) return false
        if (album != other.album) return false
        if (albumArtist != other.albumArtist) return false
        if (year != other.year) return false
        if (genre != other.genre) return false
        if (trackNumber != other.trackNumber) return false
        if (totalTracks != other.totalTracks) return false
        if (discNumber != other.discNumber) return false
        if (totalDiscs != other.totalDiscs) return false
        if (composer != other.composer) return false
        if (lyricist != other.lyricist) return false
        if (conductor != other.conductor) return false
        if (originalArtist != other.originalArtist) return false
        if (comment != other.comment) return false
        if (lyrics != other.lyrics) return false
        if (!albumArt.contentEquals(other.albumArt)) return false
        if (customFields != other.customFields) return false

        return true
    }

    override fun hashCode(): Int {
        var result = title?.hashCode() ?: 0
        result = 31 * result + (artist?.hashCode() ?: 0)
        result = 31 * result + (album?.hashCode() ?: 0)
        result = 31 * result + (albumArtist?.hashCode() ?: 0)
        result = 31 * result + (year?.hashCode() ?: 0)
        result = 31 * result + (genre?.hashCode() ?: 0)
        result = 31 * result + (trackNumber ?: 0)
        result = 31 * result + (totalTracks ?: 0)
        result = 31 * result + (discNumber ?: 0)
        result = 31 * result + (totalDiscs ?: 0)
        result = 31 * result + (composer?.hashCode() ?: 0)
        result = 31 * result + (lyricist?.hashCode() ?: 0)
        result = 31 * result + (conductor?.hashCode() ?: 0)
        result = 31 * result + (originalArtist?.hashCode() ?: 0)
        result = 31 * result + (comment?.hashCode() ?: 0)
        result = 31 * result + (lyrics?.hashCode() ?: 0)
        result = 31 * result + albumArt.contentHashCode()
        result = 31 * result + customFields.hashCode()
        return result
    }
}

/**
 * Domain model representing ReplayGain information.
 * Supports both ReplayGain 1.0 (gain/peak) and 2.0 (loudness/range/reference).
 */
@Immutable
data class ReplayGainInfo(
    val trackGain: Float = 0f,
    val trackPeak: Float = 0f,
    val albumGain: Float? = null,
    val albumPeak: Float? = null,
    val truePeak: Float? = null,
    // ReplayGain 2.0 fields (EBU R128)
    val trackLoudness: Float? = null,
    val albumLoudness: Float? = null,
    val trackRange: Float? = null,
    val albumRange: Float? = null,
    val referenceLoudness: Float = -18f
) {
    /**
     * Returns track gain in dB format.
     */
    fun getFormattedTrackGain(): String {
        return formatGainDb(trackGain)
    }

    /**
     * Returns album gain in dB format.
     */
    fun getFormattedAlbumGain(): String {
        return albumGain?.let { formatGainDb(it) } ?: "N/A"
    }

    /**
     * Returns track peak as a percentage.
     */
    fun getFormattedTrackPeak(): String {
        return String.format("%.4f", trackPeak)
    }
    
    /**
     * Returns true peak as a percentage.
     */
    fun getFormattedTruePeak(): String {
        return truePeak?.let { String.format("%.4f", it) } ?: "N/A"
    }

    /**
     * Returns track loudness in LUFS format.
     */
    fun getFormattedTrackLoudness(): String {
        return trackLoudness?.let { String.format("%.2f LUFS", it) } ?: "N/A"
    }

    /**
     * Returns album loudness in LUFS format.
     */
    fun getFormattedAlbumLoudness(): String {
        return albumLoudness?.let { String.format("%.2f LUFS", it) } ?: "N/A"
    }

    /**
     * Returns track loudness range in LU format.
     */
    fun getFormattedTrackRange(): String {
        return trackRange?.let { String.format("%.2f LU", it) } ?: "N/A"
    }

    /**
     * Returns album loudness range in LU format.
     */
    fun getFormattedAlbumRange(): String {
        return albumRange?.let { String.format("%.2f LU", it) } ?: "N/A"
    }
}

/**
 * Domain model representing a group of audio files by album.
 */
@Immutable
data class AlbumGroup(
    val name: String,
    val albumArtist: String?,
    val files: ImmutableList<AudioFile>,
    /** Precomputed name collation key from SortUtil.sortKey — deterministic f(name), set once at group build. */
    val sortKey: String,
    val coverPath: String? = null,
    val year: Int? = null
)

/**
 * Domain model representing a group of audio files by artist.
 */
@Immutable
data class ArtistGroup(
    val name: String,
    val albums: ImmutableList<String>,
    val files: ImmutableList<AudioFile>,
    val coverPath: String? = null
)

/**
 * Enum representing root tab selection in file browser.
 */
enum class RootTab {
    DIRECTORIES,
    ALL
}

/**
 * Enum representing audio file formats.
 */
enum class AudioFormat(val extensions: List<String>, val displayName: String) {
    MP3(listOf("mp3"), "MP3"),
    FLAC(listOf("flac"), "FLAC"),
    OGG(listOf("ogg", "oga"), "OGG Vorbis"),
    M4A(listOf("m4a", "mp4"), "M4A (AAC)"),
    WMA(listOf("wma"), "Windows Media Audio"),
    WAV(listOf("wav"), "WAV"),
    APE(listOf("ape"), "APE"),
    WavPack(listOf("wv"), "WavPack"),
    OPUS(listOf("opus"), "Opus"),
    OTHER(listOf(), "Unknown");

    companion object {
        fun fromExtension(extension: String): AudioFormat {
            return entries.find { it.extensions.contains(extension.lowercase()) } ?: OTHER
        }
    }
}

/**
 * Constants for MediaStore track parsing.
 */
private object MediaStoreConstants {
    const val TRACK_OFFSET = 1000
    const val MAX_NORMALIZED_TRACK = 999
    const val MIN_CORRUPTED_TRACK = 1000
    const val MAX_CORRUPTED_TRACK = 10000
}

fun parseMediaStoreTrackField(value: Int): Pair<Int?, Int?> {
    if (value <= 0) return Pair(null, null)

    var trackNumber = value and 0xFFFF
    val totalTracks = (value shr 16) and 0xFFFF

    if (trackNumber in MediaStoreConstants.MIN_CORRUPTED_TRACK until MediaStoreConstants.MAX_CORRUPTED_TRACK) {
        val normalized = trackNumber - MediaStoreConstants.TRACK_OFFSET
        if (normalized in 1..MediaStoreConstants.MAX_NORMALIZED_TRACK) {
            trackNumber = normalized
        }
    }

    return Pair(
        if (trackNumber > 0) trackNumber else null,
        if (totalTracks > 0) totalTracks else null
    )
}
