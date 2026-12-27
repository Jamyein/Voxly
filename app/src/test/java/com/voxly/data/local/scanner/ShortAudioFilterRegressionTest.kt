package com.voxly.data.local.scanner

import com.voxly.data.local.MusicLibraryCache
import com.voxly.data.local.SettingsDataStore
import com.voxly.domain.model.AudioFile
import com.voxly.domain.model.AudioFormat
import com.voxly.domain.model.AudioMetadata
import com.voxly.domain.repository.WhitelistRepository
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test

class ShortAudioFilterRegressionTest {

    private fun audioFile(path: String, durationMs: Long) = AudioFile(
        path = path,
        name = path.substringAfterLast('/'),
        size = 1024L,
        duration = durationMs,
        format = AudioFormat.FLAC,
        bitrate = 900,
        sampleRate = 44_100,
        channels = 2,
        metadata = AudioMetadata(title = path, artist = "Artist", album = "Album")
    )

    @Test
    fun `short audio is filtered when whitelist directories are not configured`() = runBlocking {
        val shortFile = audioFile("/music/short.flac", 10_000L)
        val longFile = audioFile("/music/long.flac", 180_000L)
        val files = listOf(shortFile, longFile)

        val libraryCache = mockk<MusicLibraryCache>(relaxed = true)
        every { libraryCache.getCachedAudioFiles() } returns MutableStateFlow(files)
        every { libraryCache.changeFlow } returns MutableSharedFlow()
        coEvery { libraryCache.getCachedAudioFilesOnce() } returns files
        coEvery { libraryCache.loadAggregateSnapshot() } returns null
        coEvery { libraryCache.saveAggregateSnapshot(any(), any(), any()) } returns Unit
        coEvery { libraryCache.getContentFingerprint() } returns "fp"

        val settingsDataStore = mockk<SettingsDataStore>(relaxed = true)
        every { settingsDataStore.whitelistEnabled } returns flowOf(false)
        every { settingsDataStore.blacklistEnabled } returns flowOf(false)
        every { settingsDataStore.minDurationFilterEnabled } returns flowOf(true)
        every { settingsDataStore.minDurationFilterThresholdMs } returns flowOf(60_000)
        every { settingsDataStore.artistSeparatorEnabled } returns flowOf(false)
        every { settingsDataStore.artistSeparatorsSet } returns flowOf(emptySet())

        val whitelistRepository = mockk<WhitelistRepository>(relaxed = true)
        every { whitelistRepository.getValidWhitelistPaths() } returns flowOf(emptyList())
        every { whitelistRepository.getValidBlacklistPaths() } returns flowOf(emptyList())

        val mediaStoreDataSource = mockk<MediaStoreDataSource>(relaxed = true)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val aggregator = AlbumArtistAggregator(
                libraryCache = libraryCache,
                settingsDataStore = settingsDataStore,
                mediaStoreDataSource = mediaStoreDataSource,
                filterEngine = FilterEngine(),
                whitelistRepository = whitelistRepository,
                applicationScope = scope
            )

            val filtered = withTimeout(5_000) {
                aggregator.filteredAllAudios.first { list ->
                    list.isNotEmpty() && list.none { it.path == shortFile.path }
                }
            }

            assertEquals(listOf(longFile.path), filtered.map { it.path })
        } finally {
            scope.cancel()
        }
    }
}
