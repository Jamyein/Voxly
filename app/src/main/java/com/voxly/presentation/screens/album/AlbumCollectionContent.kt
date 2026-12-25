package com.voxly.presentation.screens.album

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.voxly.R
import com.voxly.core.util.SortUtil
import com.voxly.data.local.AlbumSortOption
import com.voxly.domain.model.AlbumGroup
import com.voxly.presentation.components.AlbumArtImage
import com.voxly.presentation.components.AlbumCoverDecodeSize
import com.voxly.presentation.components.CoverTransitionBridge
import com.voxly.presentation.components.LazyGridCoverPreloader
import com.voxly.presentation.components.createAlbumCoverSharedElementKey
import com.voxly.presentation.components.createAlbumTitleSharedElementKey
import com.voxly.presentation.components.createAlbumArtistTextSharedElementKey
import com.voxly.presentation.components.indexbar.AlphabetIndex
import com.voxly.presentation.components.indexbar.AlphabetIndexBarWidth
import com.voxly.presentation.components.indexbar.LazyVerticalGridAlphabetIndexBar
import com.voxly.presentation.components.libraryContentPadding
import com.voxly.presentation.components.scrollbar.LazyVerticalGridScrollbar
import com.voxly.presentation.theme.LocalReducedMotion
import com.voxly.presentation.theme.rememberCornerMorphOverlayClip
import com.voxly.presentation.theme.rememberSharedElementBoundsTransform
import com.voxly.presentation.viewmodel.ScrollPosition
import kotlinx.coroutines.launch
import kotlin.math.abs

private val SpineBarHeight = 64.dp
private val SpineCorner = 4.dp

/**
 * 唱片集布局：单列纵向通栏，每条书脊横向，取封面顶部横切片。
 * 只换渲染方式，数据、排序与点击行为跟网格一致。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun AlbumCollectionContent(
    albums: List<AlbumGroup>,
    onAlbumClick: (AlbumGroup) -> Unit,
    sortOption: AlbumSortOption? = null,
    scrollToTopTrigger: Int = 0,
    startFromTop: Boolean = false,
    savedScrollPosition: ScrollPosition? = null,
    onSaveScrollPosition: ((Int, Int) -> Unit)? = null,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null
) {
    val gridState = rememberLazyGridState(
        initialFirstVisibleItemIndex = if (startFromTop) 0 else savedScrollPosition?.index ?: 0,
        initialFirstVisibleItemScrollOffset = if (startFromTop) 0 else savedScrollPosition?.offset ?: 0
    )
    val coroutineScope = rememberCoroutineScope()

    // 滚动中显示全部可见书脊的名字；停下后只保留最靠近屏幕垂直中心的那一条。
    val isScrolling by remember { derivedStateOf { gridState.isScrollInProgress } }
    val focusedIndex by remember {
        derivedStateOf {
            val layoutInfo = gridState.layoutInfo
            val viewportCenter = (layoutInfo.viewportStartOffset + layoutInfo.viewportEndOffset) / 2f
            layoutInfo.visibleItemsInfo
                .minByOrNull { item ->
                    abs(item.offset.y + item.size.height / 2f - viewportCenter)
                }
                ?.index ?: -1
        }
    }

    LaunchedEffect(scrollToTopTrigger) {
        if (scrollToTopTrigger > 0) gridState.animateScrollToItem(0)
    }
    DisposableEffect(albums.size) {
        onDispose {
            onSaveScrollPosition?.invoke(
                gridState.firstVisibleItemIndex,
                gridState.firstVisibleItemScrollOffset
            )
        }
    }

    // 按名称排序时用 A–Z 索引条；按年份排序时才给右侧年代跳转条（年代只作为跳转锚点，不插分组标题）。
    val isNameSort = sortOption == null || sortOption == AlbumSortOption.NAME_ASC
    val alphabetIndex = remember(albums, isNameSort) {
        if (isNameSort) {
    AlphabetIndex.build(albums) { SortUtil.indexLabel(it.name) }
        } else {
            AlphabetIndex.Empty
        }
    }
    val decadeFirstIndex = remember(albums, sortOption) {
        val result = LinkedHashMap<Int, Int>()
        if (sortOption == AlbumSortOption.YEAR_DESC) {
            albums.forEachIndexed { index, album ->
                val year = getAlbumDisplayYear(album) ?: return@forEachIndexed
                val decade = year / 10 * 10
                if (!result.containsKey(decade)) result[decade] = index
            }
        }
        result
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Fixed(1),
            modifier = Modifier.fillMaxSize(),
            contentPadding = libraryContentPadding(
                end = if (isNameSort) 12.dp + AlphabetIndexBarWidth else 12.dp
            ),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            itemsIndexed(
                items = albums,
                key = { _, album -> albumStableKey(album) }
            ) { index, album ->
                val onClick = remember(album) { { onAlbumClick(album) } }
                AlbumSpineItem(
                    album = album,
                    onClick = onClick,
                    showName = isScrolling || index == focusedIndex,
                    sharedTransitionScope = sharedTransitionScope,
                    animatedVisibilityScope = animatedVisibilityScope
                )
            }
        }

        LazyGridCoverPreloader(
            gridState = gridState,
            covers = remember(albums) {
                albums.map { album ->
                    val file = album.coverFile()
                    if (file != null) file.path to file.coverAlbumId else null to null
                }
            }
        )

        if (decadeFirstIndex.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 6.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                decadeFirstIndex.forEach { (decade, index) ->
                    Text(
                        text = "${decade}s",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.clickable {
                            coroutineScope.launch { gridState.animateScrollToItem(index) }
                        }
                    )
                }
            }
        } else if (isNameSort && albums.isNotEmpty()) {
            LazyVerticalGridAlphabetIndexBar(
                state = gridState,
                index = alphabetIndex,
                modifier = Modifier.align(Alignment.CenterEnd)
            )
        } else if (albums.isNotEmpty()) {
            LazyVerticalGridScrollbar(
                state = gridState,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 4.dp),
                showBubble = true
            )
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AlbumSpineItem(
    album: AlbumGroup,
    onClick: () -> Unit,
    showName: Boolean,
    sharedTransitionScope: SharedTransitionScope?,
    animatedVisibilityScope: AnimatedVisibilityScope?
) {
    val reducedMotion = LocalReducedMotion.current
    val nameAlpha by animateFloatAsState(
        targetValue = if (showName) 1f else 0f,
        animationSpec = if (reducedMotion) snap() else MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "spineNameAlpha"
    )
    val coverFile = remember(album) { album.coverFile() }
    val coverKey = remember(album) {
        createAlbumCoverSharedElementKey(album.name, album.albumArtist)
    }
    val albumTitleKey = remember(album) {
        createAlbumTitleSharedElementKey(album.name, album.albumArtist)
    }
    val albumArtistKey = remember(album) {
        createAlbumArtistTextSharedElementKey(album.name, album.albumArtist)
    }
    val canShare = sharedTransitionScope != null && animatedVisibilityScope != null
    val cornerClip = if (canShare) {
        rememberCornerMorphOverlayClip(
            transition = animatedVisibilityScope.transition,
            settledCornerDp = SpineCorner.value,
            targetCornerDp = 28f,
            useLocalClip = false
        )
    } else null

    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val coverSize = maxWidth

        // 稳态圆角放在 sharedElement 之前，避免被录制进 overlay 与形变裁剪相交。
        val coverModifier = Modifier
            .fillMaxWidth()
            .height(SpineBarHeight)
            .shadow(3.dp, RoundedCornerShape(SpineCorner))
            .clip(RoundedCornerShape(SpineCorner))
            .let { base ->
                if (canShare && cornerClip != null) {
                    with(sharedTransitionScope) {
                        base.sharedElement(
                            rememberSharedContentState(key = coverKey),
                            animatedVisibilityScope = animatedVisibilityScope,
                            boundsTransform = rememberSharedElementBoundsTransform(),
                            clipInOverlayDuringTransition = cornerClip
                        )
                    }
                } else base
            }

        Box(
            modifier = coverModifier.clickable(onClick = onClick),
            contentAlignment = Alignment.TopStart
        ) {
            // 方形封面铺满屏宽、靠上对齐；书脊条只露出顶部一段横切片。
            if (coverFile != null) {
                AlbumArtImage(
                    filePath = coverFile.path,
                    albumId = coverFile.coverAlbumId,
                    contentDescription = null,
                    size = AlbumCoverDecodeSize,
                    modifier = Modifier.size(coverSize),
                    contentScale = ContentScale.Crop,
                    crossfade = false,
                    handoffPainter = CoverTransitionBridge.coverByPath[coverFile.path],
                    onSuccess = { result ->
                        CoverTransitionBridge.publishSource(coverFile.path, result.painter)
                    }
                )
            } else {
                Box(
                    modifier = Modifier.fillMaxWidth().height(SpineBarHeight),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = album.name.trim().firstOrNull()?.uppercase() ?: "?",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }

            // 塑料 CD 盒质感：上边高光、纵向明暗渐变、下边暗影。
            Box(
                modifier = Modifier.matchParentSize().background(
                    Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = 0.20f),
                            Color.Transparent,
                            Color.Black.copy(alpha = 0.30f)
                        )
                    )
                )
            )
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(Color.White.copy(alpha = 0.45f))
            )
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(Color.Black.copy(alpha = 0.40f))
            )

            // 名字层始终参与组合：共享元素的目标必须持续存在，否则返回转场时 AnimatedVisibility
            // 把它摘掉会让艺术家名闪断。可见性只改绘制期 alpha，滚动开始/结束不再整块增删子层级。
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(SpineBarHeight)
                    .background(
                        Brush.horizontalGradient(
                            listOf(Color.Black.copy(alpha = 0.62f), Color.Transparent)
                        )
                    )
                    .graphicsLayer { alpha = nameAlpha },
                contentAlignment = Alignment.CenterStart
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = albumDisplayName(album.name),
                        style = MaterialTheme.typography.titleSmall,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = if (canShare) {
                            with(sharedTransitionScope) {
                                Modifier.sharedElement(
                                    rememberSharedContentState(key = albumTitleKey),
                                    animatedVisibilityScope = animatedVisibilityScope,
                                    boundsTransform = rememberSharedElementBoundsTransform(),
                                )
                            }
                        } else Modifier
                    )
                    Text(
                        text = album.albumArtist ?: stringResource(R.string.unknown_album_artist),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.8f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = if (canShare) {
                            with(sharedTransitionScope) {
                                Modifier.sharedElement(
                                    rememberSharedContentState(key = albumArtistKey),
                                    animatedVisibilityScope = animatedVisibilityScope,
                                    boundsTransform = rememberSharedElementBoundsTransform(),
                                )
                            }
                        } else Modifier
                    )
                }
            }
        }

        // 层板线：每行底部一条，和行间留白一起分隔唱片。
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(2.dp)
                .background(MaterialTheme.colorScheme.outlineVariant)
        )
    }
}
