package com.voxly.presentation.components.lyricsposter

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import timber.log.Timber

/**
 * Handles sharing of lyrics poster images with preview support.
 */
object LyricsPosterShare {

    private const val POSTER_FOLDER = "lyrics_posters"

    /**
     * 导出格式选项。
     */
    enum class PosterExportFormat(val displayName: String, val fileExtension: String, val mimeType: String) {
        PNG("PNG", "png", "image/png"),
        JPEG("JPEG", "jpg", "image/jpeg");

        fun toBitmapFormat(): Bitmap.CompressFormat = when (this) {
            PNG -> Bitmap.CompressFormat.PNG
            JPEG -> Bitmap.CompressFormat.JPEG
        }
    }

    /**
     * Shares a lyrics poster bitmap to other apps with image preview.
     *
     * @param context Android context
     * @param bitmap The poster bitmap to share
     * @param title Song title for naming the share
     * @param format Export format (PNG / JPEG)
     * @param quality Compression quality (0-100); JPEG 建议 90
     */
    fun sharePoster(
        context: Context,
        bitmap: Bitmap,
        title: String,
        format: PosterExportFormat = PosterExportFormat.PNG,
        quality: Int = 100
    ) {
        // Save full resolution image
        val posterFile = saveBitmapToCache(context, bitmap, title, "lyrics_poster.${format.fileExtension}", format, quality)
        val posterUri = getUriForFile(context, posterFile)

        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = format.mimeType

            // Set the main image to share
            putExtra(Intent.EXTRA_STREAM, posterUri)

            // Add subject and text (optional)
            putExtra(Intent.EXTRA_SUBJECT, "Lyrics Poster - $title")

            // Use ClipData for proper image sharing with preview
            clipData = ClipData.newUri(
                context.contentResolver,
                "Lyrics Poster",
                posterUri
            )

            // Grant read permission for the URI
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        // Use createChooser with the poster URI to show preview
        val chooserIntent = Intent.createChooser(shareIntent, "Share Lyrics Poster")
        chooserIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        chooserIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

        context.startActivity(chooserIntent)
    }

    /**
     * Saves bitmap to cache directory.
     */
    private fun saveBitmapToCache(
        context: Context,
        bitmap: Bitmap,
        title: String,
        fileName: String,
        format: PosterExportFormat,
        quality: Int
    ): File {
        val cacheDir = File(context.cacheDir, POSTER_FOLDER)
        if (!cacheDir.exists()) {
            cacheDir.mkdirs()
        }

        val sanitizedTitle = title.replace(Regex("[^a-zA-Z0-9\\u4e00-\\u9fa5]"), "_").take(30)
        val finalFileName = "${sanitizedTitle}_$fileName"
        val file = File(cacheDir, finalFileName)

        FileOutputStream(file).use { out ->
            bitmap.compress(format.toBitmapFormat(), quality, out)
        }

        return file
    }
    
    /**
     * Gets a content URI for the file using FileProvider.
     */
    private fun getUriForFile(context: Context, file: File): Uri {
        return FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
    }

    /**
     * Saves a lyrics poster bitmap to device gallery (Pictures/Voxly/).
     *
     * @param context Android context
     * @param bitmap The poster bitmap to save
     * @param title Song title for naming the file
     * @param format Export format (PNG / JPEG)
     * @param quality Compression quality (0-100); JPEG 建议 90
     * @param onSaved Callback with the saved file URI (null if failed)
     */
    fun savePosterToGallery(
        context: Context,
        bitmap: Bitmap,
        title: String,
        format: PosterExportFormat = PosterExportFormat.PNG,
        quality: Int = 100,
        onSaved: (Uri?) -> Unit
    ) {
        try {
            val sanitizedTitle = title.replace(Regex("[^a-zA-Z0-9\\u4e00-\\u9fa5]"), "_").take(30)
            val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
            val fileName = "${sanitizedTitle}_$timeStamp.${format.fileExtension}"

            val contentValues = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, format.mimeType)
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Voxly")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }

            val uri = context.contentResolver.insert(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                contentValues
            )

            uri?.let { imageUri ->
                context.contentResolver.openOutputStream(imageUri)?.use { outputStream ->
                    bitmap.compress(format.toBitmapFormat(), quality, outputStream)
                }

                contentValues.clear()
                contentValues.put(MediaStore.Images.Media.IS_PENDING, 0)
                context.contentResolver.update(imageUri, contentValues, null, null)

                onSaved(imageUri)
            } ?: onSaved(null)
        } catch (e: Exception) {
            Timber.e(e, "Failed to save poster to gallery")
            onSaved(null)
        }
    }
}
