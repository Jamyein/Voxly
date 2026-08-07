package com.voxly.presentation.screens.artist

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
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
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.voxly.R
import com.voxly.domain.model.ArtistGroup
import com.voxly.domain.model.ArtistListItemState
import com.voxly.domain.model.AudioFile
import com.voxly.presentation.components.InlineLibrarySearchOverlay
import com.voxly.presentation.components.LibraryRefreshBox
import com.voxly.presentation.components.LazyGridCoverPreloader
import com.voxly.presentation.components.LocalBottomBarVisibilityController
import com.voxly.presentation.components.TopBarTheme
import com.voxly.presentation.components.VoxlyScaffold
import com.voxly.presentation.components.VoxlyTopAppBar
import com.voxly.presentation.components.chainNestedScrollConnections
import com.voxly.presentation.components.libraryContentPadding
import com.voxly.presentation.components.scrollbar.LazyVerticalGridScrollbar
import com.voxly.presentation.icons.AppIcon
import com.voxly.presentation.screens.filebrowser.getLeadingCharacter
import com.voxly.presentation.viewmodel.ArtistViewModel
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalSharedTransitionApi::class)
@Composable
internal fun ArtistScreenContent(
    viewModel: ArtistViewModel,
    onArtistClick: (ArtistGroup) -> Unit,
    onNavigateToSettings: () -> Unit,
    onShowSearchSheet: () -> Unit,
    searchActive: Boolean = false,
    onSearchDismiss: () -> Unit = {},
    onSearchFileClick: (AudioFile) -> Unit = {},
    modifier: Modifier = Modifier,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null
) {
    val artists by viewModel.artists.collectAsStateWithLifecycle()
    val artistListItems by viewModel.artistListItems.collectAsStateWithLifecycle()
    val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle()
    val coroutineScope = rememberCoroutineScope()

    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val gridState = rememberLazyGridState()
    val snackbarHostState = remember { SnackbarHostState() }

    // Force the top bar fully expanded while the search panel is open, so the
    // panel position under it never jumps when the bar was previously collapsed.
    LaunchedEffect(searchActive) {
        if (searchActive) scrollBehavior.state.heightOffset = 0f
    }

    // Get the bottom-bar visibility controller (provided by the host Scaffold via
    // ProvideBottomBarVisibilityController). Chained on the Scaffold modifier below so the
    // LazyColumn scroll events inside ArtistTabContent drive it.
    val bottomBarController = LocalBottomBarVisibilityController.current
    val bottomBarNestedScroll = remember(bottomBarController) {
        bottomBarController.nestedScrollConnection("Artists")
    }
    val chainedNestedScroll = remember(scrollBehavior, bottomBarNestedScroll) {
        chainNestedScrollConnections(scrollBehavior.nestedScrollConnection, bottomBarNestedScroll)
    }

    LaunchedEffect(Unit) {
        viewModel.scanError.collect { msg ->
            snackbarHostState.showSnackbar(msg, duration = SnackbarDuration.Short)
        }
    }

    LaunchedEffect(Unit) {
        // Only auto-refresh on a fresh install (empty cache). With cached data
        // the aggregator's direct cache read fills the list without a scan, so
        // this would otherwise flash the skeleton + pull-to-refresh each cold start.
        if (artists.isEmpty() && !isRefreshing && !viewModel.hasCachedData()) {
            viewModel.refresh()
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
                                detectTapGestures(onDoubleTap = {
                                    coroutineScope.launch {
                                        gridState.animateScrollToItem(0)
                                    }
                                })
                            }
                    ) {
                        Text(
                            text = stringResource(R.string.tab_artists)
                        )
                    }
                },
                scrollBehavior = scrollBehavior,
                actions = {
                    IconButton(onClick = onShowSearchSheet) {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = stringResource(R.string.cd_search)
                        )
                    }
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
                    if (artists.isEmpty() && !isRefreshing) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                text = stringResource(R.string.no_artists_found),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        ArtistTabContent(
                            artists = artists,
                            artistListItems = artistListItems,
                            onArtistClick = onArtistClick,
                            gridState = gridState,
                            sharedTransitionScope = sharedTransitionScope,
                            animatedVisibilityScope = animatedVisibilityScope
                        )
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
internal fun ArtistTabContent(
    artists: List<ArtistGroup>,
    artistListItems: List<ArtistListItemState>,
    onArtistClick: (ArtistGroup) -> Unit,
    gridState: LazyGridState? = null,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null
) {
    val lazyGridState = gridState ?: rememberLazyGridState()

    val artistMap = remember(artists) {
        artists.associateBy { it.name }
    }

    val bubbleFormatter: ((Int) -> String) = remember(artistListItems) {
        { index: Int ->
            artistListItems.getOrNull(index)?.let { getLeadingCharacter(it.name) } ?: "#"
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        if (artistListItems.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = stringResource(R.string.no_artists_found),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyVerticalGrid(
                state = lazyGridState,
                columns = GridCells.Adaptive(minSize = 160.dp),
                modifier = Modifier.fillMaxSize(),
                contentPadding = libraryContentPadding(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(artistListItems, key = { it.name }) { listItem ->
                    val targetArtist = artistMap[listItem.name]
                    val onItemClick = remember(targetArtist) {
                        { if (targetArtist != null) onArtistClick(targetArtist) }
                    }
                    Box(
                        modifier = Modifier.animateItem(
                            fadeInSpec = null,
                            fadeOutSpec = null,
                            placementSpec = MaterialTheme.motionScheme.defaultSpatialSpec()
                        )
                    ) {
                        ArtistGridItem(
                            artist = listItem,
                            onClick = onItemClick,
                            sharedTransitionScope = sharedTransitionScope,
                            animatedVisibilityScope = animatedVisibilityScope
                        )
                    }
                }
            }

            LazyGridCoverPreloader(
                gridState = lazyGridState,
                covers = remember(artistListItems) {
                    artistListItems.map { it.coverPath to it.coverAlbumId }
                }
            )
        }

        if (artistListItems.isNotEmpty()) {
            LazyVerticalGridScrollbar(
                state = lazyGridState,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 4.dp),
                showBubble = true,
                bubbleFormatter = bubbleFormatter
            )
        }
    }
}
