package com.voxly.presentation.viewmodel

import com.voxly.domain.model.AlbumGroup
import com.voxly.domain.model.AudioFile
import com.voxly.domain.model.AudioFormat
import com.voxly.domain.model.AudioMetadata
import kotlinx.collections.immutable.toImmutableList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AlbumDetailSelectionTest {

    private fun audioFile(path: String, album: String, albumArtist: String?) = AudioFile(
        path = path,
        name = path.substringAfterLast('/'),
        size = 0L,
        duration = 0L,
        format = AudioFormat.MP3,
        bitrate = 0,
        sampleRate = 0,
        channels = 0,
        metadata = AudioMetadata(album = album, albumArtist = albumArtist)
    )

    private fun album(name: String, albumArtist: String?, vararg paths: String) = AlbumGroup(
        name = name,
        albumArtist = albumArtist,
        files = paths.map { audioFile(it, name, albumArtist) }.toImmutableList(),
        sortKey = ""
    )

    @Test
    fun `navigation identity wins over a group holding more tracked files`() {
        val current = album("Album", "A", "/music/1.mp3")
        val other = album("Other", "A", "/music/1.mp3", "/music/2.mp3")

        val found = findAlbumForDetail(
            albums = listOf(other, current),
            albumName = "Album",
            albumArtist = "A",
            trackedPaths = setOf("/music/1.mp3", "/music/2.mp3")
        )

        assertEquals(current, found)
    }

    @Test
    fun `renamed album is followed through its tracked files`() {
        val renamed = album("New name", "New artist", "/music/1.mp3", "/music/2.mp3")
        val unrelated = album("Other", "B", "/music/3.mp3", "/music/4.mp3")

        val found = findAlbumForDetail(
            albums = listOf(unrelated, renamed),
            albumName = "Old name",
            albumArtist = "Old artist",
            trackedPaths = setOf("/music/1.mp3", "/music/2.mp3")
        )

        assertEquals(renamed, found)
    }

    @Test
    fun `no identity and no tracked files means nothing to show`() {
        val unrelated = album("Other", "B", "/music/3.mp3")

        val found = findAlbumForDetail(
            albums = listOf(unrelated),
            albumName = "Gone",
            albumArtist = null,
            trackedPaths = emptySet()
        )

        assertNull(found)
    }
}
