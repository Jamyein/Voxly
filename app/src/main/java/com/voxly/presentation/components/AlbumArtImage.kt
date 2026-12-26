package com.voxly.presentation.components

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.Image
import coil3.BitmapImage
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.voxly.R
import com.voxly.data.local.cover.CoverPaletteIdentity
import com.voxly.data.local.cover.CoverPaletteRepository
import com.voxly.data.local.cover.CoverUriProvider
import com.voxly.data.local.cover.coverPaletteRepository
import com.voxly.presentation.icons.AppIcon
import com.voxly.presentation.icons.appIconPainter

/**
 * Apply a shared memory cache key to an [ImageRequest] for both the resolved bitmap and the
 * placeholder. This keeps the list-page and detail-page renders pointing at the same cached entry,
 * so the detail page can display the bitmap that the list page already decoded.
 *
 * @param memoryKey non-null key used for the actual bitmap lookup
 * @param placeholderKey optional key used for the placeholder drawable. When `null`, Coil falls
 *   back to its default placeholder behaviour (no shared key). Defaults to [memoryKey] so callers
 *   that want the same key for both can pass a single argument.
 */
internal fun ImageRequest.Builder.applySharedMemoryCache(
    memoryKey: String,
    placeholderKey: String? = memoryKey,
): ImageRequest.Builder = apply {
    memoryCacheKey(memoryKey)
    placeholderMemoryCacheKey(placeholderKey)
}

/**
 * 专辑封面的统一目标解码尺寸（dp）。共享过渡的位图复用依赖"一个 URI 一个解码尺寸"：
 * Coil 的 MemoryCache.Key 不含尺寸、INEXACT 兼容范围是 [0.5x, 2x]，若各渲染点自行推断尺寸，
 * 详情页（240dp）会命中列表/预加载的小尺寸条目并上采样发虚。因此列表行、网格、详情、
 * 元数据编辑器、首屏预加载、滚动预加载全部引用此常量；未来调整只改这一处。
 */
internal val AlbumCoverDecodeSize: Dp = 240.dp

@Composable
fun NetworkCoverImage(
    url: String?,
    contentDescription: String? = null,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    size: Dp = 200.dp,
    placeholder: @Composable () -> Unit = {
        Box(
            modifier = modifier,
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = appIconPainter(AppIcon.MusicNote),
                contentDescription = stringResource(R.string.cd_no_cover),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(24.dp)
            )
        }
    }
) {
    if (url.isNullOrBlank()) {
        placeholder()
        return
    }

    val px = with(LocalDensity.current) { size.roundToPx() }
    AsyncImage(
        model = ImageRequest.Builder(LocalContext.current)
            .data(url)
            .size(px)
            .crossfade(true)
            .build(),
        contentDescription = contentDescription,
        modifier = modifier,
        contentScale = contentScale,
        onError = { /* silently fail for network images */ }
    )
}

@Composable
fun AlbumArtImage(
    albumId: Long? = null,
    filePath: String? = null,
    contentDescription: String? = null,
    modifier: Modifier = Modifier,
    size: Dp = 64.dp,
    contentScale: ContentScale = ContentScale.Crop,
    crossfade: Boolean = false,
    preResolvedUri: Uri? = null,
    shimmerWhileLoading: Boolean = true,
    clipShape: Shape? = null,
    onSuccess: ((AsyncImagePainter.State.Success) -> Unit)? = null,
    // 共享过渡首帧复用源端（列表/网格）已解码的 Painter，原位图就绪即消失。
    handoffPainter: Painter? = null,
    placeholder: @Composable () -> Unit = { DefaultAlbumArtPlaceholder(size = size) }
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val coverUriProvider = remember(context) { CoverUriProvider(context) }
    val paletteRepository = remember(context) { context.coverPaletteRepository() }

    // A pre-warmed cover resolves synchronously from CoverUriProvider's caches; starting from that
    // URI lets the request (and the memory-cache probe below) run on the very first composition
    // instead of spending a frame or more on the async resolution path.
    val peekedCover = remember(albumId, filePath, preResolvedUri) {
        preResolvedUri?.let { CoverUriProvider.PeekResult.Found(it) }
            ?: coverUriProvider.peekCover(albumId, filePath)
    }
    var model by remember(albumId, filePath, preResolvedUri) {
        mutableStateOf((peekedCover as? CoverUriProvider.PeekResult.Found)?.uri)
    }
    var isLoading by remember(albumId, filePath, preResolvedUri) {
        mutableStateOf(peekedCover is CoverUriProvider.PeekResult.Unknown)
    }
    var loadFailed by remember(albumId, filePath, preResolvedUri) { mutableStateOf(false) }
    // True once Coil has drawn the bitmap. Gates the placeholder layer so it
    // disappears only after the image actually rendered (memory-cache hits set
    // it in the same frame — no placeholder flash at all).
    var imageLoaded by remember(albumId, filePath, preResolvedUri) { mutableStateOf(false) }

    LaunchedEffect(albumId, filePath, coverUriProvider, preResolvedUri) {
        if (model == null && isLoading) {
            isLoading = true
            loadFailed = false
            imageLoaded = false
            model = coverUriProvider.getCoverUri(albumId = albumId, filePath = filePath)
            isLoading = false
        }
    }

    val asyncModifier = if (clipShape != null) {
            Modifier.fillMaxSize().clip(clipShape)
        } else {
            Modifier.fillMaxSize()
        }

    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        // Built once per (uri, size, crossfade): rebuilding dropped Coil's memory-cache key
        // reuse on every recomposition of the row.
        val px = with(density) { size.roundToPx() }
        val imageRequest = remember(model, px, crossfade) {
            model?.let { uri -> coverImageRequest(context, uri, px, crossfade) }
        }
        // Coil only delivers a memory-cache hit asynchronously, so a freshly composed row whose
        // cover is already warm would still show one frame of placeholder. Probing synchronously
        // lets the warm bitmap paint on the first frame; AsyncImage takes over invisibly.
        val cachedPainter = remember(imageRequest) {
            imageRequest?.let { request -> cachedCoverPainter(context, request, px) }
        }

        // Placeholder layer — stays composed UNDER the AsyncImage until the
        // bitmap has drawn. Previously the branches were exclusive, so the
        // moment the URI resolved the shimmer vanished into Coil's empty
        // painter (AsyncImage has no placeholder): a blank box flashed before
        // the crossfade. Layering removes that gap by construction.
        when {
            !imageLoaded && handoffPainter != null -> Image(
                painter = handoffPainter,
                contentDescription = contentDescription,
                modifier = asyncModifier,
                contentScale = contentScale
            )
            loadFailed -> placeholder()
            !imageLoaded && cachedPainter != null -> Image(
                painter = cachedPainter,
                contentDescription = contentDescription,
                modifier = asyncModifier,
                contentScale = contentScale
            )
            // Resolution finished without a cover URI: this artwork simply has none, so show the
            // caller's steady "no cover" placeholder instead of a frozen shimmer block.
            model == null && !isLoading -> placeholder()
            !imageLoaded -> {
                if (shimmerWhileLoading) {
                    ShimmerAlbumArtPlaceholder(isAnimating = isLoading && !loadFailed)
                } else {
                    placeholder()
                }
            }
        }

        if (imageRequest != null && !loadFailed) {
            AsyncImage(
                    model = imageRequest,
                    contentDescription = contentDescription,
                    modifier = asyncModifier.focusable(false),
                    contentScale = contentScale,
                    onError = { loadFailed = true },
                    onSuccess = { result ->
                        imageLoaded = true
                        onSuccess?.invoke(result)
                        // Warm the editor palette from the already-decoded cover while the row is
                        // on screen: tapping in then gets its final dynamic colors on the very
                        // first frame (no theme swap during the shared-element transition).
                        // Fire-and-forget on a bounded background queue; the identity is
                        // content-addressed so the editor lookup (and other rows sharing the
                        // same artwork) hit the same entry.
                        prewarmCoverPalette(paletteRepository, model, result.result.image)
                    }
                )
        }
    }
}

/**
 * Best-effort palette warmup from a loaded cover. Only software-displayable bitmaps can feed
 * Palette; hardware bitmaps are converted on the repository's background worker.
 */
private fun prewarmCoverPalette(
    repository: CoverPaletteRepository,
    model: Any?,
    image: Image?,
) {
    val bitmap = (image as? BitmapImage)?.bitmap ?: return
    repository.prewarm(CoverPaletteIdentity.forModel(model), bitmap)
}

@Composable
fun DefaultAlbumArtPlaceholder(
    modifier: Modifier = Modifier,
    size: Dp = 64.dp
) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            painter = appIconPainter(AppIcon.MusicNote),
            contentDescription = stringResource(R.string.cd_no_cover),
            tint = MaterialTheme.colorScheme.outline,
            modifier = Modifier.size(size.coerceAtMost(24.dp))
        )
    }
}

@Composable
fun ShimmerAlbumArtPlaceholder(
    modifier: Modifier = Modifier,
    shape: Shape = MaterialTheme.shapes.small,
    isAnimating: Boolean = true
) {
    if (!isAnimating) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceVariant)
        )
        return
    }

    // Delegate to the shared shimmer primitive so the keyframes/colors live in one place.
    ShimmerBox(
        modifier = modifier.fillMaxSize(),
        shape = shape
    )
}
