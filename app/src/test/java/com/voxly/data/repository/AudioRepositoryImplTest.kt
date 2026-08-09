package com.voxly.data.repository

import android.content.Context
import com.voxly.data.local.AudioFileScanner
import com.voxly.data.local.MusicLibraryCache
import com.voxly.data.local.cache.CachedAudioFileEntity
import com.voxly.data.local.cover.CoverDiskCache
import com.voxly.data.local.cover.CoverUriProvider
import com.voxly.data.local.metadata.TagLibMetadataProcessor
import com.voxly.data.local.metadata.TagWriteManager
import com.voxly.domain.model.AudioFile
import com.voxly.domain.model.AudioFormat
import com.voxly.domain.model.AudioMetadata
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Tests for [AudioRepositoryImpl.getAudioFile]'s cache fast-path — the
 * performance-critical contract that a valid, metadata-complete cache hit
 * returns WITHOUT any TagLib file I/O (lesson #8 / #25 family: never re-parse
 * unchanged files; the Room row is the single source of truth until mtime
 * changes).
 */
class AudioRepositoryImplTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context
    private lateinit var scanner: AudioFileScanner
    private lateinit var metadataProcessor: TagLibMetadataProcessor
    private lateinit var tagWriteManager: TagWriteManager
    private lateinit var libraryCache: MusicLibraryCache
    private lateinit var coverUriProvider: CoverUriProvider
    private lateinit var coverDiskCache: CoverDiskCache
    private lateinit var repository: AudioRepositoryImpl

    @Before
    fun setUp() {
        context = mockk<Context>(relaxed = true)
        scanner = mockk(relaxed = true)
        metadataProcessor = mockk(relaxed = true)
        tagWriteManager = mockk(relaxed = true)
        libraryCache = mockk(relaxed = true)
        coverUriProvider = mockk(relaxed = true)
        coverDiskCache = mockk(relaxed = true)
        repository = AudioRepositoryImpl(
            context, scanner, metadataProcessor, tagWriteManager,
            libraryCache, coverUriProvider, coverDiskCache
        )
    }

    private fun audioFile(path: String, lyrics: String? = null): AudioFile = AudioFile(
        path = path,
        name = path.substringAfterLast('/'),
        size = 1024L,
        duration = 180_000L,
        format = AudioFormat.MP3,
        bitrate = 320,
        sampleRate = 44_100,
        channels = 2,
        metadata = AudioMetadata(title = "Title", artist = "Artist", lyrics = lyrics)
    )

    @Test
    fun `getAudioFile returns cache hit without TagLib IO when metadata is complete`() = runTest {
        val file = tempFolder.newFile("song.mp3")
        val path = file.absolutePath.replace('\\', '/')
        val cachedFile = audioFile(path, lyrics = "full lyrics")
        // mtime must match what getAudioFile reads from the real file.
        val entity = CachedAudioFileEntity.fromAudioFile(cachedFile, file.lastModified())
        coEvery { libraryCache.getCachedFileEntity(any()) } returns entity

        val result = repository.getAudioFile(path, includeAlbumArt = false)

        assertTrue(result.isSuccess)
        assertEquals(cachedFile, result.getOrNull())
        // The whole point: a complete cache hit must NOT touch TagLib.
        coVerify(exactly = 0) {
            metadataProcessor.readAllMetadata(any(), any(), any())
        }
    }

    @Test
    fun `getAudioFile re-reads from TagLib when cache metadata is incomplete`() = runTest {
        val file = tempFolder.newFile("song2.mp3")
        val path = file.absolutePath.replace('\\', '/')
        val cachedFile = audioFile(path, lyrics = null) // incomplete → needs detail read
        val entity = CachedAudioFileEntity.fromAudioFile(cachedFile, file.lastModified())
        coEvery { libraryCache.getCachedFileEntity(any()) } returns entity

        val complete = TagLibMetadataProcessor.CompleteMetadata(
            metadata = AudioMetadata(title = "Title", artist = "Artist", lyrics = "from taglib"),
            audioInfo = TagLibMetadataProcessor.AudioInfo(320, 44_100, 2, 180_000L),
            albumArt = null
        )
        coEvery { metadataProcessor.readAllMetadata(any(), any(), any()) } returns complete

        val result = repository.getAudioFile(path, includeAlbumArt = false)

        assertTrue(result.isSuccess)
        // TagLib detail fills the missing lyrics field via mergeWithFallback.
        assertEquals("from taglib", result.getOrNull()!!.metadata.lyrics)
        coVerify(exactly = 1) {
            metadataProcessor.readAllMetadata(any(), any(), any())
        }
    }

    @Test
    fun `getAudioFile does full read when cache miss`() = runTest {
        val file = tempFolder.newFile("song3.mp3")
        val path = file.absolutePath.replace('\\', '/')
        coEvery { libraryCache.getCachedFileEntity(any()) } returns null

        coEvery { metadataProcessor.readAllMetadata(any(), any(), any()) } returns
            TagLibMetadataProcessor.CompleteMetadata(
                metadata = AudioMetadata(title = "Fresh", artist = "New"),
                audioInfo = TagLibMetadataProcessor.AudioInfo(256, 48_000, 2, 200_000L),
                albumArt = null
            )

        val result = repository.getAudioFile(path, includeAlbumArt = false)

        assertTrue(result.isSuccess)
        assertNotNull(result.getOrNull())
        assertEquals("Fresh", result.getOrNull()!!.metadata.title)
        // Cache miss path persists the freshly read file back to cache.
        coVerify(exactly = 1) {
            libraryCache.syncFileToCache(any())
        }
    }
}
