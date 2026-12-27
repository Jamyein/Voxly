package com.voxly.presentation.screens.album

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Album
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape

import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.voxly.R
import com.voxly.core.util.Constants
import com.voxly.core.util.MEDIA_STORE_ALBUM_ART_URI
import com.voxly.domain.model.CoverShapeSlot
import com.voxly.presentation.components.AlbumArtImage
import com.voxly.presentation.components.AlbumCoverDecodeSize
import com.voxly.presentation.components.CoverTransitionBridge
import com.voxly.presentation.components.TopBarTheme
import com.voxly.presentation.components.VoxlyScaffold
import com.voxly.presentation.components.VoxlyTopAppBar
import com.voxly.presentation.components.createAlbumCoverSharedElementKey
import com.voxly.presentation.components.createAlbumTitleSharedElementKey
import com.voxly.presentation.components.createAlbumArtistTextSharedElementKey
import com.voxly.presentation.components.createAlbumArtSharedElementKey
import com.voxly.presentation.components.navBarsBottomInset
import com.voxly.presentation.components.openMetadataFor
import com.voxly.presentation.viewmodel.AlbumDetailViewModel
import com.voxly.presentation.theme.LocalCoverShapes
import com.voxly.presentation.theme.rememberSharedElementBoundsTransform
import com.voxly.presentation.theme.rememberCoverShapeOverlayClip
import com.voxly.presentation.icons.AppIcon
import com.voxly.presentation.screens.album.formatBitrate
import com.voxly.presentation.screens.album.formatSampleRate
import com.voxly.presentation.screens.metadata.SectionTitle

/**
 * Album detail screen showing album info and track list.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class, ExperimentalSharedTransitionApi::class)
@Composable
fun AlbumDetailScreen(
    albumName: String,
    albumArtist: String?,
    onNavigateBack: () -> Unit,
    onNavigateToMetadata: (String, String?) -> Unit,
    viewModel: AlbumDetailViewModel,
    initialCoverPath: String? = null,
    initialCoverAlbumId: Long? = null,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null
) {
    // 离开详情页（pop 回网格后）清理桥条目——瓦片在过渡期间早已读走，此处清除避免长持位图。
    DisposableEffect(initialCoverPath) {
        onDispose {
            if (!initialCoverPath.isNullOrBlank()) {
                CoverTransitionBridge.clear(initialCoverPath)
            }
        }
    }

    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val dominantColor by viewModel.dominantColor.collectAsStateWithLifecycle()
    val albumNameState = state.albumName
    val albumArtistState = state.albumArtist
    val albumTitleKey = createAlbumTitleSharedElementKey(albumName, albumArtist)
    val albumArtistKey = createAlbumArtistTextSharedElementKey(albumName, albumArtist)
    val albumYear = state.albumYear
    val albumBitrate = state.albumBitrate
    val albumSampleRate = state.albumSampleRate
    val files = state.files
    val coverPath = state.coverPath
    val coverUri = state.coverUri
    // Calculate total duration
    val totalDuration = remember(files) {
        files.sumOf { it.duration }
    }
    val formattedTotalDuration = remember(totalDuration) {
        val hours = totalDuration / Constants.MS_PER_HOUR
        val minutes = (totalDuration % Constants.MS_PER_HOUR) / Constants.MS_PER_MINUTE
        val seconds = (totalDuration % Constants.MS_PER_MINUTE) / Constants.MS_PER_SECOND
        if (hours > 0) {
            String.format("%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format("%d:%02d", minutes, seconds)
        }
    }

    // Sort by disc number and track number
    val sortedFiles = remember(files) {
        files.toList().sortedWith(
            compareBy({ it.metadata.discNumber ?: 1 }, { it.metadata.trackNumber ?: 0 })
        )
    }

    // Group by disc in composition scope (LazyColumn content can't remember)
    val (sortedDiscNumbers, groupedFiles) = remember(sortedFiles) {
        val g = sortedFiles.groupBy { it.metadata.discNumber ?: 1 }
        g.keys.sorted() to g
    }

    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val listState = rememberLazyListState()
    val statusBarHeight = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    // 封面风格：沉浸式时封面通栏贴顶（不套用形状、不做形状形变、无阴影/视差）
    val coverConfig = LocalCoverShapes.current
    val immersiveCover = coverConfig.isImmersive(CoverShapeSlot.ALBUM_DETAIL)
    // 沉浸式内容面板上沿的 root-Y（px），供共享过渡的 overlay 裁剪：过渡全程封面都在面板之下
    // （页面过渡对这两页是纯 fade，内容位置在过渡期间不变，所以上沿位置稳定）。
    val immersiveSheetTopY = remember { mutableStateOf(0f) }
    // 沉浸式顶栏返回按钮的 root 坐标：过渡全程按钮都显示在飞行封面之上
    val topBarExclusionRects = remember { mutableStateOf(listOf<Rect>()) }

    VoxlyScaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = Color.Transparent,
        topBar = {
            VoxlyTopAppBar(
                theme = TopBarTheme.Immersive,
                title = { },
                scrollBehavior = scrollBehavior,
                onBack = onNavigateBack,
                onNavigationIconBounds = if (immersiveCover) {
                    { rect -> topBarExclusionRects.value = listOf(rect) }
                } else {
                    null
                }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (immersiveCover) {
                        // 沉浸式：封面下方的内容面板为 surface 全幅卡片，页面底色直接用 surface
                        Modifier.background(MaterialTheme.colorScheme.surface)
                    } else {
                        Modifier.background(
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    dominantColor?.copy(alpha = 0.25f)
                                        ?: MaterialTheme.colorScheme.surface,
                                    MaterialTheme.colorScheme.surface
                                )
                            )
                        )
                    }
                )
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    top = 0.dp,
                    bottom = 12.dp + navBarsBottomInset(),
                    start = if (immersiveCover) 0.dp else 12.dp,
                    end = if (immersiveCover) 0.dp else 12.dp
                ),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                // Album Hero Section: Cover + Info
                item {
                    // Reverse parallax: cover moves UP slower than scroll (immersive effect).
                    // Read scroll state inside graphicsLayer so it only invalidates the layer,
                    // never recomposes the hero Column on every scroll pixel.
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .graphicsLayer {
                                translationY = if (!immersiveCover && listState.firstVisibleItemIndex == 0) {
                                    -listState.firstVisibleItemScrollOffset * 0.3f
                                } else {
                                    0f
                                }
                            },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        // Push cover down to ~30% of screen height（沉浸式封面从屏幕顶部贴边开始）
                        if (!immersiveCover) {
                            Spacer(modifier = Modifier.height(statusBarHeight + 120.dp))
                        }
                        
                        // Cover image - 1:1 square with large rounded corners
                        val firstFile = files.firstOrNull()
                        val albumCoverKey = createAlbumCoverSharedElementKey(albumName, albumArtist)
                        val canUseSharedTransition = sharedTransitionScope != null && animatedVisibilityScope != null
                        // Pre-resolve MediaStore URI from navigation key for immediate display.
                        // This ensures AlbumArtImage has a non-null model on the first frame,
                        // enabling Coil to find the list page's cached bitmap via memoryCacheKey.
                        val quickCoverUri = remember(initialCoverAlbumId, initialCoverPath, coverUri) {
                            coverUri ?: if (initialCoverAlbumId != null && initialCoverAlbumId > 0) {
                                android.content.ContentUris.withAppendedId(
                                    MEDIA_STORE_ALBUM_ART_URI,
                                    initialCoverAlbumId
                                )
                            } else null
                        }
                        // 专辑详情大封面：形状卡片模式跟随所选 Material 形状；沉浸式为直角通栏
                        val settledCoverShape = coverConfig
                            .polygonFor(CoverShapeSlot.ALBUM_DETAIL)
                            .toShape()
                        // 沉浸式通栏封面按屏幕宽度解码，避免 240dp 位图被上采样发虚
                        val coverDecodeSize = if (immersiveCover) {
                            LocalConfiguration.current.screenWidthDp.dp.coerceAtLeast(AlbumCoverDecodeSize)
                        } else {
                            AlbumCoverDecodeSize
                        }
                        var coverImageLoaded by remember(
                            coverPath,
                            firstFile?.path,
                            initialCoverPath,
                            quickCoverUri
                        ) { mutableStateOf(false) }
                        // Shadow appears only after the cover settles: the shared-element transition
                        // has finished (bitmap at its final position) AND the real bitmap has drawn.
                        // It never precedes a flying or loading cover.
                        val coverSettled = animatedVisibilityScope
                            ?.let { it.transition.currentState == EnterExitState.Visible }
                            ?: true
                        val shadowProgress = animateFloatAsState(
                            targetValue = if (coverSettled && coverImageLoaded) 1f else 0f,
                            animationSpec = tween(durationMillis = 180),
                            label = "album-cover-shadow"
                        )
                        val scrim = MaterialTheme.colorScheme.scrim
                        // Lower-alpha ambient/spot colors keep the 8dp lift from reading as a hard
                        // dark ring against the album's dominant-colour gradient.
                        val shadowAmbient = remember(scrim) { scrim.copy(alpha = 0.30f) }
                        val shadowSpot = remember(scrim) { scrim.copy(alpha = 0.45f) }
                        // 首帧复用网格瓦片已解码的 Painter，原图就绪后自动切换。
                        val handoffPainter = remember(initialCoverPath) {
                            CoverTransitionBridge.takeSource(initialCoverPath)
                        }
                        Box(
                            modifier = if (immersiveCover) {
                                Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(1f)
                            } else {
                                Modifier
                                    .size(AlbumCoverDecodeSize)
                                    .aspectRatio(1f)
                            }
                        ) {
                            // Keep the detail-only shadow outside the shared element. The fade is
                            // read inside graphicsLayer, so it only invalidates the layer.
                            Box(
                                modifier = Modifier
                                    .matchParentSize()
                                    .graphicsLayer {
                                        shape = settledCoverShape
                                        shadowElevation = if (immersiveCover) 0f else 8.dp.toPx() * shadowProgress.value
                                        ambientShadowColor = shadowAmbient
                                        spotShadowColor = shadowSpot
                                    }
                            )
                            Box(
                                modifier = Modifier
                                    .matchParentSize()
                                    .clip(settledCoverShape)
                                    .then(
                                        if (canUseSharedTransition) {
                                            // 详情端是「列表形状 → 本页形状」的进入端：overlay 用它
                                            // 自己的 OverlayClip 从列表页所选形状形变到本页所选形状。
                                            val detailCoverClip = rememberCoverShapeOverlayClip(
                                                transition = animatedVisibilityScope.transition,
                                                mySlot = CoverShapeSlot.ALBUM_DETAIL,
                                                otherSlot = CoverShapeSlot.ALBUM_LIST,
                                                sheetCutTopY = if (immersiveCover) immersiveSheetTopY else null,
                                                topBarExclusions = if (immersiveCover) topBarExclusionRects else null,
                                            )
                                            with(sharedTransitionScope) {
                                                Modifier.sharedElement(
                                                    rememberSharedContentState(key = albumCoverKey),
                                                    animatedVisibilityScope = animatedVisibilityScope,
                                                    boundsTransform = rememberSharedElementBoundsTransform(),
                                                    clipInOverlayDuringTransition = detailCoverClip,
                                                )
                                            }
                                        } else Modifier
                                    )
                            ) {
                                AlbumArtImage(
                                    filePath = coverPath ?: firstFile?.path ?: initialCoverPath,
                                    albumId = (firstFile?.coverAlbumId).takeIf { it != null && it > 0 }
                                        ?: initialCoverAlbumId,
                                    contentDescription = stringResource(R.string.album_cover),
                                    size = coverDecodeSize,
                                    modifier = Modifier.fillMaxSize(),
                                    preResolvedUri = quickCoverUri,
                                    // No clipShape here: the outer .clip(settledCoverShape) already shapes
                                    // local rendering, while an inner clip would be recorded into the
                                    // shared-element overlay and intersect the 12→28 corner morph, pinning
                                    // the flying shape to the detail corner.
                                    handoffPainter = handoffPainter,
                                    // The shared memory cache already hands back the list page's decoded
                                    // bitmap on the first frame — a crossfade on top of the shared-element
                                    // bounds morph is just a second simultaneous animation (frame cost).
                                    crossfade = false,
                                    // 封面连续性桥：pop 回网格时瓦片同步读回这张 Painter（瓦片按
                                    // coverFile.path 读取，initialCoverPath 即 NavKey 携带的瓦片路径），
                                    // 消除 overlay 首帧的异步占位层闪烁。
                                    onSuccess = { result ->
                                        coverImageLoaded = true
                                        if (!initialCoverPath.isNullOrBlank()) {
                                            CoverTransitionBridge.publish(initialCoverPath, result.painter)
                                        }
                                    }
                                )
                            }
                        }

                        if (!immersiveCover) {
                            Spacer(modifier = Modifier.height(24.dp))
                        }

                        // 沉浸式：内容面板顶部 28dp 圆角，向上叠压封面底部 28dp；
                        // 接缝因此变成有意的卡片圆角边界（形状卡片模式无面板装饰）
                        Column(
                            modifier = if (immersiveCover) {
                                Modifier
                                    .fillMaxWidth()
                                    .offset(y = (-28).dp)
                                    .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                                    .background(MaterialTheme.colorScheme.surface)
                                    .onGloballyPositioned {
                                        immersiveSheetTopY.value = it.boundsInRoot().top
                                    }
                                    .padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 4.dp)
                            } else {
                                Modifier.fillMaxWidth()
                            },
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                        // Album name
                        Text(
                            text = albumDisplayName(albumNameState),
                            style = MaterialTheme.typography.headlineSmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                            modifier = (if (canUseSharedTransition) {
                                with(sharedTransitionScope) {
                                    Modifier.sharedElement(
                                        rememberSharedContentState(key = albumTitleKey),
                                        animatedVisibilityScope = animatedVisibilityScope,
                                        boundsTransform = rememberSharedElementBoundsTransform(),
                                    )
                                }
                            } else Modifier)
                        )

                        Spacer(modifier = Modifier.height(4.dp))

                        // Artist
                        Text(
                            text = albumArtistState ?: stringResource(R.string.unknown_album_artist),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                            modifier = (if (canUseSharedTransition) {
                                with(sharedTransitionScope) {
                                    Modifier.sharedElement(
                                        rememberSharedContentState(key = albumArtistKey),
                                        animatedVisibilityScope = animatedVisibilityScope,
                                        boundsTransform = rememberSharedElementBoundsTransform(),
                                    )
                                }
                            } else Modifier)
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        // Inline metadata
                        val metadataLine = remember(files, formattedTotalDuration, albumYear) {
                            buildString {
                                append("${files.size}首")
                                append(" · ")
                                append(formattedTotalDuration)
                                albumYear?.let {
                                    append(" · ")
                                    append(it)
                                }
                            }
                        }
                        Surface(
                            shape = MaterialTheme.shapes.extraLarge,
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                            contentColor = MaterialTheme.colorScheme.onTertiaryContainer
                        ) {
                            Text(
                                text = metadataLine,
                                style = MaterialTheme.typography.labelMedium,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 5.dp)
                            )
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        // Bitrate & Sample Rate as subtle pills
                        val firstFileBitrate = remember(files) { files.firstOrNull()?.bitrate ?: 0 }
                        val firstFileSampleRate = remember(files) { files.firstOrNull()?.sampleRate ?: 0 }
                        val displayBitrate = if (albumBitrate > 0) albumBitrate else firstFileBitrate
                        val displaySampleRate = if (albumSampleRate > 0) albumSampleRate else firstFileSampleRate
                        
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
                        ) {
                            if (displayBitrate > 0) {
                                Surface(
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    shape = MaterialTheme.shapes.extraLarge
                                ) {
                                    Text(
                                        text = formatBitrate(displayBitrate),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                    )
                                }
                            }
                            if (displaySampleRate > 0) {
                                Surface(
                                    color = MaterialTheme.colorScheme.tertiaryContainer,
                                    shape = MaterialTheme.shapes.extraLarge
                                ) {
                                    Text(
                                        text = formatSampleRate(displaySampleRate),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))
                        } // closes immersive info panel / plain info column
                    }
                }

                // Song list grouped by disc — each song is a lazy item for
                // efficient scrolling on multi-disc albums.
                sortedDiscNumbers.forEach { discNumber ->
                    val discFiles = groupedFiles[discNumber] ?: return@forEach

                    // Disc title（Cookie 徽章 + 大字，同元数据编辑页节标题）
                    item(key = "disc_header_$discNumber") {
                        SectionTitle(
                            title = "Disc $discNumber",
                            icon = AppIcon.PlaylistAdd,
                            modifier = Modifier
                                .padding(bottom = 4.dp)
                                .then(if (immersiveCover) Modifier.padding(horizontal = 12.dp) else Modifier)
                        )
                    }

                    // Songs as individual lazy items with stable keys
                    itemsIndexed(
                        items = discFiles,
                        key = { _, audioFile -> "song_${audioFile.path}" },
                        contentType = { _, _ -> "song" }
                    ) { index, audioFile ->
                        // 首尾卡片加大圆角：顶端卡上角 / 末端卡下角 28dp，中间卡小圆角相连
                        val segmentShape = when {
                            discFiles.size == 1 -> MaterialTheme.shapes.extraLarge
                            index == 0 -> RoundedCornerShape(
                                topStart = 28.dp, topEnd = 28.dp, bottomStart = 8.dp, bottomEnd = 8.dp
                            )
                            index == discFiles.size - 1 -> RoundedCornerShape(
                                topStart = 8.dp, topEnd = 8.dp, bottomStart = 28.dp, bottomEnd = 28.dp
                            )
                            else -> RoundedCornerShape(8.dp)
                        }
                        SegmentedListItem(
                            onClick = { openMetadataFor(onNavigateToMetadata, audioFile) },
                            shapes = ListItemShapes(
                                shape = segmentShape,
                                selectedShape = segmentShape,
                                pressedShape = segmentShape,
                                focusedShape = segmentShape,
                                hoveredShape = segmentShape,
                                draggedShape = segmentShape
                            ),
                            colors = ListItemDefaults.segmentedColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                            ),
                            leadingContent = {
                                Text(
                                    text = audioFile.metadata.trackNumber?.toString() ?: "-",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier
                                        .padding(start = 12.dp)
                                        .width(28.dp),
                                    textAlign = TextAlign.Start
                                )
                            },
                            content = {
                                Text(
                                    text = audioFile.metadata.getDisplayTitle(audioFile.name),
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Bold),
                                    maxLines = 1
                                )
                            },
                            supportingContent = {
                                Text(
                                    text = "${audioFile.metadata.artist ?: ""} • ${audioFile.getFormattedDuration()}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1
                                )
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(if (immersiveCover) Modifier.padding(horizontal = 12.dp) else Modifier)
                        )
                    }

                    item(key = "disc_spacer_$discNumber") {
                        Spacer(modifier = Modifier.height(16.dp))
                    }
                }
            }
        }
    }
}
