package com.voxly.domain.util

import com.voxly.domain.repository.OnlineLyricsResult
import com.voxly.domain.repository.OnlineRecording
import com.voxly.domain.repository.OnlineRelease
import com.voxly.domain.repository.OnlineSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class OnlineSearchSorterTest {

    private val sourcePriority = listOf("MusicBrainz", "iTunes", "NetEase", "QQ_Music")

    // region basic tests

    @Test
    fun `sortRecordings - empty list returns empty`() {
        val result = OnlineSearchSorter.sortRecordings(
            recordings = emptyList(),
            title = "Test",
            artist = "Artist",
            sourcePriority = sourcePriority
        )
        assertTrue(result.isEmpty())
    }

    @Test
    fun `sortLyrics - empty list returns empty`() {
        val result = OnlineSearchSorter.sortLyrics(
            lyrics = emptyList(),
            title = "Test",
            artist = "Artist",
            sourcePriority = sourcePriority
        )
        assertTrue(result.isEmpty())
    }

    // endregion

    // region relevance tiers vs source priority

    @Test
    fun `strong match - exact title and artist follows source priority`() {
        val recordings = listOf(
            createRecording("Test Song", "Artist A", OnlineSource.ITUNES),
            createRecording("Test Song", "Artist A", OnlineSource.MUSICBRAINZ)
        )

        val result = OnlineSearchSorter.sortRecordings(
            recordings = recordings,
            title = "Test Song",
            artist = "Artist A",
            sourcePriority = sourcePriority
        )

        assertEquals(OnlineSource.MUSICBRAINZ, result[0].source)
        assertEquals(OnlineSource.ITUNES, result[1].source)
    }

    @Test
    fun `strong match - unknown source ranked below configured sources on tie`() {
        val recordings = listOf(
            createRecording("Exact Match", "Artist", OnlineSource.UNKNOWN),
            createRecording("Exact Match", "Artist", OnlineSource.QQ_MUSIC)
        )

        val result = OnlineSearchSorter.sortRecordings(
            recordings = recordings,
            title = "Exact Match",
            artist = "Artist",
            sourcePriority = sourcePriority
        )

        assertEquals(OnlineSource.QQ_MUSIC, result[0].source)
        assertEquals(OnlineSource.UNKNOWN, result[1].source)
    }

    @Test
    fun `priority cannot promote a prefix match above an exact match`() {
        val recordings = listOf(
            createRecording("Target Song (Live)", "Target Artist", OnlineSource.MUSICBRAINZ),
            createRecording("Target Song", "Target Artist", OnlineSource.QQ_MUSIC)
        )

        val result = OnlineSearchSorter.sortRecordings(
            recordings = recordings,
            title = "Target Song",
            artist = "Target Artist",
            sourcePriority = sourcePriority
        )

        assertEquals("Target Song", result[0].title)
    }

    @Test
    fun `source priority decides within the good tier`() {
        val recordings = listOf(
            createRecording("Target Song Live", "Target Artist", OnlineSource.QQ_MUSIC),
            createRecording("Target Song Extended", "Target Artist", OnlineSource.MUSICBRAINZ)
        )

        val result = OnlineSearchSorter.sortRecordings(
            recordings = recordings,
            title = "Target Song",
            artist = "Target Artist",
            sourcePriority = sourcePriority
        )

        assertEquals(OnlineSource.MUSICBRAINZ, result[0].source)
    }

    @Test
    fun `exact title with wrong artist is only a possible match`() {
        val recordings = listOf(
            createRecording("Target Song", "Wrong Artist", OnlineSource.MUSICBRAINZ),
            createRecording("Target Song", "Target Artist", OnlineSource.QQ_MUSIC)
        )

        val result = OnlineSearchSorter.sortRecordings(
            recordings = recordings,
            title = "Target Song",
            artist = "Target Artist",
            sourcePriority = sourcePriority
        )

        assertEquals(OnlineSource.QQ_MUSIC, result[0].source)
    }

    @Test
    fun `prefix title with exact artist beats exact title with wrong artist`() {
        val recordings = listOf(
            createRecording("Target Song", "Wrong Artist", OnlineSource.MUSICBRAINZ),
            createRecording("Target Song Live", "Target Artist", OnlineSource.QQ_MUSIC)
        )

        val result = OnlineSearchSorter.sortRecordings(
            recordings = recordings,
            title = "Target Song",
            artist = "Target Artist",
            sourcePriority = sourcePriority
        )

        assertEquals(OnlineSource.QQ_MUSIC, result[0].source)
    }

    @Test
    fun `exact title with wrong album is good but not strong`() {
        val releases = listOf(
            createRelease("Target Song", "Wrong Album", "Target Artist", OnlineSource.MUSICBRAINZ),
            createRelease("Target Song", "Target Album", "Target Artist", OnlineSource.QQ_MUSIC)
        )

        val result = OnlineSearchSorter.sortReleases(
            releases = releases,
            title = "Target Song",
            artist = "Target Artist",
            album = "Target Album",
            sourcePriority = sourcePriority
        )

        assertEquals(OnlineSource.QQ_MUSIC, result[0].source)
    }

    @Test
    fun `all three exact fields beat a mismatched album despite source priority`() {
        val releases = listOf(
            createRelease("Target Song", "Wrong Album", "Target Artist", OnlineSource.MUSICBRAINZ),
            createRelease("Target Song", "Target Album", "Target Artist", OnlineSource.QQ_MUSIC)
        )

        val result = OnlineSearchSorter.sortReleases(
            releases = releases,
            title = "Target Song",
            artist = "Target Artist",
            album = "Target Album",
            sourcePriority = sourcePriority
        )

        assertEquals(OnlineSource.QQ_MUSIC, result[0].source)
    }

    @Test
    fun `title mismatch is unrelated even when artist and album are exact`() {
        val releases = listOf(
            createRelease("Target Song", "Wrong Album", "Wrong Artist", OnlineSource.QQ_MUSIC),
            createRelease("Wrong Song", "Target Album", "Target Artist", OnlineSource.MUSICBRAINZ)
        )

        val result = OnlineSearchSorter.sortReleases(
            releases = releases,
            title = "Target Song",
            artist = "Target Artist",
            album = "Target Album",
            sourcePriority = sourcePriority
        )

        // Exact title with a contradictory artist is still "possible"; a wrong title is unrelated.
        assertEquals(OnlineSource.QQ_MUSIC, result[0].source)
    }

    @Test
    fun `title prefix with exact artist and album beats exact title with wrong artist and album`() {
        val releases = listOf(
            createRelease("Target Song", "Wrong Album", "Wrong Artist", OnlineSource.MUSICBRAINZ),
            createRelease("Target Song Live", "Target Album", "Target Artist", OnlineSource.QQ_MUSIC)
        )

        val result = OnlineSearchSorter.sortReleases(
            releases = releases,
            title = "Target Song",
            artist = "Target Artist",
            album = "Target Album",
            sourcePriority = sourcePriority
        )

        assertEquals(OnlineSource.QQ_MUSIC, result[0].source)
    }

    // endregion

    // region missing fields are unknown, not contradictions

    @Test
    fun `missing album does not demote a strong match`() {
        val releases = listOf(
            createRelease("Target Song", null, "Target Artist", OnlineSource.MUSICBRAINZ),
            createRelease("Target Song", "Target Album", "Target Artist", OnlineSource.QQ_MUSIC)
        )

        val result = OnlineSearchSorter.sortReleases(
            releases = releases,
            title = "Target Song",
            artist = "Target Artist",
            album = "Target Album",
            sourcePriority = sourcePriority
        )

        // Both are strong matches; the preferred source wins instead of the one with more fields.
        assertEquals(OnlineSource.MUSICBRAINZ, result[0].source)
    }

    @Test
    fun `missing artist does not break a strong match`() {
        val recordings = listOf(
            createRecording("Target Song", "", OnlineSource.MUSICBRAINZ),
            createRecording("Target Song", "Target Artist", OnlineSource.QQ_MUSIC)
        )

        val result = OnlineSearchSorter.sortRecordings(
            recordings = recordings,
            title = "Target Song",
            artist = "Target Artist",
            sourcePriority = sourcePriority
        )

        assertEquals(OnlineSource.MUSICBRAINZ, result[0].source)
    }

    // endregion

    // region text matching

    @Test
    fun `punctuation and traditional differences count as exact matches`() {
        val recordings = listOf(
            createRecording("愛情-Song（Live）", "Artist", OnlineSource.QQ_MUSIC),
            createRecording("爱情 song live", "Artist", OnlineSource.MUSICBRAINZ)
        )

        val result = OnlineSearchSorter.sortRecordings(
            recordings = recordings,
            title = "爱情 song live",
            artist = "Artist",
            sourcePriority = listOf("QQ_Music", "MusicBrainz")
        )

        assertEquals("愛情-Song（Live）", result[0].title)
    }

    @Test
    fun `title containing the query in the middle is only a possible match`() {
        val recordings = listOf(
            createRecording("The Target Song Live", "Target Artist", OnlineSource.MUSICBRAINZ),
            createRecording("Target Song Extended", "Target Artist", OnlineSource.QQ_MUSIC)
        )

        val result = OnlineSearchSorter.sortRecordings(
            recordings = recordings,
            title = "Target Song",
            artist = "Target Artist",
            sourcePriority = sourcePriority
        )

        assertEquals("Target Song Extended", result[0].title)
    }

    @Test
    fun `typo title is unrelated and loses to a real match`() {
        val recordings = listOf(
            createRecording("Targat Song", "Target Artist", OnlineSource.MUSICBRAINZ),
            createRecording("Target Song", "Target Artist", OnlineSource.QQ_MUSIC)
        )

        val result = OnlineSearchSorter.sortRecordings(
            recordings = recordings,
            title = "Target Song",
            artist = "Target Artist",
            sourcePriority = sourcePriority
        )

        assertEquals("Target Song", result[0].title)
    }

    @Test
    fun `unrelated title stays below a possible match even with exact artist`() {
        val recordings = listOf(
            createRecording("Wrong Title", "Target Artist", OnlineSource.MUSICBRAINZ),
            createRecording("Target Song", "Wrong Artist", OnlineSource.QQ_MUSIC)
        )

        val result = OnlineSearchSorter.sortRecordings(
            recordings = recordings,
            title = "Target Song",
            artist = "Target Artist",
            sourcePriority = sourcePriority
        )

        assertEquals("Target Song", result[0].title)
    }

    @Test
    fun `sortReleases - uses songTitle for matching`() {
        val releases = listOf(
            createRelease(songTitle = "Target Song", albumTitle = "Album", artist = "Artist", source = OnlineSource.MUSICBRAINZ),
            createRelease(songTitle = null, albumTitle = "Target Song", artist = "Artist", source = OnlineSource.ITUNES)
        )

        val result = OnlineSearchSorter.sortReleases(
            releases = releases,
            title = "Target Song",
            artist = "Artist",
            sourcePriority = sourcePriority
        )

        assertEquals("Target Song", result[0].songTitle)
    }

    @Test
    fun `sortReleases - falls back to albumTitle then title`() {
        val releases = listOf(
            createRelease(songTitle = null, albumTitle = null, title = "Fallback Title", artist = "Artist", source = OnlineSource.MUSICBRAINZ)
        )

        val result = OnlineSearchSorter.sortReleases(
            releases = releases,
            title = "Fallback Title",
            artist = "Artist",
            sourcePriority = sourcePriority
        )

        assertEquals(1, result.size)
        assertEquals("Fallback Title", result[0].title)
    }

    // endregion

    // region artist + album searches (no title query)

    @Test
    fun `metadata - both artist and album exact is strong and follows priority`() {
        val releases = listOf(
            createRelease(null, "Target Album", "Target Artist", OnlineSource.QQ_MUSIC),
            createRelease(null, "Target Album", "Target Artist", OnlineSource.MUSICBRAINZ)
        )

        val result = OnlineSearchSorter.sortReleases(
            releases = releases,
            title = "",
            artist = "Target Artist",
            album = "Target Album",
            sourcePriority = sourcePriority
        )

        assertEquals(OnlineSource.MUSICBRAINZ, result[0].source)
    }

    @Test
    fun `metadata - album prefix with exact artist is good and loses to both exact`() {
        val releases = listOf(
            createRelease(null, "Target Album Live", "Target Artist", OnlineSource.MUSICBRAINZ),
            createRelease(null, "Target Album", "Target Artist", OnlineSource.QQ_MUSIC)
        )

        val result = OnlineSearchSorter.sortReleases(
            releases = releases,
            title = "",
            artist = "Target Artist",
            album = "Target Album",
            sourcePriority = sourcePriority
        )

        assertEquals(OnlineSource.QQ_MUSIC, result[0].source)
    }

    @Test
    fun `metadata - exact artist with wrong album is only possible`() {
        val releases = listOf(
            createRelease(null, "Wrong Album", "Target Artist", OnlineSource.MUSICBRAINZ),
            createRelease(null, "Target Album", "Target Artist", OnlineSource.QQ_MUSIC)
        )

        val result = OnlineSearchSorter.sortReleases(
            releases = releases,
            title = "",
            artist = "Target Artist",
            album = "Target Album",
            sourcePriority = sourcePriority
        )

        assertEquals(OnlineSource.QQ_MUSIC, result[0].source)
    }

    // endregion

    // region completeness and deterministic fallback

    @Test
    fun `completeness breaks ties within the same source and tier`() {
        val sparse = createRelease(
            "Target Song", null, "Target Artist", OnlineSource.QQ_MUSIC,
            id = "qq-sparse"
        )
        val rich = createRelease(
            "Target Song", "Target Album", "Target Artist", OnlineSource.QQ_MUSIC,
            id = "qq-rich",
            year = 2003,
            coverArtUrl = "https://example.com/cover.jpg",
            trackNumber = 1,
            recordLabel = "Label",
            genre = "Pop"
        )

        val result = OnlineSearchSorter.sortReleases(
            releases = listOf(sparse, rich),
            title = "Target Song",
            artist = "Target Artist",
            sourcePriority = sourcePriority
        )

        assertEquals("qq-rich", result[0].id)
    }

    @Test
    fun `completeness does not override source priority`() {
        val preferredSparse = createRelease(
            "Target Song", null, "Target Artist", OnlineSource.MUSICBRAINZ,
            id = "mb-sparse"
        )
        val completeFallback = createRelease(
            "Target Song", "Target Album", "Target Artist", OnlineSource.QQ_MUSIC,
            id = "qq-rich",
            year = 2003,
            coverArtUrl = "https://example.com/cover.jpg",
            trackNumber = 1,
            recordLabel = "Label",
            genre = "Pop"
        )

        val result = OnlineSearchSorter.sortReleases(
            releases = listOf(completeFallback, preferredSparse),
            title = "Target Song",
            artist = "Target Artist",
            sourcePriority = sourcePriority
        )

        assertEquals("mb-sparse", result[0].id)
    }

    @Test
    fun `recording completeness breaks ties within the same source and tier`() {
        val sparse = createRecording(
            "Target Song", "Target Artist", OnlineSource.QQ_MUSIC,
            id = "qq-sparse"
        )
        val rich = createRecording(
            "Target Song", "Target Artist", OnlineSource.QQ_MUSIC,
            id = "qq-rich",
            album = "Target Album",
            year = 2003,
            coverArtUrl = "https://example.com/cover.jpg"
        )

        val result = OnlineSearchSorter.sortRecordings(
            recordings = listOf(sparse, rich),
            title = "Target Song",
            artist = "Target Artist",
            sourcePriority = sourcePriority
        )

        assertEquals("qq-rich", result[0].id)
    }

    @Test
    fun `identical candidates are ordered deterministically by stable key regardless of arrival order`() {
        val first = createRecording("Target Song", "Artist", OnlineSource.MUSICBRAINZ, id = "b")
        val second = createRecording("Target Song", "Artist", OnlineSource.MUSICBRAINZ, id = "a")

        val result = OnlineSearchSorter.sortRecordings(
            recordings = listOf(first, second),
            title = "Target Song",
            artist = "Artist",
            sourcePriority = sourcePriority
        )

        assertEquals("a", result[0].id)
        assertEquals("b", result[1].id)
    }

    // endregion

    // region lyrics

    @Test
    fun `sortLyrics - source priority works with normalized names`() {
        val lyrics = listOf(
            createLyrics("Song", "Artist", hasSynced = true, source = "NetEase"),
            createLyrics("Song", "Artist", hasSynced = true, source = "QQ Music")
        )

        val result = OnlineSearchSorter.sortLyrics(
            lyrics = lyrics,
            title = "Song",
            artist = "Artist",
            sourcePriority = listOf("qq_music", "netease")
        )

        assertEquals("QQ Music", result[0].source)
        assertEquals("NetEase", result[1].source)
    }

    @Test
    fun `sortLyrics - unknown lyrics source ranked below known source on tie`() {
        val lyrics = listOf(
            createLyrics("Exact Match", "Artist", hasSynced = true, source = "UnknownSource"),
            createLyrics("Exact Match", "Artist", hasSynced = true, source = "NetEase")
        )

        val result = OnlineSearchSorter.sortLyrics(
            lyrics = lyrics,
            title = "Exact Match",
            artist = "Artist",
            sourcePriority = listOf("netease")
        )

        assertEquals("NetEase", result[0].source)
        assertEquals("UnknownSource", result[1].source)
    }

    @Test
    fun `lyrics - synced lyrics do not affect order`() {
        val lyrics = listOf(
            createLyrics("Song", "Artist", hasSynced = false, source = "MusicBrainz"),
            createLyrics("Song", "Artist", hasSynced = true, source = "MusicBrainz")
        )

        val result = OnlineSearchSorter.sortLyrics(
            lyrics = lyrics,
            title = "Song",
            artist = "Artist",
            sourcePriority = listOf("MusicBrainz")
        )

        assertTrue(!result[0].hasSyncedLyrics)
        assertTrue(result[1].hasSyncedLyrics)
    }

    // endregion

    // region Helper methods

    private fun createRecording(
        title: String,
        artist: String,
        source: OnlineSource,
        id: String = "id-$title-$source",
        album: String? = null,
        year: Int? = null,
        duration: Int? = 180,
        coverArtUrl: String? = null
    ): OnlineRecording {
        return OnlineRecording(
            id = id,
            title = title,
            artist = artist,
            album = album,
            duration = duration,
            releaseId = "release-$title",
            source = source,
            coverArtUrl = coverArtUrl,
            year = year
        )
    }

    private fun createRelease(
        songTitle: String?,
        albumTitle: String?,
        artist: String,
        source: OnlineSource,
        title: String = albumTitle ?: songTitle ?: "Unknown",
        id: String = "id-$title-$source",
        year: Int? = null,
        coverArtUrl: String? = null,
        trackNumber: Int? = null,
        recordLabel: String? = null,
        genre: String? = null
    ): OnlineRelease {
        return OnlineRelease(
            id = id,
            title = title,
            artist = artist,
            year = year,
            format = null,
            trackCount = null,
            coverArtUrl = coverArtUrl,
            albumTitle = albumTitle,
            songTitle = songTitle,
            source = source,
            trackNumber = trackNumber,
            recordLabel = recordLabel,
            genre = genre
        )
    }

    private fun createLyrics(
        trackName: String,
        artistName: String,
        hasSynced: Boolean,
        source: String
    ): OnlineLyricsResult {
        return OnlineLyricsResult(
            id = 1L,
            trackName = trackName,
            artistName = artistName,
            albumName = null,
            duration = 180.0,
            hasSyncedLyrics = hasSynced,
            hasPlainLyrics = true,
            isInstrumental = false,
            source = source,
            sourceKey = "key-1",
            preview = null
        )
    }

    // endregion
}
