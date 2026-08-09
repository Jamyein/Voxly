package com.voxly.data.local.metadata

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests for [TagLibMetadataUtils] — the stateless helpers extracted from
 * [TagLibMetadataProcessor] (was ~1450 lines). Pure functions, so they get
 * plain JVM coverage without instantiating the processor.
 */
class TagLibMetadataUtilsTest {

    // ===================== detectImageMimeType =====================

    @Test
    fun `detectImageMimeType identifies jpeg from magic bytes`() {
        val bytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
        assertEquals("image/jpeg", TagLibMetadataUtils.detectImageMimeType(bytes))
    }

    @Test
    fun `detectImageMimeType identifies png from magic bytes`() {
        val bytes = byteArrayOf(0x89.toByte(), 0x50.toByte(), 0x4E.toByte(), 0x47.toByte())
        assertEquals("image/png", TagLibMetadataUtils.detectImageMimeType(bytes))
    }

    @Test
    fun `detectImageMimeType identifies gif from magic bytes`() {
        val bytes = byteArrayOf(0x47.toByte(), 0x49.toByte(), 0x46.toByte(), 0x38.toByte())
        assertEquals("image/gif", TagLibMetadataUtils.detectImageMimeType(bytes))
    }

    @Test
    fun `detectImageMimeType identifies webp from riff header`() {
        val bytes = ByteArray(12)
        bytes[0] = 0x52 // R
        bytes[1] = 0x49 // I
        bytes[2] = 0x46 // F
        bytes[3] = 0x46 // F
        bytes[4] = 0x00
        bytes[5] = 0x00
        bytes[6] = 0x00
        bytes[7] = 0x00
        bytes[8] = 0x57 // W
        bytes[9] = 0x45 // E
        bytes[10] = 0x42 // B
        bytes[11] = 0x50 // P
        assertEquals("image/webp", TagLibMetadataUtils.detectImageMimeType(bytes))
    }

    @Test
    fun `detectImageMimeType defaults to jpeg for unknown bytes`() {
        val bytes = byteArrayOf(0x01, 0x02, 0x03)
        assertEquals("image/jpeg", TagLibMetadataUtils.detectImageMimeType(bytes))
    }

    @Test
    fun `detectImageMimeType defaults to jpeg for empty input`() {
        assertEquals("image/jpeg", TagLibMetadataUtils.detectImageMimeType(ByteArray(0)))
    }

    // ===================== getMimeType =====================

    @Test
    fun `getMimeType maps known extensions case-insensitively`() {
        assertEquals("audio/flac", TagLibMetadataUtils.getMimeType("FLAC"))
        assertEquals("audio/mpeg", TagLibMetadataUtils.getMimeType("mp3"))
        assertEquals("audio/mp4", TagLibMetadataUtils.getMimeType("m4a"))
        assertEquals("audio/ogg", TagLibMetadataUtils.getMimeType("ogg"))
        assertEquals("audio/x-wavpack", TagLibMetadataUtils.getMimeType("wv"))
    }

    @Test
    fun `getMimeType falls back to octet stream for unknown extension`() {
        assertEquals("application/octet-stream", TagLibMetadataUtils.getMimeType("xyz"))
    }

    // ===================== isExternalStorage =====================

    @Test
    fun `isExternalStorage true for emulated storage paths`() {
        assertTrue(TagLibMetadataUtils.isExternalStorage("/storage/emulated/0/Music/song.mp3"))
        assertTrue(TagLibMetadataUtils.isExternalStorage("/sdcard/Music/song.mp3"))
        assertTrue(TagLibMetadataUtils.isExternalStorage("/storage/ABCD-1234/Music/song.mp3"))
    }

    @Test
    fun `isExternalStorage false for internal app paths`() {
        assertFalse(TagLibMetadataUtils.isExternalStorage("/data/user/0/com.voxly/files/music/song.mp3"))
        assertFalse(TagLibMetadataUtils.isExternalStorage("/data/app/com.voxly/base.apk"))
    }

    // ===================== snapshotFile (atomic-edit copy) =====================

    @Test
    fun `snapshotFile copies content byte-for-byte`() {
        val src = java.io.File.createTempFile("snap_src", ".bin").apply {
            writeBytes(ByteArray(1024 * 64) { (it % 251).toByte() })
        }
        val dst = java.io.File.createTempFile("snap_dst", ".bin")
        try {
            assertTrue(TagLibMetadataUtils.snapshotFile(src, dst))
            assertTrue(src.readBytes().contentEquals(dst.readBytes()))
        } finally {
            src.delete(); dst.delete()
        }
    }

    @Test
    fun `snapshotFile returns false when source missing`() {
        val dst = java.io.File.createTempFile("snap_dst", ".bin")
        try {
            assertFalse(TagLibMetadataUtils.snapshotFile(java.io.File("/nonexistent/x.mp3"), dst))
        } finally {
            dst.delete()
        }
    }
}
