package com.voxly.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class CacheChangeKeysTest {

    private fun audioFile(
        artist: String?,
        artistId: Long? = null,
        album: String? = null,
        albumId: Long? = null,
        albumArtist: String? = null
    ) = AudioFile(
        path = "/storage/music/test.mp3",
        name = "test.mp3",
        size = 0L,
        duration = 0L,
        format = AudioFormat.MP3,
        bitrate = 0,
        sampleRate = 0,
        channels = 0,
        metadata = AudioMetadata(artist = artist, album = album, albumArtist = albumArtist),
        mediaStoreAlbumId = albumId,
        mediaStoreArtistId = artistId
    )

    @Test
    fun `id-backed file with separators splits by name, not by artist id`() {
        val file = audioFile(artist = "A & B", artistId = 5L)

        assertEquals(
            listOf("A", "B"),
            CacheChangeKeys.extractArtistKeysWithSeparators(file, setOf("&"))
        )
    }

    @Test
    fun `id-backed file with empty separators keeps the raw name`() {
        val file = audioFile(artist = "A & B", artistId = 5L)

        assertEquals(
            listOf("A & B"),
            CacheChangeKeys.extractArtistKeysWithSeparators(file, emptySet())
        )
    }

    @Test
    fun `name-only file with separators splits and trims`() {
        val file = audioFile(artist = "A / B & C", artistId = null)

        assertEquals(
            listOf("A", "B", "C"),
            CacheChangeKeys.extractArtistKeysWithSeparators(file, setOf("&", "/"))
        )
    }

    @Test
    fun `name-only file with empty separators keeps the raw name`() {
        val file = audioFile(artist = "A & B", artistId = null)

        assertEquals(
            listOf("A & B"),
            CacheChangeKeys.extractArtistKeysWithSeparators(file, emptySet())
        )
    }

    @Test
    fun `longest separator wins when one is a prefix of another`() {
        val file = audioFile(artist = "A&&B&C", artistId = null)

        assertEquals(
            listOf("A", "B", "C"),
            CacheChangeKeys.extractArtistKeysWithSeparators(file, setOf("&", "&&"))
        )
    }

    @Test
    fun `file without artist yields empty keys`() {
        val file = audioFile(artist = null)

        assertEquals(
            emptyList<String>(),
            CacheChangeKeys.extractArtistKeysWithSeparators(file, setOf("&"))
        )
    }

    @Test
    fun `album with MediaStore id still groups by name and album artist`() {
        val file = audioFile(artist = "A", album = "Album", albumArtist = "AA", albumId = 42L)

        assertEquals("str:Album|AA", CacheChangeKeys.extractAlbumKey(file))
    }

    @Test
    fun `same album name with different album artists yields different keys`() {
        // MediaStore shares one album id between same-name albums here; the id
        // must not be able to merge them back together.
        val first = audioFile(artist = "A", album = "Album", albumArtist = "A", albumId = 42L)
        val second = audioFile(artist = "B", album = "Album", albumArtist = "B", albumId = 42L)

        assertNotEquals(
            CacheChangeKeys.extractAlbumKey(first),
            CacheChangeKeys.extractAlbumKey(second)
        )
    }

    @Test
    fun `blank album artist groups by album name alone with no artist fallback`() {
        val file = audioFile(artist = "A", album = "Album")

        assertEquals("str:Album|", CacheChangeKeys.extractAlbumKey(file))
    }

    @Test
    fun `album name and artist are trimmed in the key`() {
        val file = audioFile(artist = "A", album = "  Album ", albumArtist = " AA ")

        assertEquals("str:Album|AA", CacheChangeKeys.extractAlbumKey(file))
    }

    @Test
    fun `album artist wins over artist for the name-based key`() {
        val file = audioFile(artist = "A", albumArtist = "AA", album = "Album")

        assertEquals("str:Album|AA", CacheChangeKeys.extractAlbumKey(file))
    }

    @Test
    fun `file without album falls into the single unknown-group key`() {
        assertEquals(
            CacheChangeKeys.UNKNOWN_ALBUM_KEY,
            CacheChangeKeys.extractAlbumKey(audioFile(artist = "A", album = null))
        )
        assertEquals(
            CacheChangeKeys.UNKNOWN_ALBUM_KEY,
            CacheChangeKeys.extractAlbumKey(audioFile(artist = "A", album = "   "))
        )
    }
}
