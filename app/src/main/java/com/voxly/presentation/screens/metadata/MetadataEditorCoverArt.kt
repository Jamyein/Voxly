package com.voxly.presentation.screens.metadata

import android.net.Uri
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.SharedTransitionScope.SharedContentState
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.voxly.R
import com.voxly.domain.model.CoverShapeSlot
import com.voxly.presentation.components.AlbumCoverDecodeSize
import com.voxly.presentation.components.applySharedMemoryCache
import com.voxly.presentation.components.CoverTransitionBridge
import com.voxly.presentation.components.createAlbumArtSharedElementKey
import com.voxly.presentation.components.RoleGradientBadge
import com.voxly.presentation.components.rememberRoleAccent
import com.voxly.presentation.theme.emphasizedTitleMedium
import com.voxly.presentation.theme.LocalCoverShapes
import com.voxly.presentation.theme.rememberCoverShapeOverlayClip
import com.voxly.presentation.theme.rememberSharedElementBoundsTransform

/**
 * Album art section for metadata editor.
 *
 * Display source is separated from the edit payload: until the user changes the cover,
 * the stable shared-transition [fallbackUri] is shown (single decode, no second load when
 * the embedded bytes arrive). [albumArt] bytes are still loaded for save/re-encode and become
 * the display source only after the user edits the cover (fallbackUri is then null).
 * Uses Coil for background decoding to prevent main thread jank.
 *
 * @param albumArt Raw cover art bytes from ViewModel (edit payload; shown once the user edits)
 * @param fallbackUri Stable list/shared-transition cover URI, preferred for display until the
 *   user changes the cover. Decoded at [AlbumCoverDecodeSize] with `uri.toString()` as the
 *   Coil memory key so the shared element hits the list row's already-decoded bitmap.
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
    displayedPainterState: MutableState<Painter?>,
    /** True when the user removed the cover: never fall back to the previous painter. */
    coverRemoved: Boolean = false,
    /** Visible content bounds in root coordinates; clips the shared-element overlay under the top bar. */
    overlayClipViewport: State<Rect>? = null,
    sharedContentState: SharedContentState? = null,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedContentScope: AnimatedVisibilityScope? = null,
    /** 共享封面飞入的来源页面槽位（歌曲列表 / 艺术家详情歌曲行）；决定过渡起点形状。 */
    coverShapeFrom: CoverShapeSlot? = null,
    /** 沉浸式内容面板上沿的 root-Y（px）：过渡期间 overlay 封面在面板以下不绘制，避免层级翻转。 */
    sheetCutTopY: State<Float>? = null,
    /** 沉浸式顶栏按钮的 root 坐标：过渡全程按钮都显示在飞行封面之上。 */
    topBarExclusions: State<List<Rect>>? = null,
    modifier: Modifier = Modifier,
) {
    val coverKey = coverTag ?: filePath?.let { createAlbumArtSharedElementKey(it) }
    val context = LocalContext.current
    // 封面风格：沉浸式时封面通栏贴顶、直角不裁切，并按屏幕宽度解码避免上采样发虚。
    val coverConfig = LocalCoverShapes.current
    val immersiveCover = coverConfig.isImmersive(CoverShapeSlot.METADATA_EDITOR)
    // URI 优先：未改封面时显示共享过渡的稳定 URI（单次解码、无二次加载）；
    // 用户改封面后 fallbackUri 置 null，回落到编辑字节。
    val displayModel: Any? = fallbackUri ?: albumArt

    // 空态占位用角色渐变，filePath hash 保证同一文件颜色稳定
    val roleAccent = rememberRoleAccent(filePath ?: "")

    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clickable(onClick = onPickAlbumArt),
            contentAlignment = Alignment.Center
        ) {
            // 统一解码尺寸与缓存 key（同列表行/网格/详情/预加载）：进入编辑器首帧直接命中
            // 内存缓存，不在共享过渡期间重解码，消除闪烁、清晰度跳变与卡帧。
            val coverDisplaySize = if (immersiveCover) {
                LocalConfiguration.current.screenWidthDp.dp.coerceAtLeast(AlbumCoverDecodeSize)
            } else {
                AlbumCoverDecodeSize
            }
            val coverSizePx = with(LocalDensity.current) { coverDisplaySize.roundToPx() }
            val albumArtRequest = remember(displayModel, coverSizePx) {
                displayModel?.let { model ->
                    // 编辑字节必须独立 key，否则会命中旧封面的 URI 缓存。
                    val memoryKey = when (model) {
                        is ByteArray -> "album_art_bytes_${model.contentHashCode()}"
                        is Uri -> model.toString()
                        else -> "album_art_${model.hashCode()}"
                    }
                    ImageRequest.Builder(context)
                        .data(model)
                        .size(coverSizePx)
                        // 首帧由下方 displayedPainterState 占位层绘制；禁用 Coil 的
                        // placeholderMemoryCacheKey，避免同一张缩略图被重复绘制。
                        .applySharedMemoryCache(memoryKey, placeholderKey = null)
                        .build()
                }
            }

            // 形状渐变全部发生在 overlay：`clipInOverlayDuringTransition`（OverlayClip）让框架在
            // 过渡期间逐帧裁剪（首帧即对端来源页所选形状，随后随 bounds 同 spec 渐变到本页所选
            // 形状），本地渲染恒为本页稳态形状。clip 放在 sharedElement **外层**（不进 overlay
            // 录制），避免与 OverlayClip 的 morph 求交削形。
            val coverShape = coverConfig.polygonFor(CoverShapeSlot.METADATA_EDITOR).toShape()
            val sharedModifier = if (
                coverKey != null &&
                sharedContentState != null &&
                sharedTransitionScope != null &&
                animatedContentScope != null
            ) {
                val morphClip = rememberCoverShapeOverlayClip(
                    transition = animatedContentScope.transition,
                    mySlot = CoverShapeSlot.METADATA_EDITOR,
                    otherSlot = coverShapeFrom ?: CoverShapeSlot.SONG_LIST,
                    sheetCutTopY = sheetCutTopY,
                    topBarExclusions = topBarExclusions,
                )
                val overlayClip = if (overlayClipViewport != null) {
                    remember(morphClip, overlayClipViewport) {
                        ViewportClippedOverlayClip(morphClip, overlayClipViewport)
                    }
                } else {
                    morphClip
                }
                with(sharedTransitionScope) {
                    Modifier.sharedElement(
                        sharedContentState,
                        animatedVisibilityScope = animatedContentScope,
                        boundsTransform = rememberSharedElementBoundsTransform(),
                        clipInOverlayDuringTransition = overlayClip
                    )
                }
            } else {
                Modifier
            }

            // 占位层垫底 + onSuccess 门控（分层模式，同 AlbumArtImage）：解码期间不闪空白，
            // 共享过渡结束时若位图尚未解码完成也不会露出空画布。首帧优先复用源端已解码的
            // Painter：加载态下 albumArtRequest 尚为 null 时同样先画真图，绝不落到空封面徽章；
            // 只有用户移除封面（coverRemoved）才彻底放弃旧 Painter。
            var coverImageLoaded by remember(albumArtRequest) { mutableStateOf(false) }
            val placeholderPainter = if (coverRemoved) null else displayedPainterState.value
            // 退出底图：pop 启动的那一帧，退出端的 sharedElement 先停止原位绘制，而进入端
            // （列表行）的 overlay 还没被组合/匹配上，于是编辑器封面位置会空出一帧、露出
            // 页面底色（一瞬灰白直角方块）。在 sharedElement 之下保留一份稳态封面，让退出
            // 期间原位始终有真图垫着，等 overlay 接管后自然叠在上面。
            // 仅在「不是 push 进场中」时显示：push 进场时 targetState == Visible 而
            // currentState 尚未到 Visible（PreEnter），此时若也画底图，目标位置会提前出现
            // 封面、盖过飞行中的共享元素。已落位（currentState == Visible）、退出中
            // （targetState != Visible / currentState == PostExit）都显示，保证 pop 首帧
            // 退出端共享元素停止原位绘制时原位不会空出来。
            val entryTransition = animatedContentScope?.transition
            val enteringPush = entryTransition != null &&
                entryTransition.targetState == EnterExitState.Visible &&
                entryTransition.currentState != EnterExitState.Visible
            val keepSteadyUnderlay = !enteringPush
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(coverShape)
            ) {
                if (keepSteadyUnderlay && placeholderPainter != null) {
                    Image(
                        painter = placeholderPainter,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .then(sharedModifier)
                ) {
                    if (!coverImageLoaded) {
                        if (placeholderPainter != null) {
                            Image(
                                painter = placeholderPainter,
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
                    if (albumArtRequest != null) {
                        AsyncImage(
                            model = albumArtRequest,
                            contentDescription = stringResource(R.string.cd_album_art),
                            // 不加内层 clip：外层 Box 的 settled clip 负责本地渲染，overlay 由
                            // OverlayClip 裁剪——内层 clip 会被录制进 overlay 与 morph 求交削形。
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop,
                            onSuccess = { result ->
                                displayedPainterState.value = result.painter
                                coverImageLoaded = true
                                // 发布到桥：pop 时列表行同步读回同一张 Painter（像素级一致），
                                // 消除共享过渡接管瞬间的占位层 / URI 不一致 / 上采样闪烁。
                                filePath?.let { CoverTransitionBridge.publish(it, result.painter) }
                            },
                            onError = {
                                coverImageLoaded = false
                                displayedPainterState.value = null
                            }
                        )
                    }
                }
            }
        }

        // 形状卡片模式：文件名 pill 在封面下方；沉浸式由外层的内容面板渲染（叠压封面底部）
        if (!immersiveCover) {
            Spacer(modifier = Modifier.height(10.dp))
            MetadataFilePill(
                filePath = filePath,
                formatLabel = formatLabel,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/**
 * 身份 pill：文件名 + 格式，给页面"这是哪首歌"的锚点（不重复可编辑的歌名）。
 * 形状卡片模式位于封面下方；沉浸式模式位于上浮叠压封面的内容面板内。
 */
@Composable
internal fun MetadataFilePill(
    filePath: String?,
    formatLabel: String?,
    modifier: Modifier = Modifier,
) {
    val fileName = filePath?.substringAfterLast('/')
    if (fileName.isNullOrBlank()) return
    Row(
        modifier = modifier,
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

/**
 * Intersects the shared-element overlay clip with the visible content viewport.
 *
 * The overlay is drawn above the whole [SharedTransitionLayout], including the editor's top bar.
 * While an entry/exit bounds transition is still running, scrolling the page moves the shared
 * cover's animated bounds upward; without this clip it would be drawn over the top bar instead
 * of sliding beneath it. Once the transition settles the element renders in place and is clipped
 * by the content Surface anyway.
 */
private class ViewportClippedOverlayClip(
    private val delegate: SharedTransitionScope.OverlayClip,
    private val viewport: State<Rect>,
) : SharedTransitionScope.OverlayClip {
    private val clippedPath = Path()
    private val viewportPath = Path()

    override fun getClipPath(
        sharedContentState: SharedContentState,
        bounds: Rect,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Path? {
        val basePath = delegate.getClipPath(sharedContentState, bounds, layoutDirection, density)
            ?: return null
        val viewportBounds = viewport.value
        if (viewportBounds.width <= 0f || viewportBounds.height <= 0f) return basePath
        viewportPath.reset()
        viewportPath.addRect(viewportBounds)
        clippedPath.reset()
        clippedPath.op(basePath, viewportPath, PathOperation.Intersect)
        return clippedPath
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
