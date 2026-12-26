package com.voxly.data.local.scanner

import com.voxly.domain.model.AlbumGroup
import com.voxly.domain.model.ArtistGroup
import com.voxly.domain.model.AudioFile
import com.voxly.domain.model.AudioFormat
import com.voxly.domain.model.AudioMetadata
import kotlinx.collections.immutable.persistentListOf
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression tests for the aggregate-list dedupe that feeds album/artist
 * screens: edits that leave group identity fields untouched (track/disc
 * number, title, file order) must still produce a new list so observing
 * screens update immediately.
 */
class AggregateListEqualityTest {

    @Test
    fun `identical album lists compare equal`() {
        val files = persistentListOf(audioFile("/music/a.flac", track = 1, disc = 1))
        assertTrue(areAlbumListsEqual(listOf(album(files)), listOf(album(files))))
    }

    @Test
    fun `album lists differ when only track number changes`() {
        val before = album(persistentListOf(audioFile("/music/a.flac", track = 1, disc = 1)))
        val after = album(persistentListOf(audioFile("/music/a.flac", track = 3, disc = 1)))
        assertFalse(areAlbumListsEqual(listOf(before), listOf(after)))
    }

    @Test
    fun `album lists differ when only disc number changes`() {
        val before = album(persistentListOf(audioFile("/music/a.flac", track = 1, disc = 1)))
        val after = album(persistentListOf(audioFile("/music/a.flac", track = 1, disc = 2)))
        assertFalse(areAlbumListsEqual(listOf(before), listOf(after)))
    }

    @Test
    fun `album lists differ when track number changes reorder files`() {
        val first = audioFile("/music/a.flac", track = 1)
        val second = audioFile("/music/b.flac", track = 2)
        val before = album(persistentListOf(first, second))
        val after = album(persistentListOf(second, first))
        assertFalse(areAlbumListsEqual(listOf(before), listOf(after)))
    }

    @Test
    fun `artist lists differ when a member track number changes`() {
        val beforeFiles = persistentListOf(audioFile("/music/a.flac", track = 1))
        val afterFiles = persistentListOf(audioFile("/music/a.flac", track = 4))
        val before = artist(beforeFiles)
        val after = artist(afterFiles)
        assertFalse(areArtistListsEqual(listOf(before), listOf(after)))
    }

    @Test
    fun `identical artist lists compare equal`() {
        val files = persistentListOf(audioFile("/music/a.flac", track = 1))
        assertTrue(areArtistListsEqual(listOf(artist(files)), listOf(artist(files))))
    }

    private fun audioFile(
        path: String,
        track: Int? = null,
        disc: Int? = null
    ) = AudioFile(
        path = path,
        name = path.substringAfterLast('/'),
        size = 1024L,
        duration = 180_000L,
        format = AudioFormat.FLAC,
        bitrate = 900,
        sampleRate = 44_100,
        channels = 2,
        metadata = AudioMetadata(
            title = "Song",
            album = "Album",
            albumArtist = "Artist",
            trackNumber = track,
            discNumber = disc
        )
    )

    private fun album(files: kotlinx.collections.immutable.ImmutableList<AudioFile>) = AlbumGroup(
        name = "Album",
        albumArtist = "Artist",
        files = files,
        sortKey = "album",
        coverPath = "/music/a.flac",
        year = 2024
    )

    private fun artist(files: kotlinx.collections.immutable.ImmutableList<AudioFile>) = ArtistGroup(
        name = "Artist",
        albums = persistentListOf("Album"),
        files = files,
        coverPath = "/music/a.flac"
    )
}
