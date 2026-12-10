package com.voxly.presentation.screens.album

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.voxly.R
import com.voxly.core.util.SortUtil
import com.voxly.data.local.AlbumSortOption
import com.voxly.domain.model.AlbumGroup

/**
 * Localized display name for an album group.
 *
 * Groups without a real album tag carry an empty name (see CacheChangeKeys.UNKNOWN_ALBUM_KEY)
 * so the label follows the current locale instead of freezing a translated string into the
 * persisted aggregate snapshot.
 */
@Composable
fun albumDisplayName(name: String): String =
    if (name.isBlank()) stringResource(R.string.unknown_album) else name

private val YEAR_REGEX = Regex("""\d{4}""")

/**
 * Data class representing a group of albums by year.
 */
data class YearGroup(
    val year: Int,
    val albums: List<AlbumGroup>
)

/**
 * Gets the display year for an album.
 * Prefers the pre-computed album.year (from TagLib via aggregator).
 * Falls back to re-extracting from files if not available.
 */
fun getAlbumDisplayYear(album: AlbumGroup): Int? {
    return album.year ?: albumDisplayYearInt(album)
}

/**
 * Extracts a 4-digit year from the album metadata.
 */
fun albumDisplayYearInt(album: AlbumGroup): Int? {
    return album.files
        .mapNotNull { audioFile -> extractYear(audioFile.metadata.year) }
        .maxOrNull()
}

/**
 * Gets the display year string for an album.
 */
fun getAlbumDisplayYearString(album: AlbumGroup): String? {
    return album.year?.toString()
        ?: album.files.mapNotNull { it.metadata.year }.maxOrNull()
}

/**
 * Creates a stable key for an album group.
 */
fun albumStableKey(album: AlbumGroup): String {
    val representativePath = album.files.firstOrNull()?.path.orEmpty()
    return "${album.name}|${album.albumArtist.orEmpty()}|$representativePath"
}

/**
 * Extracts a 4-digit year from a string.
 */
fun extractYear(rawYear: String?): Int? {
    val normalized = rawYear?.trim().orEmpty()
    if (normalized.isEmpty()) return null
    return YEAR_REGEX.find(normalized)?.value?.toIntOrNull()
}

/**
 * Applies sorting to album groups.
 * For YEAR_DESC sort, uses file metadata calculation (cache integration would require suspend).
 */
fun applyAlbumSort(
    albums: List<AlbumGroup>,
    sortOption: AlbumSortOption
): List<AlbumGroup> {
    return when (sortOption) {
        AlbumSortOption.NAME_ASC -> albums.sortedWith(
            compareBy { SortUtil.toSortablePinyin(it.name) }
        )
        AlbumSortOption.TRACK_COUNT_DESC -> albums.sortedByDescending { it.files.size }
        AlbumSortOption.YEAR_DESC -> albums.sortedByDescending { album ->
            album.year ?: album.files.mapNotNull { audioFile ->
                audioFile.metadata.year
                    ?.let { YEAR_REGEX.find(it)?.value }
                    ?.toIntOrNull()
            }.maxOrNull() ?: Int.MIN_VALUE
        }
    }
}

/**
 * Formats sample rate for display.
 * Examples: 44100 -> "44.1 kHz", 96000 -> "96 kHz"
 */
fun formatSampleRate(sampleRateHz: Int): String {
    return when {
        sampleRateHz >= 1000000 -> "${sampleRateHz / 1000000} MHz"
        sampleRateHz >= 1000 -> {
            val khz = sampleRateHz / 1000.0
            if (khz == khz.toInt().toDouble()) {
                "${khz.toInt()} kHz"
            } else {
                "%.1f kHz".format(khz)
            }
        }
        sampleRateHz > 0 -> "$sampleRateHz Hz"
        else -> ""
    }
}

/**
 * Formats bitrate for display.
 * Examples: 320 -> "320 kbps", 1411 -> "1,411 kbps"
 */
fun formatBitrate(bitrateKbps: Int): String {
    return when {
        bitrateKbps >= 1000 -> "%,d kbps".format(bitrateKbps)
        bitrateKbps > 0 -> "$bitrateKbps kbps"
        else -> ""
    }
}

/**
 * Gets the label resource ID for an AlbumSortOption.
 */
fun AlbumSortOption.labelResId(): Int = when (this) {
    AlbumSortOption.NAME_ASC -> R.string.album_sort_name_asc
    AlbumSortOption.TRACK_COUNT_DESC -> R.string.album_sort_track_count_desc
    AlbumSortOption.YEAR_DESC -> R.string.album_sort_year_desc
}
