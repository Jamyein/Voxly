package com.voxly.presentation.screens.album

import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.voxly.R
import com.voxly.core.util.SortUtil
import com.voxly.data.local.AlbumLayoutMode
import com.voxly.data.local.AlbumSortOption
import com.voxly.domain.model.AlbumGroup
import com.voxly.domain.model.AudioFile
import com.voxly.presentation.components.InlineLibrarySearchOverlay
import com.voxly.presentation.components.LibraryRefreshBox
import com.voxly.presentation.components.LazyGridCoverPreloader
import com.voxly.presentation.components.LocalBottomBarVisibilityController
import com.voxly.presentation.components.SortMenuButton
import com.voxly.presentation.components.TopBarTheme
import com.voxly.presentation.components.VoxlyScaffold
import com.voxly.presentation.components.VoxlyTopAppBar
import com.voxly.presentation.components.animateExpand
import com.voxly.presentation.components.chainNestedScrollConnections
import com.voxly.presentation.components.indexbar.AlphabetIndex
import com.voxly.presentation.components.indexbar.LazyVerticalGridAlphabetIndexBar
import com.voxly.presentation.components.indexbar.alphabetIndexContentPadding
import com.voxly.presentation.components.libraryContentPadding
import com.voxly.presentation.components.scrollbar.LazyVerticalGridScrollbar
import com.voxly.presentation.components.AlbumArtImage
import com.voxly.presentation.components.createAlbumCoverSharedElementKey
import com.voxly.presentation.icons.AppIcon
import com.voxly.presentation.screens.filebrowser.AlbumGridItem
import com.voxly.presentation.theme.rememberSharedElementBoundsTransform
import com.voxly.presentation.viewmodel.AlbumViewModel
import com.voxly.presentation.viewmodel.ScrollPosition

/** Adaptive grid minimum cell width for albums. */
private val AlbumGridMinCellWidth = 160.dp

/**
 * Narrower minimum used while the A–Z index bar owns the trailing 20dp strip: keeps two
 * columns on 360dp-wide phones (available width 328dp, 158dp per card) instead of
 * collapsing to one, while cards stay close to their original size.
 */
private val AlbumGridMinCellWidthWithIndex = 156.dp

/** 顶栏单按钮布局切换：图标/描述指向下一个布局，点击在网格与唱片集之间切换。 */
@Composable
private fun AlbumLayoutToggle(
    current: AlbumLayoutMode,
    onSelect: (AlbumLayoutMode) -> Unit
) {
    val target = if (current == AlbumLayoutMode.GRID) AlbumLayoutMode.COLLECTION else AlbumLayoutMode.GRID
    IconButton(onClick = { onSelect(target) }) {
        Icon(
            imageVector = if (target == AlbumLayoutMode.GRID) Icons.Filled.GridView else Icons.Filled.Album,
            contentDescription = stringResource(
                if (target == AlbumLayoutMode.GRID) R.string.album_layout_grid
                else R.string.album_layout_collection
            )
        )
    }
}

/**
 * Extracts the best cover file path for an album.
 * Prefers files with MediaStore album ID, falls back to first file.
 */
private fun AlbumGroup.coverFilePath(): String? {
    return coverFile()?.path
}

/**
 * Extracts the best cover file for an album.
 * Prefers files with MediaStore album ID, falls back to first file.
 */
internal fun AlbumGroup.coverFile(): com.voxly.domain.model.AudioFile? {
    return files.firstOrNull {
        it.coverAlbumId != null
    } ?: files.firstOrNull()
}

/**
 * Album art image with shared element support.
 * Uses composition locals to access shared transition scope.
 */
/**
 * Album screen content (list/grid) without navigation.
 * Used as the list pane in dual-pane layout.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalSharedTransitionApi::class)
@Composable
internal fun AlbumScreenContent(
    viewModel: AlbumViewModel,
    onAlbumClick: (AlbumGroup) -> Unit,
    onNavigateToSettings: () -> Unit,
    onShowSearchSheet: () -> Unit,
    searchActive: Boolean = false,
    onSearchDismiss: () -> Unit = {},
    onSearchFileClick: (AudioFile) -> Unit = {},
    modifier: Modifier = Modifier,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null
) {
    
    val albums by viewModel.sortedAlbums.collectAsStateWithLifecycle()
    val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle()
    val sortOption by viewModel.sortOption.collectAsStateWithLifecycle(initialValue = AlbumSortOption.NAME_ASC.name)
    val layoutModeValue by viewModel.layoutMode.collectAsStateWithLifecycle(initialValue = AlbumLayoutMode.GRID.name)
    var scrollToTopTrigger by remember { mutableIntStateOf(0) }
    var isSortExpanded by remember { mutableStateOf(false) }
    // Incremented on every real sort switch (menu click). A fresh composition (tab re-entry)
    // resets it to 0, so it distinguishes "user switched sort" (must start at top) from
    // "screen re-entered" (restore the saved position).
    var sortChangeCount by remember { mutableIntStateOf(0) }

    LaunchedEffect(albums, isRefreshing) {
        // Only auto-refresh when there's genuinely no data — a fresh install with
        // an empty cache. When cached data exists the aggregator's direct cache
        // read fills the list without needing a scan, so this trigger would just
        // flash the skeleton + pull-to-refresh every cold start.
        if (albums.isEmpty() && !isRefreshing && !viewModel.hasCachedData()) {
            viewModel.refresh()
        }
    }

    val currentSortOption = remember(sortOption) {
        try {
            AlbumSortOption.valueOf(sortOption)
        } catch (e: IllegalArgumentException) {
            AlbumSortOption.NAME_ASC
        }
    }

    val currentLayoutMode = remember(layoutModeValue) {
        try {
            AlbumLayoutMode.valueOf(layoutModeValue)
        } catch (e: IllegalArgumentException) {
            AlbumLayoutMode.GRID
        }
    }

    val savedScrollPosition = remember(currentSortOption, currentLayoutMode) {
        viewModel.getScrollPosition("album_list_${currentLayoutMode.name}_${currentSortOption.name}")
    }

    var previousSortOptionName by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(sortOption) {
        previousSortOptionName = sortOption
    }

    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val snackbarHostState = remember { SnackbarHostState() }

    // Programmatic scrolling does not drive the collapsing bar; expand it explicitly
    // alongside AlbumTabContent's scroll-to-top effect.
    LaunchedEffect(scrollToTopTrigger) {
        if (scrollToTopTrigger > 0) scrollBehavior.animateExpand()
    }

    // Get the bottom-bar visibility controller (provided by the host Scaffold via
    // ProvideBottomBarVisibilityController). Chained on the Scaffold modifier below so the
    // LazyVerticalGrid / LazyColumn scroll events inside AlbumTabContent drive it.
    val bottomBarController = LocalBottomBarVisibilityController.current
    val bottomBarNestedScroll = remember(bottomBarController) {
        bottomBarController.nestedScrollConnection("Albums")
    }
    val chainedNestedScroll = remember(scrollBehavior, bottomBarNestedScroll) {
        chainNestedScrollConnections(scrollBehavior.nestedScrollConnection, bottomBarNestedScroll)
    }

    LaunchedEffect(Unit) {
        viewModel.scanError.collect { msg ->
            snackbarHostState.showSnackbar(msg, duration = SnackbarDuration.Short)
        }
    }

    VoxlyScaffold(
        modifier = Modifier.nestedScroll(chainedNestedScroll),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            VoxlyTopAppBar(
                large = true,
                theme = TopBarTheme.Library,
                title = {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .pointerInput(Unit) {
                                detectTapGestures(onDoubleTap = { scrollToTopTrigger++ })
                            }
                    ) {
                        Text(
                            text = stringResource(R.string.nav_albums)
                        )
                    }
                },
                scrollBehavior = scrollBehavior,
                actions = {
                    AlbumLayoutToggle(
                        current = currentLayoutMode,
                        onSelect = { mode ->
                            if (mode != currentLayoutMode) viewModel.setLayoutMode(mode)
                        }
                    )
                    IconButton(onClick = onShowSearchSheet) {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = stringResource(R.string.cd_search)
                        )
                    }
                    SortMenuButton(
                        expanded = isSortExpanded,
                        onExpandedChange = { isSortExpanded = it },
                        currentSortOption = currentSortOption,
                        options = AlbumSortOption.entries,
                        optionLabelResId = { it.labelResId() },
                        contentDescription = stringResource(R.string.album_sort_label),
                        onSortOptionChange = { option ->
                            if (option != currentSortOption) {
                                sortChangeCount++
                                viewModel.setSortOption(option.name)
                            }
                        }
                    )
                    IconButton(onClick = onNavigateToSettings) {
                        Icon(
                            imageVector = AppIcon.Settings.vector,
                            contentDescription = stringResource(R.string.nav_settings)
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        Box(modifier = modifier.fillMaxSize()) {
            Surface(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = innerPadding.calculateTopPadding())
            ) {
                LibraryRefreshBox(
                    isRefreshing = isRefreshing,
                    onRefresh = { viewModel.refresh() },
                    scrollBehavior = scrollBehavior
                ) {
                    if (albums.isEmpty() && !isRefreshing) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                text = stringResource(R.string.no_albums_found),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        // Key on the sort so the grid is recreated exactly when the re-sorted
                        // list lands: after a real switch (sortChangeCount > 0) it starts at the
                        // top; on tab re-entry (fresh composition, count == 0) it restores.
                        key(currentSortOption, currentLayoutMode) {
                            AlbumTabContent(
                                albums = albums,
                                onAlbumClick = onAlbumClick,
                                scrollToTopTrigger = scrollToTopTrigger,
                                sortOption = currentSortOption,
                                layoutMode = currentLayoutMode,
                                startFromTop = sortChangeCount > 0,
                                savedScrollPosition = savedScrollPosition,
                                onSaveScrollPosition = { index, offset ->
                                    val sortKey = previousSortOptionName ?: currentSortOption.name
                                    viewModel.saveScrollPosition(
                                        "album_list_${currentLayoutMode.name}_$sortKey",
                                        index,
                                        offset
                                    )
                                },
                                sharedTransitionScope = sharedTransitionScope,
                                animatedVisibilityScope = animatedVisibilityScope
                            )
                        }
                    }
                }
            }

            InlineLibrarySearchOverlay(
                visible = searchActive,
                onDismiss = onSearchDismiss,
                onFileClick = onSearchFileClick,
                modifier = Modifier
                    .matchParentSize()
                    .padding(top = innerPadding.calculateTopPadding())
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun AlbumTabContent(
    albums: List<AlbumGroup>,
    onAlbumClick: (AlbumGroup) -> Unit,
    scrollToTopTrigger: Int = 0,
    sortOption: AlbumSortOption? = null,
    layoutMode: AlbumLayoutMode = AlbumLayoutMode.GRID,
    startFromTop: Boolean = false,
    savedScrollPosition: com.voxly.presentation.viewmodel.ScrollPosition? = null,
    onSaveScrollPosition: ((Int, Int) -> Unit)? = null,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null
) {
    val isYearSort = sortOption == AlbumSortOption.YEAR_DESC
    // Album names are sorted ascending whenever the year grouping is not active.
    val isNameSort = sortOption == null || sortOption == AlbumSortOption.NAME_ASC
    val alphabetIndex = remember(albums, isNameSort) {
        if (isNameSort) {
    AlphabetIndex.build(albums) { SortUtil.indexLabel(it.name) }
        } else {
            AlphabetIndex.Empty
        }
    }

    // Restore the saved scroll position, unless the sort just changed (startFromTop) —
    // then the grid is (re)created at the top.
    val gridState = rememberLazyGridState(
        initialFirstVisibleItemIndex = if (startFromTop) 0 else savedScrollPosition?.index ?: 0,
        initialFirstVisibleItemScrollOffset = if (startFromTop) 0 else savedScrollPosition?.offset ?: 0
    )

    LaunchedEffect(scrollToTopTrigger) {
        if (scrollToTopTrigger > 0) {
            gridState.animateScrollToItem(0)
        }
    }

    // Save scroll position when leaving
    DisposableEffect(sortOption) {
        onDispose {
            onSaveScrollPosition?.invoke(gridState.firstVisibleItemIndex, gridState.firstVisibleItemScrollOffset)
        }
    }

    if (layoutMode == AlbumLayoutMode.COLLECTION) {
        AlbumCollectionContent(
            albums = albums,
            onAlbumClick = onAlbumClick,
            sortOption = sortOption,
            scrollToTopTrigger = scrollToTopTrigger,
            startFromTop = startFromTop,
            savedScrollPosition = savedScrollPosition,
            onSaveScrollPosition = onSaveScrollPosition,
            sharedTransitionScope = sharedTransitionScope,
            animatedVisibilityScope = animatedVisibilityScope
        )
        return
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        if (albums.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = stringResource(R.string.no_albums_found),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            if (isYearSort) {
                AlbumYearGroupedContent(
                    albums = albums,
                    onAlbumClick = onAlbumClick,
                    isDescending = true,
                    scrollToTopTrigger = scrollToTopTrigger,
                    startFromTop = startFromTop,
                    savedScrollPosition = savedScrollPosition,
                    onSaveScrollPosition = onSaveScrollPosition,
                    sharedTransitionScope = sharedTransitionScope,
                    animatedVisibilityScope = animatedVisibilityScope
                )
            } else {
               LazyVerticalGrid(
                   state = gridState,
                    columns = GridCells.Adaptive(
                        if (isNameSort) AlbumGridMinCellWidthWithIndex else AlbumGridMinCellWidth
                    ),
                   modifier = Modifier.fillMaxSize(),
                   contentPadding = libraryContentPadding(
                       end = if (isNameSort) alphabetIndexContentPadding() else 12.dp
                   ),
                   horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp),
                   verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp)
               ) {
                    items(
                        count = albums.size,
                        key = { index -> albumStableKey(albums[index]) }
                    ) { index ->
                        val album = albums[index]
                        val onItemClick = remember(album) { { onAlbumClick(album) } }
                        Box(
                            modifier = Modifier
                        ) {
                            AlbumGridItem(
                                album = album,
                                onClick = onItemClick,
                                sharedTransitionScope = sharedTransitionScope,
                                animatedVisibilityScope = animatedVisibilityScope
                            )
                        }
                    }
                }

                LazyGridCoverPreloader(
                    gridState = gridState,
                    covers = remember(albums) {
                        albums.map { album ->
                            val f = album.coverFile()
                            if (f != null) f.path to f.coverAlbumId else null to null
                        }
                    }
                )
            }
        }

        if (!isYearSort && albums.isNotEmpty()) {
            if (isNameSort) {
                LazyVerticalGridAlphabetIndexBar(
                    state = gridState,
                    index = alphabetIndex,
                    modifier = Modifier.align(Alignment.CenterEnd)
                )
            } else {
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
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun AlbumYearGroupedContent(
    albums: List<AlbumGroup>,
    onAlbumClick: (AlbumGroup) -> Unit,
    isDescending: Boolean = false,
    scrollToTopTrigger: Int = 0,
    startFromTop: Boolean = false,
    savedScrollPosition: com.voxly.presentation.viewmodel.ScrollPosition? = null,
    onSaveScrollPosition: ((Int, Int) -> Unit)? = null,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null
) {
    // Restore the saved scroll position, unless the sort just changed (startFromTop) —
    // then the grid is (re)created at the top.
    val gridState = rememberLazyGridState(
        initialFirstVisibleItemIndex = if (startFromTop) 0 else savedScrollPosition?.index ?: 0,
        initialFirstVisibleItemScrollOffset = if (startFromTop) 0 else savedScrollPosition?.offset ?: 0
    )

    LaunchedEffect(scrollToTopTrigger) {
        if (scrollToTopTrigger > 0) {
            gridState.animateScrollToItem(0)
        }
    }

    // Save scroll position when leaving
    DisposableEffect(albums.size) {
        onDispose {
            onSaveScrollPosition?.invoke(gridState.firstVisibleItemIndex, gridState.firstVisibleItemScrollOffset)
        }
    }

    val albumsByYear = remember(albums, isDescending) {
        albums.groupBy { album ->
            getAlbumDisplayYear(album) ?: 0
        }.toSortedMap(if (isDescending) compareByDescending { it } else compareBy { it })
    }

    val yearGroups = remember(albumsByYear) {
        albumsByYear.map { (year, yearAlbums) ->
            YearGroup(year, yearAlbums)
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Adaptive(160.dp),
            modifier = Modifier.fillMaxSize(),
            contentPadding = libraryContentPadding(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            yearGroups.forEach { yearGroup ->
                item(
                    key = "header_${yearGroup.year}",
                    span = { GridItemSpan(maxLineSpan) }
                ) {
                    Text(
                        text = if (yearGroup.year == 0) "N/A" else yearGroup.year.toString(),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp)
                    )
                }

                items(
                    count = yearGroup.albums.size,
                    key = { index -> "album_${yearGroup.year}_${albumStableKey(yearGroup.albums[index])}" }
                ) { albumIndex ->
                    val album = yearGroup.albums[albumIndex]
                    val onItemClick = remember(album) { { onAlbumClick(album) } }
                    Box(
                        modifier = Modifier
                    ) {
                        AlbumGridItem(
                            album = album,
                            onClick = onItemClick,
                            sharedTransitionScope = sharedTransitionScope,
                            animatedVisibilityScope = animatedVisibilityScope
                        )
                    }
                }
            }
        }

        // covers aligned to grid item order (one null header slot per year group)
        LazyGridCoverPreloader(
            gridState = gridState,
            covers = remember(yearGroups) {
                yearGroups.flatMap { group ->
                    listOf<Pair<String?, Long?>>(null to null) + group.albums.map { album ->
                        val f = album.coverFile()
                        if (f != null) f.path to f.coverAlbumId else null to null
                    }
                }
            }
        )

        LazyVerticalGridScrollbar(
            state = gridState,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 4.dp),
            showBubble = false
        )
    }
}
