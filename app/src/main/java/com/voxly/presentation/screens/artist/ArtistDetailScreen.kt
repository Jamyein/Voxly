package com.voxly.presentation.screens.artist

import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.carousel.HorizontalMultiBrowseCarousel
import androidx.compose.material3.carousel.HorizontalUncontainedCarousel
import androidx.compose.material3.carousel.rememberCarouselState
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.voxly.R
import com.voxly.domain.model.CacheChangeKeys
import com.voxly.presentation.components.TopBarTheme
import com.voxly.presentation.components.VoxlyScaffold
import com.voxly.presentation.components.VoxlyTopAppBar
import com.voxly.presentation.components.createAlbumArtSharedElementKey
import com.voxly.presentation.components.navBarsBottomInset
import com.voxly.presentation.theme.ExpressiveAnimations
import com.voxly.presentation.viewmodel.ArtistDetailViewModel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * 艺术家详情页：杂志质感大字报风格
 *
 * 采用 M3E 规范：
 * - 超大艺术家名字主导排版（杂志封面级）
 * - 小头像 + 横向统计标签（杂志副标题风格）
 * - 固定返回按钮（不随滚动隐藏）
 * - 竖版叠加专辑卡片
 * - stickyHeader 分区标题（大写标签风格）
 * - 歌曲直接平铺，透明背景
 * - spring() 动画
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class, ExperimentalSharedTransitionApi::class)
@Composable
fun ArtistDetailScreen(
    artistName: String,
    onNavigateBack: () -> Unit,
    onNavigateToMetadata: (String, String?) -> Unit,
    onNavigateToAlbumDetail: (String, String?) -> Unit,
    viewModel: ArtistDetailViewModel,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null
) {
    val artistNameState by viewModel.artistName.collectAsStateWithLifecycle()
    val files by viewModel.files.collectAsStateWithLifecycle()
    val coverPath by viewModel.coverPath.collectAsStateWithLifecycle()
    val coverAlbumId by viewModel.coverAlbumId.collectAsStateWithLifecycle()
    val albumCovers by viewModel.albumCovers.collectAsStateWithLifecycle()
    val albumYears by viewModel.albumYears.collectAsStateWithLifecycle()
    val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle()

    val onRefresh: () -> Unit = {
        viewModel.refresh(forceRefresh = false)
    }

    // 分离单曲和专辑歌曲
    val singles = remember(files) {
        files.filter { it.metadata.album.isNullOrBlank() }
    }

    // 专辑按年份排序（最新的在前）。分组身份与专辑列表一致：专辑名 + 专辑艺术家。
    val albumsSorted = remember(files, albumYears) {
        files.filter { !it.metadata.album.isNullOrBlank() }
            .groupBy { CacheChangeKeys.extractAlbumKey(it) }
            .map { (key, albumFiles) ->
                val first = albumFiles.first()
                val yearStr = albumYears[key]
                val year = yearStr?.let { extractYear(it) }
                AlbumInfo(
                    key = key,
                    name = first.metadata.album?.trim().orEmpty(),
                    albumArtist = first.metadata.albumArtist?.trim()
                        ?.takeIf { it.isNotBlank() },
                    files = albumFiles,
                    year = year
                )
            }
            .sortedByDescending { it.year ?: 0 }
    }

    val songCount = files.size
    val albumCount = albumsSorted.size

    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val listState = rememberLazyListState()

    // 滚动过 Hero 区域后显示标题
    val showTitle by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 ||
            (listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset > 200)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        VoxlyScaffold(
            modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                VoxlyTopAppBar(
                    theme = TopBarTheme.ImmersiveToSurface,
                    title = {
                        AnimatedVisibility(
                            visible = showTitle,
                            enter = ExpressiveAnimations.topBarTitleEnter(),
                            exit = ExpressiveAnimations.topBarTitleExit()
                        ) {
                            Text(
                                text = artistNameState,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    },
                    scrollBehavior = scrollBehavior,
                    onBack = onNavigateBack
                )
            }
        ) { innerPadding ->
            PullToRefreshBox(
                isRefreshing = isRefreshing,
                onRefresh = onRefresh,
                modifier = Modifier.fillMaxSize()
            ) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        top = innerPadding.calculateTopPadding() + 24.dp,
                        bottom = 12.dp + navBarsBottomInset(),
                        start = 0.dp,
                        end = 0.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    // Hero 区域：杂志大字报风格（入场交给页面过渡，不在此重复动画）
                    item {
                        HeroSection(
                            artistName = artistNameState,
                            coverPath = coverPath,
                            coverAlbumId = coverAlbumId,
                            songCount = songCount,
                            albumCount = albumCount,
                            modifier = Modifier.padding(bottom = 24.dp),
                            sharedTransitionScope = sharedTransitionScope,
                            animatedVisibilityScope = animatedVisibilityScope
                        )
                    }

                    // 单曲区域
                    if (singles.isNotEmpty()) {
                        stickyHeader {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(MaterialTheme.colorScheme.background)
                            ) {
                                SectionHeader(title = stringResource(R.string.singles))
                            }
                        }

                        items(singles, key = { "single_${it.path}" }) { audioFile ->
                            SongListItem(
                                audioFile = audioFile,
                                onClick = {
                                    onNavigateToMetadata(
                                        audioFile.path,
                                        createAlbumArtSharedElementKey(audioFile.path)
                                    )
                                },
                                sharedTransitionScope = sharedTransitionScope,
                                animatedVisibilityScope = animatedVisibilityScope
                            )
                        }
                    }

                    // 专辑区域：竖版轮播
                    if (albumsSorted.isNotEmpty()) {
                        stickyHeader {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(MaterialTheme.colorScheme.background)
                            ) {
                                SectionHeader(title = stringResource(R.string.albums))
                            }
                        }

                        item {
                            // autoScrollTarget collected here (not at screen level) so
                            // periodic carousel ticks don't recompose the whole screen.
                            val autoScrollTarget by viewModel.autoScrollTarget.collectAsStateWithLifecycle()
                            val carouselState = rememberCarouselState { albumsSorted.size }
                            val albumCount = albumsSorted.size

                            // 预加载相邻专辑封面；对 currentItem 去重，避免轮播动画每帧重启
                            LaunchedEffect(carouselState) {
                                snapshotFlow { carouselState.currentItem }
                                    .distinctUntilChanged()
                                    .collect { page ->
                                        viewModel.preloadAdjacentAlbumCovers(page)
                                        viewModel.scheduleAutoScroll(page, albumCount)
                                    }
                            }

                            // React to ViewModel-managed auto-scroll target
                            LaunchedEffect(autoScrollTarget) {
                                autoScrollTarget?.let { targetIndex ->
                                    try {
                                        carouselState.animateScrollToItem(targetIndex)
                                    } catch (_: Exception) {
                                    }
                                }
                            }

                            // 使用统一的专辑卡片尺寸（符合 M3 官方规范：186.dp 宽度）
                            if (albumCount <= 2) {
                                // 当只有1-2项时，使用 UncontainedCarousel 避免裁剪
                                HorizontalUncontainedCarousel(
                                    state = carouselState,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(221.dp)
                                        .padding(vertical = 16.dp),
                                    itemWidth = 186.dp,
                                    itemSpacing = 8.dp,
                                    contentPadding = PaddingValues(horizontal = 16.dp)
                                ) { page ->
                                    val albumInfo = albumsSorted[page]
                                    val albumArtPath = albumCovers[albumInfo.key]
                                    val albumId = albumInfo.files.firstOrNull {
                                        it.coverAlbumId != null
                                    }?.coverAlbumId

                                    AlbumCard(
                                        albumName = albumInfo.name,
                                        albumArtist = albumInfo.albumArtist ?: artistName,
                                        trackCount = albumInfo.files.size,
                                        albumYear = albumInfo.year,
                                        albumArtPath = albumArtPath,
                                        albumId = albumId,
                                        onClick = {
                                            onNavigateToAlbumDetail(
                                                albumInfo.name,
                                                albumInfo.albumArtist
                                            )
                                        },
                                        modifier = Modifier
                                            .width(186.dp)
                                            .height(205.dp)
                                            .maskClip(MaterialTheme.shapes.extraLarge)
                                    )
                                }
                            } else {
                                // 多专辑时使用 MultiBrowseCarousel（官方推荐尺寸）
                                HorizontalMultiBrowseCarousel(
                                    state = carouselState,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(221.dp)
                                        .padding(vertical = 16.dp),
                                    preferredItemWidth = 186.dp,
                                    itemSpacing = 8.dp,
                                    contentPadding = PaddingValues(horizontal = 16.dp)
                                ) { page ->
                                    val albumInfo = albumsSorted[page]
                                    val albumArtPath = albumCovers[albumInfo.key]
                                    val albumId = albumInfo.files.firstOrNull {
                                        it.coverAlbumId != null
                                    }?.coverAlbumId

                                    AlbumCard(
                                        albumName = albumInfo.name,
                                        albumArtist = albumInfo.albumArtist ?: artistName,
                                        trackCount = albumInfo.files.size,
                                        albumYear = albumInfo.year,
                                        albumArtPath = albumArtPath,
                                        albumId = albumId,
                                        onClick = {
                                            onNavigateToAlbumDetail(
                                                albumInfo.name,
                                                albumInfo.albumArtist
                                            )
                                        },
                                        modifier = Modifier
                                            .width(186.dp)
                                            .height(205.dp)
                                            .maskClip(MaterialTheme.shapes.extraLarge)
                                    )
                                }
                            }
                        }
                    }

                    // Songs 区域：直接平铺所有歌曲
                    if (files.isNotEmpty()) {
                        stickyHeader {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(MaterialTheme.colorScheme.background)
                            ) {
                                SectionHeader(title = "Songs")
                            }
                        }

                        items(files, key = { "song_${it.path}" }) { audioFile ->
                            SongListItem(
                                audioFile = audioFile,
                                onClick = {
                                    onNavigateToMetadata(
                                        audioFile.path,
                                        createAlbumArtSharedElementKey(audioFile.path)
                                    )
                                },
                                sharedTransitionScope = sharedTransitionScope,
                                animatedVisibilityScope = animatedVisibilityScope
                            )
                        }
                    }

                    // 空状态
                    if (files.isEmpty()) {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(32.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = stringResource(R.string.no_tracks_for_artist),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 专辑信息数据类
 */
private data class AlbumInfo(
    /** Album identity key — matches [CacheChangeKeys.extractAlbumKey]. */
    val key: String,
    val name: String,
    val albumArtist: String?,
    val files: List<com.voxly.domain.model.AudioFile>,
    val year: Int?
)

private val YEAR_REGEX = Regex("""\d{4}""")

/**
 * 从字符串提取 4 位年份
 */
private fun extractYear(rawYear: String?): Int? {
    val normalized = rawYear?.trim().orEmpty()
    if (normalized.isEmpty()) return null
    return YEAR_REGEX.find(normalized)?.value?.toIntOrNull()
}
