package com.voxly.data.local.scanner

import com.voxly.domain.model.AudioFile
import com.voxly.domain.model.AudioFormat
import com.voxly.domain.model.AudioMetadata
import org.junit.Assert.assertEquals
import org.junit.Test

class FilterEngineTest {

    private val engine = FilterEngine()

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

    private fun settings(
        whitelistEnabled: Boolean = false,
        blacklistEnabled: Boolean = false,
        minDurationEnabled: Boolean = true,
        whitelistPaths: List<String> = emptyList(),
        blacklistPaths: List<String> = emptyList(),
        minDurationMs: Long = 60_000L
    ) = FilterEngine.FilterSettings(
        whitelistEnabled = whitelistEnabled,
        blacklistEnabled = blacklistEnabled,
        minDurationEnabled = minDurationEnabled,
        whitelistPaths = whitelistPaths,
        blacklistPaths = blacklistPaths,
        minDurationMs = minDurationMs
    )

    @Test
    fun `min duration filters short audio when no whitelist directories are configured`() {
        val short = audioFile("/music/short.flac", 30_000L)
        val exact = audioFile("/music/exact.flac", 60_000L)
        val long = audioFile("/music/long.flac", 180_000L)

        val result = engine.applyFilters(listOf(short, exact, long), settings())

        assertEquals(listOf(exact.path, long.path), result.map { it.path })
    }

    @Test
    fun `min duration still applies when whitelist is enabled with empty paths`() {
        val short = audioFile("/music/short.flac", 30_000L)
        val long = audioFile("/music/long.flac", 180_000L)

        val result = engine.applyFilters(
            listOf(short, long),
            settings(whitelistEnabled = true, whitelistPaths = emptyList())
        )

        assertEquals(listOf(long.path), result.map { it.path })
    }

    @Test
    fun `unknown duration is kept by min duration filter`() {
        val unknown = audioFile("/music/unknown.flac", 0L)

        val result = engine.applyFilters(listOf(unknown), settings())

        assertEquals(listOf(unknown.path), result.map { it.path })
    }

    @Test
    fun `scan pre-filter removes only short audio`() {
        val short = audioFile("/music/short.flac", 30_000L)
        val long = audioFile("/music/long.flac", 180_000L)

        val result = FilterEngine.filterByMinDuration(
            listOf(short, long),
            settings(whitelistEnabled = true, whitelistPaths = listOf("/elsewhere"))
        )

        assertEquals(listOf(long.path), result.map { it.path })
    }
}
