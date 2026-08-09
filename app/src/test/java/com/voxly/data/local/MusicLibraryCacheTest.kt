package com.voxly.data.local

import android.content.Context
import com.voxly.data.local.cache.MusicCacheDatabaseProvider
import com.voxly.data.local.cover.CoverDiskCache
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Tests for [MusicLibraryCache] concurrency-relevant logic that does not need
 * a real Room database.
 *
 * Focus areas:
 * - `getFilesNeedingRescan` 1s tolerance: mtimes arrive via different sources
 *   (File.lastModified, SAF DocumentFile.lastModified, MediaStore DATE_MODIFIED*1000)
 *   whose precision/rounding differs; a sub-second jitter must NOT re-read an
 *   unchanged file, while a real edit (>> 1s) MUST be picked up. This guards the
 *   lesson #8 performance rule (never re-parse unchanged files on every scan).
 */
class MusicLibraryCacheTest {

    private fun newCache(): MusicLibraryCache {
        val context = mockk<Context>(relaxed = true)
        val databaseProvider = mockk<MusicCacheDatabaseProvider>(relaxed = true)
        val coverDiskCache = mockk<CoverDiskCache>(relaxed = true)
        val settingsDataStore = mockk<SettingsDataStore>(relaxed = true)
        return MusicLibraryCache(context, databaseProvider, coverDiskCache, settingsDataStore)
    }

    // ===================== getFilesNeedingRescan (1s tolerance) =====================

    @Test
    fun `unchanged file within one second tolerance is not rescanned`() = runTest {
        val cache = newCache()
        val cached = listOf(
            "/storage/Music/song.mp3" to 1_000_000L,
            "/storage/Music/song.flac" to 2_000_000L
        )
        // Jitter: mtime reported 500ms / 900ms later by a different source.
        val current = listOf(
            "/storage/Music/song.mp3" to 1_000_500L,
            "/storage/Music/song.flac" to 2_000_900L
        )

        val needing = cache.getFilesNeedingRescan(current, cached)

        assertEquals(emptyList<String>(), needing)
    }

    @Test
    fun `file changed by more than one second is rescanned`() = runTest {
        val cache = newCache()
        val cached = listOf("/storage/Music/song.mp3" to 1_000_000L)
        val current = listOf("/storage/Music/song.mp3" to 1_001_001L) // > 1s

        val needing = cache.getFilesNeedingRescan(current, cached)

        assertEquals(listOf("/storage/Music/song.mp3"), needing)
    }

    @Test
    fun `file missing from cache is rescanned`() = runTest {
        val cache = newCache()
        val cached = listOf("/storage/Music/other.mp3" to 1_000_000L)
        val current = listOf("/storage/Music/new.mp3" to 1_000_000L)

        val needing = cache.getFilesNeedingRescan(current, cached)

        assertEquals(listOf("/storage/Music/new.mp3"), needing)
    }

    @Test
    fun `file deleted from disk but cached is not in needing list`() = runTest {
        val cache = newCache()
        val cached = listOf("/storage/Music/gone.mp3" to 1_000_000L)
        // current list no longer contains the cached path — not a "needs rescan"
        // candidate (deletion is handled by cleanupDeletedFiles).
        val current = emptyList<Pair<String, Long>>()

        val needing = cache.getFilesNeedingRescan(current, cached)

        assertEquals(emptyList<String>(), needing)
    }
}
