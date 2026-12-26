package com.voxly.data.local.scanner

import com.voxly.data.local.MusicLibraryCache
import com.voxly.domain.model.AudioFile
import com.voxly.domain.model.AudioFormat
import com.voxly.domain.model.AudioMetadata
import com.voxly.domain.repository.LibraryScanPhase
import com.voxly.domain.repository.LibraryScanSummary
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DirectoryScanStrategyProgressTest {

    private class RecordingSink : ScanProgressSink {
        val phases = mutableListOf<LibraryScanPhase>()
        val directories = mutableListOf<Pair<Int, Int>>()
        val files = mutableListOf<Triple<Int, Int?, String>>()
        var summary: LibraryScanSummary? = null

        override fun onPhase(phase: LibraryScanPhase, totalFiles: Int?, totalDirectories: Int) {
            phases += phase
        }

        override fun onDirectoryEnumerated(done: Int, total: Int) {
            directories += done to total
        }

        override fun onFileProcessed(processed: Int, total: Int?, filePath: String) {
            files += Triple(processed, total, filePath)
        }

        override fun onSummary(summary: LibraryScanSummary) {
            this.summary = summary
        }
    }

    private fun audioFile(path: String) = AudioFile(
        path = path,
        name = path.substringAfterLast('/'),
        size = 1L,
        duration = 1L,
        format = AudioFormat.fromExtension(path.substringAfterLast('.', "")),
        bitrate = 0,
        sampleRate = 0,
        channels = 0,
        metadata = AudioMetadata()
    )

    @Test
    fun `incremental directory scan reports phases progress and summary`() = runTest {
        val mediaStore = mockk<MediaStoreDataSource>()
        val cache = mockk<MusicLibraryCache>()
        val fileProcessor = mockk<FileProcessor>()
        val fastScan = mockk<FastScanProcessor>()
        val dir = "/music"
        val cachedPaths = listOf("/music/old.flac" to 1_000L)
        val currentFiles = listOf(
            "/music/old.flac" to 5_000L,
            "/music/new1.flac" to 2_000L,
            "/music/new2.flac" to 3_000L
        )

        every { mediaStore.queryDirectoryPathsAndMtimesViaMediaStore(any()) } returns
            MediaStoreDataSource.DirectoryFileListing(accessible = true, files = currentFiles)
        every { mediaStore.isPathInsideDirectory(any(), any()) } returns true
        coEvery { cache.getCachedPathsWithModificationTimes() } returns cachedPaths
        coEvery { cache.getFilesNeedingRescan(any(), any()) } returns
            listOf("/music/old.flac", "/music/new1.flac", "/music/new2.flac")
        coEvery { cache.getCachedAudioFilesOnce() } returns listOf(audioFile("/music/old.flac"))
        coEvery {
            fileProcessor.scanFilesInParallel(any(), any(), any())
        } answers {
            val paths = firstArg<List<String>>()
            val callback = thirdArg<((Int, String) -> Unit)?>()
            paths.forEachIndexed { index, path -> callback?.invoke(index + 1, path) }
            // Simulate one failed parse: only two of the three files come back.
            paths.dropLast(1).map { audioFile(it) }
        }
        coEvery { cache.updateCache(any()) } returns Unit

        val sink = RecordingSink()
        val strategy = DirectoryScanStrategy(mediaStore, cache, fileProcessor, fastScan)
        val result = strategy.scanDirectories(
            directoryPaths = listOf(dir),
            incremental = true,
            forceRefresh = false,
            progress = sink
        )

        assertEquals(2, result.size)
        assertEquals(
            listOf(
                LibraryScanPhase.FINDING_FILES,
                LibraryScanPhase.READING_METADATA,
                LibraryScanPhase.SAVING
            ),
            sink.phases
        )
        assertEquals(listOf(1 to 1), sink.directories)
        assertEquals(
            listOf(
                1 to "/music/old.flac",
                2 to "/music/new1.flac",
                3 to "/music/new2.flac"
            ),
            sink.files.map { it.first to it.third }
        )
        assertTrue(sink.files.all { it.second == 3 })
        assertEquals(
            LibraryScanSummary(addedFiles = 2, updatedFiles = 1, removedFiles = 0, failedFiles = 1),
            sink.summary
        )
        coVerify(exactly = 1) { cache.updateCache(any()) }
    }
}
