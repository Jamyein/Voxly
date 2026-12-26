package com.voxly.presentation.components

import android.content.Context
import android.net.Uri
import androidx.compose.ui.graphics.painter.Painter
import coil3.compose.asPainter
import coil3.imageLoader
import coil3.memory.MemoryCache
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.size.Precision
import coil3.size.Scale

/**
 * The single request contract shared by every cover surface (song rows, album/artist grids,
 * detail heroes), the first-screen pre-warmers and the scroll pre-loader.
 *
 * Coil keys its memory cache by [ImageRequest.memoryCacheKey] plus extras, not by size, so the
 * renderer and the pre-warmers MUST build through this factory: any drift in key, precision or
 * scale silently turns a warm cover into a miss — and a miss is exactly the one-frame placeholder
 * flash this file exists to prevent.
 */
internal fun coverImageRequest(
    context: Context,
    uri: Uri,
    sizePx: Int,
    crossfade: Boolean = false,
): ImageRequest = ImageRequest.Builder(context)
    .data(uri)
    .size(sizePx)
    .precision(Precision.INEXACT)
    .scale(Scale.FILL)
    .crossfade(crossfade)
    .applySharedMemoryCache(coverMemoryCacheKey(uri))
    .build()

/** Memory cache key of [uri]; the URI already content-addresses embedded/edited artwork. */
internal fun coverMemoryCacheKey(uri: Uri): String = uri.toString()

/**
 * Synchronous, allocation-light lookup of an already-decoded cover in Coil's memory cache.
 *
 * `AsyncImage` resolves every request (even a memory-cache hit) through a coroutine, so a freshly
 * composed row whose cover is already warm still draws one frame of placeholder before the painter
 * lands. Probing here lets [AlbumArtImage] draw the cached painter on its very first frame; the
 * asynchronous request then takes over invisibly and removes the hand-off layer on success.
 *
 * Only call on the main thread during composition; [MemoryCache.get] is an O(1) LRU read.
 */
internal fun cachedCoverPainter(context: Context, request: ImageRequest, targetPx: Int): Painter? {
    val key = request.memoryCacheKey ?: return null
    val cached = context.imageLoader.memoryCache?.get(MemoryCache.Key(key, request.memoryCacheKeyExtras))
        ?: return null
    // Mirror Coil's precision=INEXACT validity rule: it only reuses an entry that is at least
    // as large as the target. A smaller entry (e.g. an artist row pre-warmed at 48dp under the
    // same URI key, requested by the 200dp grid tile) must go through the async decode instead
    // of being upscaled for a frame and then swapped out.
    val isSampled = cached.extras[EXTRA_IS_SAMPLED] as? Boolean ?: false
    if (!isSampled) return cached.image.asPainter(context)
    if (minOf(cached.image.width, cached.image.height) < targetPx - 1) return null
    return cached.image.asPainter(context)
}

/** Coil's memory-cache extras key marking a downsampled decode (`MemoryCacheService`). */
private const val EXTRA_IS_SAMPLED = "coil#is_sampled"
