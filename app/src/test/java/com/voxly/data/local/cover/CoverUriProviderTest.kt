package com.voxly.data.local.cover

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/**
 * The first-frame cover path relies on [CoverUriProvider.peekCover] answering synchronously:
 * Found for a warm cover, None once a miss is known. These tests pin that contract and the
 * invalidation hooks that keep the negative cache from outliving an artwork edit.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CoverUriProviderTest {

    private lateinit var context: Context
    private lateinit var provider: CoverUriProvider

    @Before
    fun setUp() {
        CoverUriProvider.clearCaches()
        context = RuntimeEnvironment.getApplication()
        provider = CoverUriProvider(context)
    }

    @After
    fun tearDown() {
        CoverUriProvider.clearCaches()
    }

    private fun audioFileIn(dir: File): String =
        File(dir, "song.mp3").apply { writeBytes(ByteArray(0)) }.absolutePath

    @Test
    fun `peek is unknown before resolution and none after a miss`() = runTest {
        val dir = File(context.cacheDir, "no-art-${System.nanoTime()}").apply { mkdirs() }
        val path = audioFileIn(dir)

        assertEquals(CoverUriProvider.PeekResult.Unknown, provider.peekCover(null, path))
        assertEquals(null, provider.getCoverUri(null, path))
        assertEquals(CoverUriProvider.PeekResult.None, provider.peekCover(null, path))
    }

    @Test
    fun `peek returns a resolved folder cover synchronously`() = runTest {
        val dir = File(context.cacheDir, "with-cover-${System.nanoTime()}").apply { mkdirs() }
        val cover = File(dir, "cover.jpg").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val path = audioFileIn(dir)

        assertEquals(Uri.fromFile(cover), provider.getCoverUri(null, path))
        assertEquals(
            CoverUriProvider.PeekResult.Found(Uri.fromFile(cover)),
            provider.peekCover(null, path),
        )
    }

    @Test
    fun `invalidating a file forgets a cached miss`() = runTest {
        val dir = File(context.cacheDir, "edited-${System.nanoTime()}").apply { mkdirs() }
        val path = audioFileIn(dir)
        provider.getCoverUri(null, path)
        assertEquals(CoverUriProvider.PeekResult.None, provider.peekCover(null, path))

        CoverUriProvider.invalidateFilePath(path)

        assertEquals(CoverUriProvider.PeekResult.Unknown, provider.peekCover(null, path))
    }

    @Test
    fun `clearing caches drops every cached miss`() = runTest {
        val dir = File(context.cacheDir, "cleared-${System.nanoTime()}").apply { mkdirs() }
        val path = audioFileIn(dir)
        provider.getCoverUri(null, path)

        CoverUriProvider.clearCaches()

        assertEquals(CoverUriProvider.PeekResult.Unknown, provider.peekCover(null, path))
    }
}
