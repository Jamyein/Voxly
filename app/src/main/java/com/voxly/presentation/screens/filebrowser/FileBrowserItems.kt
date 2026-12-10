package com.voxly.presentation.screens.filebrowser

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.style.ExperimentalFoundationStyleApi
import androidx.compose.foundation.style.rememberUpdatedStyleState
import androidx.compose.foundation.style.styleable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.voxly.R
import com.voxly.domain.model.AlbumGroup
import com.voxly.domain.model.ArtistGroup
import com.voxly.presentation.components.AlbumArtImage
import com.voxly.presentation.components.AlbumCoverDecodeSize
import com.voxly.presentation.components.CoverTransitionBridge
import com.voxly.presentation.components.rememberRoleAccent
import com.voxly.presentation.components.roleAccentGradient
import com.voxly.presentation.components.DefaultAlbumArtPlaceholder
import com.voxly.presentation.components.createAlbumCoverSharedElementKey
import com.voxly.presentation.components.createAlbumTitleSharedElementKey
import com.voxly.presentation.components.createAlbumArtistTextSharedElementKey
import com.voxly.presentation.components.createArtistAvatarSharedElementKey
import com.voxly.presentation.icons.AppIcon
import com.voxly.presentation.icons.appIconPainter
import com.voxly.presentation.screens.album.albumDisplayName
import com.voxly.presentation.screens.album.getAlbumDisplayYearString
import com.voxly.presentation.theme.MaterialShapes
import com.voxly.presentation.theme.rememberCornerMorphOverlayClip
import com.voxly.presentation.theme.rememberSharedElementBoundsTransform
import com.voxly.presentation.theme.rememberSharedElementTextBoundsTransform
import com.voxly.presentation.theme.rememberSharedElementTitleBoundsTransform
import com.voxly.presentation.theme.VoxlyStyles
import timber.log.Timber

@Composable
internal fun BatchMenuItem(
    icon: AppIcon,
    label: String,
    onClick: () -> Unit
) {
    ListItem(
        content = { Text(label) },
        leadingContent = {
            Icon(
                painter = appIconPainter(icon),
                contentDescription = label,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        modifier = Modifier.clickable(onClick = onClick),
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surface)
    )
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun AlbumListItem(
    album: AlbumGroup,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        ),
        onClick = onClick
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(MaterialTheme.shapes.small),
                contentAlignment = Alignment.Center
            ) {
                val coverFile = album.files.firstOrNull { it.coverAlbumId != null }
                    ?: album.files.firstOrNull()
                if (coverFile != null) {
                    AlbumArtImage(
                        filePath = coverFile.path,
                        albumId = coverFile.coverAlbumId,
                        contentDescription = null,
                        size = 48.dp,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    DefaultAlbumArtPlaceholder(size = 48.dp)
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = albumDisplayName(album.name),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = album.albumArtist ?: stringResource(R.string.unknown_album_artist),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = stringResource(R.string.track_count, album.files.size),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline
            )
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class, ExperimentalFoundationStyleApi::class)
@Composable
internal fun AlbumGridItem(
    album: AlbumGroup,
    onClick: () -> Unit,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null
) {
    val coverFile = remember(album) {
        album.files.firstOrNull { it.coverAlbumId != null }
            ?: album.files.firstOrNull()
    }
    val albumYear = remember(album) { getAlbumDisplayYearString(album) }
    val trackCountText = stringResource(R.string.track_count, album.files.size)
    val albumCoverKey = createAlbumCoverSharedElementKey(album.name, album.albumArtist)
    val albumTitleKey = createAlbumTitleSharedElementKey(album.name, album.albumArtist)
    val albumArtistKey = album.albumArtist?.let { createAlbumArtistTextSharedElementKey(album.name, album.albumArtist) }
    val infoRestText = remember(album, albumYear, trackCountText) {
        buildString {
            append(trackCountText)
            if (albumYear != null) {
                append(" · ")
                append(albumYear)
            }
        }
    }
    val canUseSharedTransition = sharedTransitionScope != null && animatedVisibilityScope != null

    // 封面圆角在共享过渡中渐变（push/pop 双向）。overlay 渲染目标端内容的实时快照，
    // OverlayClip（clipInOverlayDuringTransition）让框架逐帧裁剪——pop 重入首帧即对端 28dp，
    // 与 bounds 同 spec 渐变回 12dp，零门控、首帧连续。本地渲染恒为稳态 12dp（clip 在
    // sharedElement 外层，不进 overlay 录制），非匹配瓦片/无过渡时保持 12dp。
    val settledGridShape = MaterialTheme.shapes.medium

    // 无封面时用角色渐变 + 首字母占位；name hash 保证同一专辑颜色稳定（无需调用点传 index）
    val roleAccent = rememberRoleAccent(album.name)

    val interactionSource = remember { MutableInteractionSource() }
    // Press scale feedback is owned by VoxlyStyles.pressFeedbackStyle (Style-driven, layout/draw phase).
    val styleState = rememberUpdatedStyleState(interactionSource)

    Column(
        modifier = Modifier.fillMaxWidth()
    ) {
        Box(
            modifier = if (canUseSharedTransition) {
                val coverSharedState = with(sharedTransitionScope) { rememberSharedContentState(key = albumCoverKey) }
                val cornerClip = rememberCornerMorphOverlayClip(
                    animatedVisibilityScope.transition,
                    settledCornerDp = 12f,
                    targetCornerDp = 28f
                )
                with(sharedTransitionScope) {
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .clip(settledGridShape)
                        .sharedElement(
                            coverSharedState,
                            animatedVisibilityScope = animatedVisibilityScope,
                            boundsTransform = rememberSharedElementBoundsTransform(),
                            clipInOverlayDuringTransition = cornerClip
                        )
                        .clickable(interactionSource = interactionSource, onClick = onClick)
                        .styleable(styleState, VoxlyStyles.pressFeedbackStyle)
                }
            } else {
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clickable(interactionSource = interactionSource, onClick = onClick)
                    .clip(settledGridShape)
                    .styleable(styleState, VoxlyStyles.pressFeedbackStyle)
            },
            contentAlignment = Alignment.Center
        ) {
            if (coverFile != null) {
                AlbumArtImage(
                    filePath = coverFile.path,
                    albumId = coverFile.coverAlbumId,
                    contentDescription = null,
                    // 与详情页一致的目标解码尺寸（单一共享常量）：同一缓存条目同时服务列表与详情，
                    // 详情页最终态原生分辨率、无上采样；列表端由 painter 缩放到瓦片尺寸。
                    size = AlbumCoverDecodeSize,
                    modifier = Modifier.fillMaxSize(),
                    crossfade = false,
                    onSuccess = { result ->
                        CoverTransitionBridge.publishSource(coverFile.path, result.painter)
                    }
                )
                // 封面连续性桥：pop 回网格时同步读详情页发布的 Painter（key = 瓦片自己的
                // coverFile.path，NavKey 的 initialCoverPath 与之同源），盖住瓦片异步重加载的占位层。
                CoverTransitionBridge.coverByPath[coverFile.path]?.let { painter ->
                    Image(
                        painter = painter,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(roleAccentGradient(roleAccent.accent)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = album.name.trim().firstOrNull()?.uppercase() ?: "?",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = roleAccent.onAccent
                    )
                }
            }
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp)
        ) {
            Text(
                text = albumDisplayName(album.name),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = if (canUseSharedTransition) {
                    with(sharedTransitionScope) {
                        Modifier.sharedBounds(
                            rememberSharedContentState(key = albumTitleKey),
                            animatedVisibilityScope = animatedVisibilityScope,
                            boundsTransform = rememberSharedElementTitleBoundsTransform(),
                            // Text: scale instead of re-measure so titles don't reflow mid-morph.
                            resizeMode = SharedTransitionScope.ResizeMode.scaleToBounds()
                        )
                    }
                } else Modifier
            )
            Text(
                text = album.albumArtist ?: stringResource(R.string.unknown_album_artist),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = if (canUseSharedTransition && albumArtistKey != null) {
                    with(sharedTransitionScope) {
                        Modifier.sharedBounds(
                            rememberSharedContentState(key = albumArtistKey),
                            animatedVisibilityScope = animatedVisibilityScope,
                            boundsTransform = rememberSharedElementTextBoundsTransform(),
                            resizeMode = SharedTransitionScope.ResizeMode.scaleToBounds()
                        )
                    }
                } else Modifier
            )
            Spacer(modifier = Modifier.height(6.dp))
            Surface(
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer
            ) {
                Text(
                    text = infoRestText,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalSharedTransitionApi::class)
@Composable
internal fun ArtistListItem(
    artist: ArtistGroup,
    onClick: () -> Unit,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null
) {
    val artistAvatarKey = createArtistAvatarSharedElementKey(artist.name)
    val canUseSharedTransition = sharedTransitionScope != null && animatedVisibilityScope != null
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        ),
        onClick = onClick
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = if (canUseSharedTransition) {
                    with(sharedTransitionScope) {
                        Modifier
                            .size(48.dp)
                            .sharedElement(
                                rememberSharedContentState(key = artistAvatarKey),
                                animatedVisibilityScope = animatedVisibilityScope
                            )
                            .clip(MaterialShapes.Sunny.toShape())
                    }
                } else {
                    Modifier
                        .size(48.dp)
                        .clip(MaterialShapes.Sunny.toShape())
                },
                contentAlignment = Alignment.Center
            ) {
                if (!artist.coverPath.isNullOrBlank()) {
                    AlbumArtImage(
                        filePath = artist.coverPath,
                        contentDescription = null,
                        size = 48.dp,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    DefaultAlbumArtPlaceholder(size = 48.dp)
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = artist.name,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = stringResource(R.string.album_count, artist.albums.size),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = stringResource(R.string.track_count, artist.files.size),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline
            )
        }
    }
}

