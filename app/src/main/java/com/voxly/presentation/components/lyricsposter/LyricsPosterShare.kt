package com.voxly.presentation.components.lyricsposter

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.voxly.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 海报分享 / 保存。压缩与文件写入全部在 Dispatchers.IO，调用方不阻塞主线程。 */
object LyricsPosterShare {

    private const val POSTER_FOLDER = "lyrics_posters"

    enum class PosterExportFormat(val displayName: String, val fileExtension: String, val mimeType: String) {
        PNG("PNG", "png", "image/png"),
        JPEG("JPEG", "jpg", "image/jpeg");

        fun toBitmapFormat(): Bitmap.CompressFormat = when (this) {
            PNG -> Bitmap.CompressFormat.PNG
            JPEG -> Bitmap.CompressFormat.JPEG
        }
    }

    suspend fun sharePoster(
        context: Context,
        bitmap: Bitmap,
        title: String,
        format: PosterExportFormat = PosterExportFormat.PNG,
        quality: Int = 100,
    ) = withContext(Dispatchers.IO) {
        val file = saveToCache(context, bitmap, title, format, quality)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = format.mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "${context.getString(R.string.share_lyrics_poster)} - $title")
            clipData = ClipData.newUri(context.contentResolver, "Lyrics Poster", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(intent, context.getString(R.string.share_poster)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        withContext(Dispatchers.Main) { context.startActivity(chooser) }
    }

    suspend fun savePosterToGallery(
        context: Context,
        bitmap: Bitmap,
        title: String,
        format: PosterExportFormat = PosterExportFormat.PNG,
        quality: Int = 100,
    ): Uri? = withContext(Dispatchers.IO) {
        try {
            val fileName = "${safeName(title)}_${timestamp()}.${format.fileExtension}"
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, format.mimeType)
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Voxly")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: return@withContext null
            context.contentResolver.openOutputStream(uri)?.use { out ->
                bitmap.compress(format.toBitmapFormat(), quality, out)
            }
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            context.contentResolver.update(uri, values, null, null)
            uri
        } catch (e: Exception) {
            Timber.e(e, "Failed to save poster to gallery")
            null
        }
    }

    /** 加时间戳，避免同名歌曲反复分享覆盖同一个缓存文件。 */
    private fun saveToCache(
        context: Context,
        bitmap: Bitmap,
        title: String,
        format: PosterExportFormat,
        quality: Int,
    ): File {
        val dir = File(context.cacheDir, POSTER_FOLDER).apply { if (!exists()) mkdirs() }
        val file = File(dir, "${safeName(title)}_${timestamp()}.${format.fileExtension}")
        FileOutputStream(file).use { out -> bitmap.compress(format.toBitmapFormat(), quality, out) }
        return file
    }

    private fun safeName(title: String): String =
        title.replace(Regex("[^a-zA-Z0-9\\u4e00-\\u9fa5]"), "_").take(30)

    private fun timestamp(): String =
        SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.getDefault()).format(Date())
}
