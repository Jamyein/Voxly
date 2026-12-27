package com.voxly.data.local.scanner

import com.voxly.domain.model.AudioFile
import com.voxly.domain.model.AudioFormat
import com.voxly.domain.model.AudioMetadata
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class GlobalScanStrategyTest {

    private fun audioFile(path: String, durationMs: Long) = AudioFile(
        path = path,
        name = path.substringAfterLast('/'),
        size = 1024L,
        duration = durationMs,
        format = AudioFormat.FLAC,
        bitrate = 900,
        sampleRate = 44_100,
        channels = 2,
        metadata = AudioMetadata()
    )

    @Test
    fun `global scan skips short audio before metadata enrichment`() = runTest {
        val short = audioFile("/music/short.flac", 30_000L)
        val long = audioFile("/music/long.flac", 180_000L)
        val mediaStore = mockk<MediaStoreDataSource>()
        val fastScan = mockk<FastScanProcessor>()
        val enrichInput = slot<List<AudioFile>>()

        coEvery { mediaStore.queryAll() } returns listOf(short, long)
        coEvery { fastScan.enrichAll(capture(enrichInput), any(), any()) } answers {
            enrichInput.captured
        }

        val strategy = GlobalScanStrategy(mediaStore, fastScan)
        val result = strategy.scan(
            progress = null,
            filterSettings = FilterEngine.FilterSettings(
                whitelistEnabled = false,
                blacklistEnabled = false,
                minDurationEnabled = true,
                whitelistPaths = emptyList(),
                blacklistPaths = emptyList(),
                minDurationMs = 60_000L
            )
        )

        assertEquals(listOf(long.path), enrichInput.captured.map { it.path })
        assertEquals(listOf(long.path), result.map { it.path })
        coVerify(exactly = 1) { fastScan.enrichAll(any(), any(), any()) }
    }
}
