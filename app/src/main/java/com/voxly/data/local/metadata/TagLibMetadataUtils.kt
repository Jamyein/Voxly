package com.voxly.data.local.metadata

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.channels.FileChannel

/**
 * Stateless helper functions for the TagLib metadata pipeline.
 *
 * Extracted from [TagLibMetadataProcessor] (was ~1450 lines) so the format /
 * MIME / storage helpers live in one place and can be unit tested without
 * instantiating the heavy processor. Pure functions only — anything touching
 * Context, caches, or TagLib native calls stays in the processor.
 */
object TagLibMetadataUtils {

    /**
     * Sniffs the MIME type of embedded album art from its magic bytes.
     * Defaults to JPEG for compatibility with readers that ignore MIME.
     */
    fun detectImageMimeType(imageBytes: ByteArray): String {
        return when {
            imageBytes.size >= 2 -> {
                when {
                    // JPEG: starts with FF D8
                    imageBytes[0].toInt() and 0xFF == 0xFF && imageBytes[1].toInt() and 0xFF == 0xD8 -> "image/jpeg"
                    // PNG: starts with 89 50 4E 47
                    imageBytes[0].toInt() and 0xFF == 0x89 && imageBytes[1].toInt() and 0xFF == 0x50 -> "image/png"
                    // GIF: starts with 47 49 46 38
                    imageBytes[0].toInt() and 0xFF == 0x47 && imageBytes[1].toInt() and 0xFF == 0x49 -> "image/gif"
                    // WebP: starts with 52 49 46 46 (RIFF) + 57 45 42 50 (WEBP)
                    imageBytes.size >= 12 &&
                        imageBytes[0].toInt() and 0xFF == 0x52 && imageBytes[1].toInt() and 0xFF == 0x49 &&
                        imageBytes[2].toInt() and 0xFF == 0x46 && imageBytes[3].toInt() and 0xFF == 0x46 &&
                        imageBytes[8].toInt() and 0xFF == 0x57 && imageBytes[9].toInt() and 0xFF == 0x45 &&
                        imageBytes[10].toInt() and 0xFF == 0x42 && imageBytes[11].toInt() and 0xFF == 0x50 -> "image/webp"
                    // BMP: starts with 42 4D
                    imageBytes[0].toInt() and 0xFF == 0x42 && imageBytes[1].toInt() and 0xFF == 0x4D -> "image/bmp"
                    else -> "image/jpeg" // Default to JPEG for compatibility
                }
            }
            else -> "image/jpeg" // Default to JPEG for compatibility
        }
    }

    /**
     * Gets MIME type for file extension.
     */
    fun getMimeType(extension: String): String {
        return when (extension.lowercase()) {
            "flac" -> "audio/flac"
            "mp3" -> "audio/mpeg"
            "m4a", "mp4" -> "audio/mp4"
            "ogg" -> "audio/ogg"
            "wav" -> "audio/wav"
            "wma" -> "audio/x-ms-wma"
            "opus" -> "audio/opus"
            "ape" -> "audio/x-ape"
            "wv" -> "audio/x-wavpack"
            else -> "application/octet-stream"
        }
    }

    /**
     * Checks if file is on external storage.
     */
    fun isExternalStorage(filePath: String): Boolean {
        return filePath.startsWith("/storage/emulated/") ||
            filePath.startsWith("/sdcard/") ||
            filePath.startsWith("/storage/")
    }

    /**
     * Zero-copy snapshot of [source] into [target] using FileChannel.transferTo
     * (vs. byte-by-byte stream copy) — 3-5x faster on large FLAC/WAV files.
     *
     * The temp-file + rename write pattern (used by [TagLibMetadataProcessor])
     * needs a full copy of the original; this makes that copy cheap. Returns
     * true on success.
     */
    fun snapshotFile(source: File, target: File): Boolean {
        return try {
            FileInputStream(source).use { input ->
                FileOutputStream(target).use { output ->
                    val src: FileChannel = input.channel
                    val dst: FileChannel = output.channel
                    var position = 0L
                    val size = src.size()
                    while (position < size) {
                        val transferred = src.transferTo(position, size - position, dst)
                        if (transferred <= 0) break // EOF guard for slow devices
                        position += transferred
                    }
                    dst.force(true) // fsync before rename: rename survives power loss
                }
            }
            true
        } catch (e: Exception) {
            false
        }
    }
}
