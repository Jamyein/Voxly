package com.voxly.presentation.screens.metadata

import android.net.Uri
import android.os.Build
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.voxly.R
import com.voxly.presentation.components.applySharedMemoryCache
import com.voxly.presentation.components.CoverTransitionBridge
import com.voxly.presentation.components.createAlbumArtSharedElementKey
import com.voxly.presentation.components.RoleGradientBadge
import com.voxly.presentation.components.rememberRoleAccent
import com.voxly.presentation.theme.emphasizedTitleMedium
import com.voxly.presentation.theme.rememberCoverMorphOverlayClip
import com.voxly.presentation.theme.rememberSharedElementBoundsTransform
import com.voxly.presentation.theme.rememberSettledCoverShape

/**
 * Album art section for metadata editor.
 *
 * Displays the original cover art from the audio file without any caching
 * or compression. Shows the exact bytes stored in the file's metadata.
 * Uses Coil for background decoding to prevent main thread jank.
 *
 * @param albumArt Raw cover art bytes from ViewModel (direct from audio file)
 * @param fallbackUri MediaStore album-art URI fallback (shown if no embedded cover). Loaded via
 *   Coil at display resolution — the old path used a pre-decoded 300px Bitmap, which was
 *   upscaled ~3x on the full-width cover (blurry).
 * @param onPickAlbumArt Callback to open album art picker
 * @param coverTag Optional shared element transition tag
 * @param onZoomAlbumArt Callback to zoom/view the cover art
 * @param onRotateAlbumArt Callback to rotate the cover art
 * @param onRemoveAlbumArt Callback to remove the album art
 * @param filePath File path for shared element transition key
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalSharedTransitionApi::class)
@Composable
fun AlbumArtSection(
    albumArt: ByteArray?,
    fallbackUri: Uri? = null,
    onPickAlbumArt: () -> Unit,
    coverTag: String? = null,
    onZoomAlbumArt: () -> Unit,
    onRotateAlbumArt: () -> Unit,
    onRemoveAlbumArt: () -> Unit,
    filePath: String? = null,
    formatLabel: String? = null,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedContentScope: AnimatedVisibilityScope? = null
) {
    val coverKey = coverTag ?: filePath?.let { createAlbumArtSharedElementKey(it) }
    val context = LocalContext.current
    val shape = MaterialTheme.shapes.extraLarge
    val isAndroid12Plus = remember { Build.VERSION.SDK_INT >= Build.VERSION_CODES.S }
    val displayModel: Any? = albumArt ?: fallbackUri

    // 空态占位用角色渐变，filePath hash 保证同一文件颜色稳定
    val roleAccent = rememberRoleAccent(filePath ?: "")

    Column(modifier = Modifier.fillMaxWidth()) {
        // 离开编辑器（pop 完成后）清理桥条目——列表行在过渡期间早已读走，此处清除只是避免长持位图。
        DisposableEffect(filePath) {
            onDispose { filePath?.let { CoverTransitionBridge.clear(it) } }
        }
        // 进入编辑器首帧复用列表行已解码的 Painter；原图异步就绪后自动切换到全宽解码结果。
        val handoffPainter = remember(filePath) { CoverTransitionBridge.takeSource(filePath) }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clickable(onClick = onPickAlbumArt),
            contentAlignment = Alignment.Center
        ) {
            // 共享过渡期间 AsyncImage 先按源端（列表行）小尺寸测量；不固定 size 时 Coil 会按缩略图
            // 分辨率解码并缓存，动画结束后布局长到全宽也不会重解码 → 一直放大发虚。
            val screenWidthDp = LocalConfiguration.current.screenWidthDp
            val coverSizePx = with(LocalDensity.current) { (screenWidthDp.dp - 32.dp).roundToPx() }
            val albumArtRequest = remember(displayModel, coverKey, coverSizePx) {
                displayModel?.let { model ->
                    // Edited bytes must not reuse the fallback URI's shared transition key:
                    // Coil would return the cached old cover before decoding the new bytes.
                    val memoryKey = when (model) {
                        is ByteArray -> "album_art_bytes_${model.contentHashCode()}"
                        is Uri -> coverKey ?: "album_art_$model"
                        else -> coverKey ?: "album_art_${model.hashCode()}"
                    }
                    // 首帧复用列表行写入的缩略图缓存（key = uri.toString()），避免共享过渡
                    // 期间解码全宽原图时露出 EmptyAlbumArtContent 音符徽章；最终图仍按全宽解码。
                    val placeholderKey = (model as? Uri)?.toString()
                    ImageRequest.Builder(context)
                        .data(model)
                        .size(coverSizePx)
                        .applySharedMemoryCache(memoryKey, placeholderKey = placeholderKey)
                        .build()
                }
            }

            if (isAndroid12Plus && albumArtRequest != null) {
                AsyncImage(
                    model = albumArtRequest,
                    contentDescription = null,
                    modifier = Modifier
                        .matchParentSize()
                        .graphicsLayer {
                            scaleX = 0.84f
                            scaleY = 0.84f
                            translationY = 34.dp.toPx()
                            alpha = 0.82f
                        }
                        .clip(shape)
                        .blur(
                            // Full-screen Gaussian blur re-rasterizes on every layer invalidation
                            // (album-art load, layout change) and cost grows with radius — 44dp on a
                            // matchParentSize layer causes frame spikes right as the editor appears.
                            // 16dp keeps the soft backdrop while cutting the kernel cost ~7x.
                            radius = 16.dp,
                            edgeTreatment = BlurredEdgeTreatment.Unbounded
                        ),
                    contentScale = ContentScale.Crop
                )
            }

            // 形状渐变全部发生在 overlay：`clipInOverlayDuringTransition`（OverlayClip）让框架在
            // 过渡期间逐帧裁剪（首帧即对端形状 = 列表行 Cookie，随后随 bounds 同 spec 渐变到
            // 本端圆角方形），本地渲染恒为稳态圆角方形。clip 放在 sharedElement **外层**（不进
            // overlay 录制），避免与 OverlayClip 的 morph 求交削形。
            val coverShape = rememberSettledCoverShape()
            val sharedModifier = if (coverKey != null && sharedTransitionScope != null && animatedContentScope != null) {
                val morphClip = rememberCoverMorphOverlayClip(
                    animatedContentScope.transition,
                    settled = 1f
                )
                val sharedState = with(sharedTransitionScope) { rememberSharedContentState(key = coverKey) }
                with(sharedTransitionScope) {
                    Modifier.sharedElement(
                        sharedState,
                        animatedVisibilityScope = animatedContentScope,
                        boundsTransform = rememberSharedElementBoundsTransform(),
                        clipInOverlayDuringTransition = morphClip
                    )
                }
            } else {
                Modifier
            }

            // 占位层垫底 + onSuccess 门控（分层模式，同 AlbumArtImage）：解码期间不闪空白，
            // 共享过渡结束时若位图尚未解码完成也不会露出空画布。
            var coverImageLoaded by remember(albumArtRequest) { mutableStateOf(false) }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(coverShape)
                    .then(sharedModifier)
            ) {
                if (albumArtRequest != null) {
                    if (!coverImageLoaded) {
                        if (handoffPainter != null) {
                            Image(
                                painter = handoffPainter,
                                contentDescription = null,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                        } else {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                EmptyAlbumArtContent(
                                    accent = roleAccent.accent,
                                    onAccent = roleAccent.onAccent
                                )
                            }
                        }
                    }
                    AsyncImage(
                        model = albumArtRequest,
                        contentDescription = stringResource(R.string.cd_album_art),
                        // 不加内层 clip：外层 Box 的 settled clip 负责本地渲染，overlay 由
                        // OverlayClip 裁剪——内层 clip 会被录制进 overlay 与 morph 求交削形。
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                        onSuccess = { result ->
                            coverImageLoaded = true
                            // 发布到桥：pop 时列表行同步读回同一张 Painter（像素级一致），
                            // 消除共享过渡接管瞬间的占位层 / URI 不一致 / 上采样闪烁。
                            filePath?.let { CoverTransitionBridge.publish(it, result.painter) }
                        },
                        onError = { coverImageLoaded = false }
                    )
                } else {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        EmptyAlbumArtContent(
                            accent = roleAccent.accent,
                            onAccent = roleAccent.onAccent
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // 身份 pill：文件名 + 格式，给页面"这是哪首歌"的锚点（不重复可编辑的歌名）
        val fileName = filePath?.substringAfterLast('/')
        if (!fileName.isNullOrBlank()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center
            ) {
                Surface(
                    shape = MaterialTheme.shapes.extraLarge,
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            painter = com.voxly.presentation.icons.appIconPainter(com.voxly.presentation.icons.AppIcon.AudioFile),
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (formatLabel.isNullOrBlank()) fileName else "${fileName.substringBeforeLast('.')} · $formatLabel",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

/**
 * Empty album art placeholder content.
 * Cookie9Sided 角色渐变徽章 + 大字，呼应专辑/艺术家占位语言。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun EmptyAlbumArtContent(
    accent: Color = MaterialTheme.colorScheme.tertiary,
    onAccent: Color = MaterialTheme.colorScheme.onTertiary
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.padding(16.dp)
    ) {
        RoleGradientBadge(
            painter = com.voxly.presentation.icons.appIconPainter(com.voxly.presentation.icons.AppIcon.MusicNote),
            contentDescription = stringResource(R.string.cd_album_art),
            accent = accent,
            onAccent = onAccent,
            badgeSize = 72.dp,
            iconSize = 32.dp
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.tap_to_add_album_art),
            style = emphasizedTitleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/**
 * Cover candidate thumbnail for online cover search results.
 */
@Composable
fun CoverCandidateThumbnail(
    coverArtUrl: String?,
    modifier: Modifier = Modifier
) {
    AsyncImage(
        model = ImageRequest.Builder(LocalContext.current)
            .data(coverArtUrl)
            .crossfade(true)
            .build(),
        contentDescription = stringResource(R.string.cd_cover_thumbnail),
        modifier = modifier,
        contentScale = ContentScale.Crop,
    )
}
