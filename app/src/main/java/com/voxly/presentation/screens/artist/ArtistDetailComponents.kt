package com.voxly.presentation.screens.artist

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.voxly.domain.model.AudioFile
import com.voxly.presentation.components.AlbumArtImage
import com.voxly.presentation.components.CoverTransitionBridge
import com.voxly.presentation.components.DefaultAlbumArtPlaceholder
import com.voxly.presentation.components.createAlbumArtSharedElementKey
import com.voxly.presentation.components.createArtistAvatarSharedElementKey
import com.voxly.presentation.components.createArtistNameSharedElementKey
import com.voxly.presentation.components.createAlbumCoverSharedElementKey

import timber.log.Timber
import com.voxly.presentation.theme.ExpressiveTypography
import com.voxly.presentation.theme.rememberSharedElementBoundsTransform
import com.voxly.presentation.theme.rememberSharedElementTextBoundsTransform
import com.voxly.presentation.theme.MaterialShapes
import com.voxly.presentation.theme.rememberCoverMorphOverlayClip

/**
 * Hero 区域：杂志大字报风格
 *
 * - 超大艺术家名字（57sp+ ExtraBold）占据主导
 * - 小头像（64dp）+ 横向统计标签
 * - 大量留白，排版驱动
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalSharedTransitionApi::class)
@Composable
fun HeroSection(
    artistName: String,
    coverPath: String?,
    coverAlbumId: Long?,
    songCount: Int,
    albumCount: Int,
    modifier: Modifier = Modifier,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null
) {
    // 离开详情页（pop 回列表后）清理桥条目——列表项在过渡期间早已读走，此处清除避免长持位图。
    DisposableEffect(coverPath) {
        onDispose { coverPath?.let { CoverTransitionBridge.clear(it) } }
    }
    val canUseSharedTransition = sharedTransitionScope != null && animatedVisibilityScope != null
    val artistNameKey = createArtistNameSharedElementKey(artistName)
    val avatarShape = MaterialShapes.Sunny.toShape()
    // 首帧复用列表头像已解码的 Painter，原图就绪后自动切换。
    val handoffPainter = remember(coverPath) { CoverTransitionBridge.takeSource(coverPath) }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp)
    ) {
        Text(
            text = artistName,
            style = ExpressiveTypography.EmphasizedDisplay.copy(
                fontSize = 64.sp,
                lineHeight = 68.sp,
                letterSpacing = (-1.5).sp
            ),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = if (canUseSharedTransition) {
                with(sharedTransitionScope) {
                    // 文本共享过渡必须用 sharedBounds + scaleToBounds：按自然尺寸测量后整体缩放，
                    // 过渡中不会重新排版（小宽度下 64sp 会省略成 "..." 再跳变完整名）。
                    Modifier.sharedBounds(
                        rememberSharedContentState(key = artistNameKey),
                        animatedVisibilityScope = animatedVisibilityScope,
                        boundsTransform = rememberSharedElementTextBoundsTransform(),
                        resizeMode = SharedTransitionScope.ResizeMode.scaleToBounds()
                    )
                }
            } else Modifier
        )

        Spacer(modifier = Modifier.height(16.dp))

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Box(
                modifier = if (canUseSharedTransition) {
                    with(sharedTransitionScope) {
                        Modifier
                            .size(64.dp)
                            // Settled shadow/clip stay outside the recorded shared element so the
                            // target-only shadow never flashes into the overlay on pop.
                            .shadow(4.dp, shape = avatarShape)
                            .clip(avatarShape)
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .sharedElement(
                                rememberSharedContentState(key = createArtistAvatarSharedElementKey(artistName)),
                                animatedVisibilityScope = animatedVisibilityScope
                            )
                    }
                } else {
                    Modifier
                        .size(64.dp)
                        .shadow(4.dp, shape = avatarShape)
                        .clip(avatarShape)
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                }
            ) {
                if (!coverPath.isNullOrBlank() || coverAlbumId != null) {
                    AlbumArtImage(
                        filePath = coverPath,
                        albumId = coverAlbumId,
                        contentDescription = artistName,
                        // 解码尺寸对齐列表网格瓦片（ArtistGridItem 也用 200.dp）：发布的桥 Painter
                        // 在网格瓦片上原生分辨率不发虚，且与网格同 URI 同尺寸复用同一 Coil 条目。
                        // 详情页 64dp 显示由 painter 下采样，视觉不变。
                        size = 200.dp,
                        modifier = Modifier.fillMaxSize(),
                        clipShape = avatarShape,
                        handoffPainter = handoffPainter,
                        // 封面连续性桥：pop 回列表时网格项按 artist.coverPath 同步读回这张
                        // Painter（与网格项同源同 URI），盖住其异步重加载的 shimmer 占位层。
                        onSuccess = { result ->
                            coverPath?.let { CoverTransitionBridge.publish(it, result.painter) }
                        }
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(24.dp)
            ) {
                StatItem(number = songCount, label = "歌曲")
                StatItem(number = albumCount, label = "专辑")
            }
        }
    }
}

/**
 * 统计项 — 杂志风格（大数字 + 小标签）
 */
@Composable
private fun StatItem(
    number: Int,
    label: String
) {
    Column(
        horizontalAlignment = Alignment.Start
    ) {
        Text(
            text = number.toString(),
            style = MaterialTheme.typography.titleLarge.copy(
                fontWeight = FontWeight.Bold
            ),
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                letterSpacing = 1.sp
            ),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/**
 * 分区标题 — 杂志风格标签（大写、宽字距、小字号）
 */
@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier
) {
    Text(
        text = title.uppercase(),
        style = MaterialTheme.typography.labelLarge.copy(
            letterSpacing = 2.sp,
            fontWeight = FontWeight.SemiBold
        ),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 16.dp)
    )
}

/**
 * 歌曲列表项（保留左侧小封面）
 *
 * 使用 M3E ListItem，高度 64dp
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalSharedTransitionApi::class)
@Composable
fun SongListItem(
    audioFile: AudioFile,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null
) {
    val coverKey = createAlbumArtSharedElementKey(audioFile.path)
    val canUseSharedTransition = sharedTransitionScope != null && animatedVisibilityScope != null
    // 形状渐变只发生在 overlay（OverlayClip 逐帧裁剪）：pop 重入首帧即对端圆角方形，零门控；
    // 本地渲染恒为稳态 Cookie（clip 在 sharedElement 外层，不进 overlay 录制）。
    val settledCookieShape = MaterialShapes.Cookie9Sided.toShape()

    ListItem(
        modifier = modifier.clickable(onClick = onClick),
        colors = ListItemDefaults.colors(
            containerColor = androidx.compose.ui.graphics.Color.Transparent
        ),
        leadingContent = {
            Box(
                modifier = if (canUseSharedTransition) {
                    val coverSharedState = with(sharedTransitionScope) { rememberSharedContentState(key = coverKey) }
                    val morphClip = rememberCoverMorphOverlayClip(animatedVisibilityScope.transition, settled = 0f)
                    with(sharedTransitionScope) {
                        Modifier
                            .size(48.dp)
                            .clip(settledCookieShape)
                            .sharedElement(
                                coverSharedState,
                                animatedVisibilityScope = animatedVisibilityScope,
                                boundsTransform = rememberSharedElementBoundsTransform(),
                                clipInOverlayDuringTransition = morphClip
                            )
                    }
                } else {
                    Modifier
                        .size(48.dp)
                        .clip(settledCookieShape)
                }
            ) {
                AlbumArtImage(
                    filePath = audioFile.path,
                    albumId = audioFile.coverAlbumId,
                    contentDescription = audioFile.metadata.title,
                    size = 48.dp,
                    modifier = Modifier.fillMaxSize(),
                    onSuccess = { result ->
                        CoverTransitionBridge.publishSource(audioFile.path, result.painter)
                    }
                )
                // 封面连续性桥：pop 时同步读编辑器封面 Painter（像素级同一），盖住行侧异步占位层。
                CoverTransitionBridge.coverByPath[audioFile.path]?.let { painter ->
                    Image(
                        painter = painter,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                }
            }
        },
        content = {
            Text(
                text = audioFile.metadata.getDisplayTitle(audioFile.name),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        supportingContent = {
            Text(
                text = "${audioFile.metadata.artist ?: ""} · ${audioFile.metadata.album ?: ""}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        trailingContent = {
            Surface(
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer
            ) {
                Text(
                    text = audioFile.getFormattedDuration(),
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
        }
    )
}
