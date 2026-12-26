package com.voxly.presentation.navigation

import android.app.Activity
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.navigation3.SupportingPaneSceneStrategy
import androidx.compose.material3.adaptive.navigation3.rememberSupportingPaneSceneStrategy
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.metadata
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.scene.Scene
import androidx.navigation3.scene.SceneStrategy
import androidx.navigation3.ui.LocalNavAnimatedContentScope
import androidx.navigation3.ui.NavDisplay
import com.voxly.R
import com.voxly.core.util.LogManager
import com.voxly.data.local.AlbumSortOption
import com.voxly.data.local.cover.CoverUriProvider
import com.voxly.domain.model.AlbumGroup
import com.voxly.domain.model.ArtistGroup
import com.voxly.domain.model.CoverShapeSlot
import com.voxly.presentation.icons.AppIcon
import com.voxly.presentation.components.AnimatedBottomBarContainer
import com.voxly.presentation.components.FloatingNavDestination
import com.voxly.presentation.components.FloatingToolbarNavigationBar
import com.voxly.presentation.components.ProvideBottomBarVisibilityController
import com.voxly.presentation.components.createAlbumArtSharedElementKey
import com.voxly.presentation.screens.ReplayGainScannerScreen
import com.voxly.presentation.screens.SettingsScreen
import com.voxly.presentation.screens.album.AlbumAdaptiveScreen
import com.voxly.presentation.screens.album.AlbumDetailScreen
import com.voxly.presentation.screens.album.AlbumTabContent
import com.voxly.presentation.screens.artist.ArtistScreenContent
import com.voxly.presentation.screens.artist.ArtistDetailScreen
import com.voxly.presentation.screens.filebrowser.DirectoryContentAdaptiveScreen
import com.voxly.presentation.screens.filebrowser.FileBrowserAdaptiveScreen
import com.voxly.presentation.screens.log.LogViewerScreen
import com.voxly.presentation.screens.settings.SourceSettingsScreen
import com.voxly.presentation.screens.settings.CoverShapeSettingsScreen
import com.voxly.presentation.screens.settings.PersonalizationScreen
import com.voxly.presentation.screens.metadata.LyricsPosterScreen
import com.voxly.presentation.screens.metadata.LyricsSelectorScreen
import com.voxly.presentation.screens.metadata.MetadataEditorScreen
import com.voxly.presentation.screens.metadata.OnlineCoverSearchScreen
import com.voxly.presentation.screens.metadata.OnlineLyricsSearchScreen
import com.voxly.presentation.screens.metadata.OnlineMetadataScreen
import com.voxly.presentation.theme.ExpressiveAnimations
import com.voxly.presentation.theme.CoverShapes
import com.voxly.presentation.theme.LocalCoverShapes
import com.voxly.presentation.theme.LocalReducedMotion
import com.voxly.presentation.theme.PageTransitionType
import com.voxly.presentation.theme.ProvideCoverOverlayClip
import com.voxly.presentation.theme.rememberPaneBoundsAnimationSpec
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.ui.unit.IntRect
import com.voxly.presentation.viewmodel.AlbumDetailViewModel
import com.voxly.presentation.viewmodel.AlbumViewModel
import com.voxly.presentation.viewmodel.ArtistDetailViewModel
import com.voxly.presentation.viewmodel.ArtistViewModel
import com.voxly.presentation.viewmodel.LibraryBatchViewModel
import com.voxly.presentation.viewmodel.LibraryScanViewModel
import com.voxly.presentation.viewmodel.LibrarySettingsViewModel
import com.voxly.presentation.viewmodel.LibraryViewModel
import com.voxly.presentation.viewmodel.NavigationStateViewModel
import com.voxly.presentation.viewmodel.LyricsPosterViewModel
import com.voxly.presentation.viewmodel.LyricsSelectorViewModel
import com.voxly.presentation.viewmodel.MetadataEditorViewModel
import com.voxly.presentation.viewmodel.OnlineCoverSearchViewModel
import com.voxly.presentation.viewmodel.OnlineLyricsSearchViewModel
import com.voxly.presentation.viewmodel.OnlineMetadataViewModel
import com.voxly.presentation.viewmodel.ReplayGainViewModel
import timber.log.Timber

/**
 * Builds the NavDisplay transition metadata for a [PageTransitionType]. Every route is
 * classified by the MotionScheme token it consumes (see the entry<…> calls below); predictive
 * back uses the M3 full-screen preview except for shared-element routes, which stay fade-only
 * (see [ExpressiveAnimations.pageTransitions]).
 */
@Composable
private fun pageTransitionMetadata(type: PageTransitionType): Map<String, Any> {
    val transitions = ExpressiveAnimations.pageTransitions(type)
    val scheme = MaterialTheme.motionScheme
    val reducedMotion = LocalReducedMotion.current
    // The transition factories already remember by scheme; remember the metadata map too so
    // its entry lambdas aren't rebuilt on every NavDisplay recomposition.
    return remember(type, scheme, reducedMotion) {
        metadata {
            put(NavDisplay.TransitionKey) { transitions.enter togetherWith transitions.exit }
            put(NavDisplay.PopTransitionKey) { transitions.popEnter togetherWith transitions.popExit }
            put(NavDisplay.PredictivePopTransitionKey) { swipeEdge -> transitions.predictive(swipeEdge) }
        }
    }
}

/**
 * Blocks pointer input on NavEntries whose scene is animating out, so taps can't land on a page
 * that's visually gone. NavDisplay keeps the outgoing scene composed (and hit-testable) for the
 * whole transition and Compose hit-testing ignores alpha/scale, so without this, taps during a push
 * fall through the new screen's empty areas onto the list beneath, and during a pop the invisible
 * outgoing screen (rendered on top) swallows every tap. AnimatedContent gives each entering/exiting
 * content its own AnimatedVisibilityScope; the exiting content's EnterExitState targets PostExit
 * while the entering/settled content targets Visible.
 *
 * Robustness (lesson #54): the consume decision is read from `transition.targetState` **per event**
 * inside the pointerInput (a live snapshot read), not only at composition time. This engages the
 * moment the state leaves Visible with zero recomposition lag, and releases immediately when a
 * predictive-back gesture is cancelled (targetState returns to Visible). The pointerInput is still
 * installed conditionally (only while exiting) so the settled page has NO pointerInput node on its
 * root — an idle one would make the ComposeView report every edge touch as handled and suppress
 * the system's first predictive-back gesture.
 */
@Composable
private fun transitionInputBlocker(): NavEntryDecorator<NavKey> = remember {
    NavEntryDecorator<NavKey>(
        decorate = @Composable { entry ->
            val transition = LocalNavAnimatedContentScope.current.transition
            val exiting =
                transition.targetState != EnterExitState.Visible
            val blockModifier =
                if (exiting) {
                    // Only install the consuming pointer node while exiting — an idle pointerInput
                    // on every entry root makes the ComposeView report edge touches as handled,
                    // which can suppress the system's first predictive-back gesture.
                    Modifier
                        // Cover the WHOLE scene area, not just the exiting content's own bounds:
                        // a smaller-than-screen exiting page (insets, partial layouts) would
                        // otherwise leave a rim where taps leak through to the page beneath.
                        .fillMaxSize()
                        .pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) {
                                    val event = awaitPointerEvent(PointerEventPass.Initial)
                                    if (transition.targetState != EnterExitState.Visible) {
                                        event.changes.forEach { it.consume() }
                                    }
                                }
                            }
                        }
                } else {
                    Modifier
                }
            // 共享封面过渡的形状 OverlayClip 由各页面 entry 用 ProvideCoverOverlayClip 按
            // 本页/对端槽位预先创建一次（行内复用），这里只负责过渡期间的输入拦截。
            Box(modifier = blockModifier) { entry.Content() }
        }
    )
}

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalMaterial3AdaptiveApi::class,
    ExperimentalSharedTransitionApi::class
)
@Composable
fun MP3TagNavHost() {
    val libraryViewModel: LibraryViewModel = hiltViewModel()
    val libraryScanViewModel: LibraryScanViewModel = hiltViewModel()
    val librarySettingsViewModel: LibrarySettingsViewModel = hiltViewModel()
    val libraryBatchViewModel: LibraryBatchViewModel = hiltViewModel()
    val navigationStateViewModel: NavigationStateViewModel = hiltViewModel()

    // 六页封面形状设置：DataStore 流 → MaterialShapes 目录项，经 LocalCoverShapes 提供给所有页面
    val coverShapeSettings by librarySettingsViewModel.coverShapeSettings.collectAsStateWithLifecycle()
    val coverStyleSettings by librarySettingsViewModel.coverStyleSettings.collectAsStateWithLifecycle()
    val coverShapes = remember(coverShapeSettings, coverStyleSettings) {
        CoverShapes.from(coverShapeSettings, coverStyleSettings)
    }

    // Held in an activity-scoped ViewModel so the navigation position survives activity
    // recreation (e.g. the system relaunch on the first per-app locale application).
    val topLevelBackStack = navigationStateViewModel.topLevelBackStack

    val topLevelRoute = topLevelBackStack.topLevelKey
    val showNavigationBar = isMainScreenKey(topLevelBackStack.backStack.lastOrNull())

    CompositionLocalProvider(LocalCoverShapes provides coverShapes) {
    SharedTransitionLayout {
        val sharedTransitionScope = this@SharedTransitionLayout

        val navDisplayContent: @Composable () -> Unit = {
            // The shared BottomBarVisibilityController is provided by the outer wrapper that
            // wraps the Scaffold below (see comment at the Scaffold call). Both the bottomBar
            // slot (which reads `isVisible` to slide the bar in/out) and inner screens
            // (FileBrowser, Albums, Artists — which register a NestedScrollConnection) need to
            // resolve the controller, so it MUST sit above the Scaffold so both slots see it.
            MP3TagNavDisplay(
                topLevelBackStack = topLevelBackStack,
                sharedTransitionScope = sharedTransitionScope,
                libraryViewModel = libraryViewModel,
                libraryScanViewModel = libraryScanViewModel,
                librarySettingsViewModel = librarySettingsViewModel,
                libraryBatchViewModel = libraryBatchViewModel
            )
        }

        val isFileSelected = topLevelRoute is FileBrowser
        val isAlbumsSelected = topLevelRoute is Albums
        val isArtistsSelected = topLevelRoute is Artists

        val onFileBrowserClick = dropUnlessResumed {
            if (!isFileSelected) topLevelBackStack.addTopLevel(FileBrowser)
        }
        val onAlbumsClick = dropUnlessResumed {
            if (!isAlbumsSelected) topLevelBackStack.addTopLevel(Albums)
        }
        val onArtistsClick = dropUnlessResumed {
            if (!isArtistsSelected) topLevelBackStack.addTopLevel(Artists)
        }

        // The floating pill is the ONLY bottom navigation at every window size — the old
        // compact-width M3 NavigationBar and the expanded-width ModalWideNavigationRail are
        // gone. Destinations are static descriptors so the bar can hit-test a horizontal drag
        // against their measured bounds and morph its indicator between them.
        val filesLabel = stringResource(R.string.nav_files)
        val albumsLabel = stringResource(R.string.nav_albums)
        val artistsLabel = stringResource(R.string.nav_artists)
        val destinations = remember(filesLabel, albumsLabel, artistsLabel) {
            listOf(
                FloatingNavDestination(
                    label = filesLabel,
                    icon = AppIcon.FolderOutlined.vector,
                    selectedIcon = AppIcon.Folder.vector
                ),
                FloatingNavDestination(
                    label = albumsLabel,
                    icon = AppIcon.AlbumOutlined.vector,
                    selectedIcon = AppIcon.Album.vector
                ),
                FloatingNavDestination(
                    label = artistsLabel,
                    icon = AppIcon.ArtistOutlined.vector,
                    selectedIcon = AppIcon.Artist.vector
                )
            )
        }
        val selectedIndex = when {
            isFileSelected -> 0
            isAlbumsSelected -> 1
            else -> 2
        }
        val onSelectDestination: (Int) -> Unit = { index ->
            when (index) {
                0 -> onFileBrowserClick()
                1 -> onAlbumsClick()
                else -> onArtistsClick()
            }
        }

        // **Edge-to-edge note**: M3 Scaffold's source comment says
        //   "Scaffold will take the insets into account from the top/bottom only if the
        //    topBar/bottomBar are not present, as the scaffold expect topBar/bottomBar to
        //    handle insets instead."
        // With our empty topBar slot, the default `contentWindowInsets` (system bars) would
        // cause the outer Scaffold to consume the status-bar inset, pushing the inner screen
        // Scaffolds' TopAppBars down so they cannot reach the status bar. The floating pill
        // handles its own safe-drawing insets, so the shell claims NO insets
        // (`contentWindowInsets = WindowInsets(0)`) and lets each inner screen handle its own.

        // Wrap the Scaffold so BOTH the bottomBar slot (which calls
        // AnimatedBottomBarContainer and reads LocalBottomBarVisibilityController.current)
        // AND the inner content subtree (where FileBrowser/Albums/Artists bind their
        // NestedScrollConnection) can resolve the controller. The previous design wrapped
        // only navDisplayContent (a child of the content slot), which meant the bottomBar
        // slot crashed on paths that previously never rendered the bar — e.g. large-screen
        // + floating bottom bar enabled. The screenId changes when the top-level destination
        // changes, which causes the controller to reset its scroll accumulator
        // (see BottomBarVisibilityController.bind).
        ProvideBottomBarVisibilityController(screenId = topLevelBackStack.topLevelKey.toString()) {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                bottomBar = {
                    // Always composed: the slot must stay alive while leaving a top-level screen,
                    // otherwise the exit animation is skipped and the bar vanishes in one frame
                    // (and re-appears with no enter animation on return).
                    // AnimatedBottomBarContainer also reads the scroll visibility from the shared
                    // BottomBarVisibilityController (provided above) and floats the pill up/down
                    // as a pure translation; the page below keeps its full-size layout throughout.
                    AnimatedBottomBarContainer(visible = showNavigationBar) {
                        FloatingToolbarNavigationBar(
                            destinations = destinations,
                            selectedIndex = selectedIndex,
                            onSelect = onSelectDestination
                        )
                    }
                }
            ) { _ ->
                // The floating pill OVERLAYS the content: no innerPadding reservation, so pages
                // run edge-to-edge behind the capsule. Reserving it would leave a band of the
                // Scaffold's containerColor (near-black in dark theme) between list and pill.
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                ) {
                    navDisplayContent()
                }
            }
        }   // closes ProvideBottomBarVisibilityController
    }       // closes SharedTransitionLayout
    }       // closes CompositionLocalProvider(LocalCoverShapes)
}           // closes MP3TagNavHost


@OptIn(
    ExperimentalSharedTransitionApi::class,
    ExperimentalMaterial3AdaptiveApi::class
)
@Composable
private fun MP3TagNavDisplay(
    topLevelBackStack: TopLevelBackStack<NavKey>,
    sharedTransitionScope: SharedTransitionScope,
    libraryViewModel: LibraryViewModel,
    libraryScanViewModel: LibraryScanViewModel,
    librarySettingsViewModel: LibrarySettingsViewModel,
    libraryBatchViewModel: LibraryBatchViewModel
) {
    // 列表→编辑器/详情的封面 URI 快速通道：点击时用 CoverUriProvider 解析与列表行完全相同的 URI
    // （列表行渲染时已填充其静态 folder/embedded 缓存，命中 µs 级）随 NavKey 传入目标端 →
    // 目标端首帧 model 与列表行同 memoryCacheKey → 命中内存缓存 → 共享过渡首帧直接出图，
    // 消除"过渡开始时目标端无图 → 占位闪烁"（专辑详情 MediaStore 场景目标端同步构造同 URI 已命中）。
    val context = LocalContext.current
    val coverUriProvider = remember(context) { CoverUriProvider(context.applicationContext) }

    // Black-box route tracking: keep the visible screen in report headers and the log
    // stream, so crash/stall reports can say what the app was doing.
    val currentRouteKey = topLevelBackStack.backStack.lastOrNull()
    LaunchedEffect(currentRouteKey) {
        currentRouteKey?.let { LogManager.markRoute(describeNavKey(it)) }
    }
    // Supporting-pane scenes (Online*) have no route transition metadata. Give NavDisplay the
    // app-level effects-token fallback so compact navigation never drops to Navigation3's
    // 700 ms default, and predictive back follows the M3 full-screen preview.
    val fallbackTransitions = ExpressiveAnimations.pageTransitions(PageTransitionType.FadeEffects)
    // Theme-linked bounds spec for the adaptive supporting-pane scene (Online* screens), so
    // the pane motion follows the default spatial token and collapses under reduced motion.
    val paneBoundsSpec = rememberPaneBoundsAnimationSpec()
    val navigateToMetadataEditor: (String, String?) -> Unit = remember(
        topLevelBackStack, coverUriProvider
    ) {
        { filePath, coverTag ->
            // Navigate on the same frame as the tap. The cached URI only speeds up the shared
            // element's first frame; on a miss the editor resolves its own album-art fallback.
            // 共享封面飞入来源：歌曲列表（文件页 / 文件夹内容）或艺术家详情的歌曲行；其它入口
            // 没有共享封面源，留空即可。
            val currentKey = topLevelBackStack.backStack.lastOrNull()
            val sourceSlot = when {
                currentKey is ArtistDetail -> CoverShapeSlot.ARTIST_DETAIL
                currentKey == FileBrowser || currentKey is DirectoryContent -> CoverShapeSlot.SONG_LIST
                else -> null
            }
            topLevelBackStack.add(
                MetadataEditor(
                    filePath,
                    coverTag ?: "",
                    coverUri = coverUriProvider.peekCoverUri(albumId = null, filePath = filePath)
                        ?.toString() ?: "",
                    coverShapeFrom = sourceSlot?.name ?: ""
                )
            )
        }
    }

    NavDisplay(
        backStack = topLevelBackStack.backStack,
        entryDecorators = listOf(
            rememberSaveableStateHolderNavEntryDecorator(),
            transitionInputBlocker()
        ),
        // Root tab has nothing left to pop — let the back gesture exit the app instead of
        // being swallowed (Child pages still pop normally).
        onBack = {
            if (!topLevelBackStack.removeLast()) {
                (context as? Activity)?.finish()
            }
        },
        transitionSpec = { fallbackTransitions.enter togetherWith fallbackTransitions.exit },
        popTransitionSpec = { fallbackTransitions.popEnter togetherWith fallbackTransitions.popExit },
        predictivePopTransitionSpec = { swipeEdge -> fallbackTransitions.predictive(swipeEdge) },
        entryProvider = entryProvider<NavKey> {
            entry<FileBrowser>(metadata = pageTransitionMetadata(PageTransitionType.FadeEffects)) {
                val animatedVisibilityScope = LocalNavAnimatedContentScope.current
                ProvideCoverOverlayClip(
                    mySlot = CoverShapeSlot.SONG_LIST,
                    otherSlot = CoverShapeSlot.METADATA_EDITOR,
                    transition = animatedVisibilityScope.transition,
                ) {
                FileBrowserAdaptiveScreen(
                    viewModel = libraryViewModel,
                    scanViewModel = libraryScanViewModel,
                    settingsViewModel = librarySettingsViewModel,
                    onNavigateToDirectory = { directoryUri, directoryName ->
                        topLevelBackStack.add(DirectoryContent(directoryUri, directoryName))
                    },
                    onNavigateToMetadata = navigateToMetadataEditor,
                    onNavigateToOnlineMetadata = {},
                    onNavigateToOnlineLyricsSearch = {},
                    onNavigateToOnlineCoverSearch = {},
                    onNavigateToLyricsSelector = { _, _, _, _, _ -> },
                    onNavigateToSettings = { topLevelBackStack.add(Settings) },
                    onNavigateBack = {},
                    sharedTransitionScope = sharedTransitionScope,
                    animatedVisibilityScope = animatedVisibilityScope
                )
                }
            }

            entry<Albums>(metadata = pageTransitionMetadata(PageTransitionType.FadeEffects)) {
                val animatedVisibilityScope = LocalNavAnimatedContentScope.current
                ProvideCoverOverlayClip(
                    mySlot = CoverShapeSlot.ALBUM_LIST,
                    otherSlot = CoverShapeSlot.ALBUM_DETAIL,
                    transition = animatedVisibilityScope.transition,
                ) {
                AlbumAdaptiveScreen(
                    onNavigateToSettings = { topLevelBackStack.add(Settings) },
                    onNavigateToAlbumDetail = { albumGroup ->
                        // 携带列表页已渲染的封面来源（与 AlbumGridItem 的选图逻辑一致），
                        // 详情页首帧即可命中同一 memoryCacheKey 的位图。
                        val coverFile = albumGroup.files.firstOrNull {
                            it.coverAlbumId != null
                        } ?: albumGroup.files.firstOrNull()
                        topLevelBackStack.add(
                            AlbumDetail(
                                albumName = albumGroup.name,
                                albumArtist = albumGroup.albumArtist ?: "",
                                initialCoverAlbumId = coverFile?.coverAlbumId ?: 0,
                                initialCoverPath = coverFile?.path ?: "",
                            )
                        )
                    },
                    onNavigateToMetadata = navigateToMetadataEditor,
                    onNavigateBack = {},
                    sharedTransitionScope = sharedTransitionScope,
                    animatedVisibilityScope = animatedVisibilityScope
                )
                }
            }

            @OptIn(ExperimentalMaterial3Api::class)
            entry<Artists>(metadata = pageTransitionMetadata(PageTransitionType.FadeEffects)) {
                val animatedVisibilityScope = LocalNavAnimatedContentScope.current
                val artistViewModel: ArtistViewModel = hiltViewModel()
                var showSearchSheet by remember { mutableStateOf(false) }
                ProvideCoverOverlayClip(
                    mySlot = CoverShapeSlot.ARTIST_LIST,
                    otherSlot = CoverShapeSlot.ARTIST_DETAIL,
                    transition = animatedVisibilityScope.transition,
                ) {
                ArtistScreenContent(
                    viewModel = artistViewModel,
                    onNavigateToSettings = { topLevelBackStack.add(Settings) },
                    onArtistClick = { artistGroup ->
                        topLevelBackStack.add(ArtistDetail(artistGroup.name))
                    },
                    onShowSearchSheet = { showSearchSheet = true },
                    searchActive = showSearchSheet,
                    onSearchDismiss = { showSearchSheet = false },
                    onSearchFileClick = { audioFile ->
                        showSearchSheet = false
                        // Search hits may never have been rendered as a row, so the peek can
                        // miss; the editor falls back to the album id / embedded art it loads.
                        topLevelBackStack.add(
                            MetadataEditor(
                                audioFile.path,
                                createAlbumArtSharedElementKey(audioFile.path),
                                coverUri = coverUriProvider.peekCoverUri(
                                    audioFile.coverAlbumId,
                                    audioFile.path
                                )?.toString() ?: ""
                            )
                        )
                    },
                    modifier = Modifier.fillMaxSize(),
                    sharedTransitionScope = sharedTransitionScope,
                    animatedVisibilityScope = animatedVisibilityScope
                )
                }
            }

            entry<Settings>(metadata = pageTransitionMetadata(PageTransitionType.DefaultSpatial)) {
                SettingsEntry(topLevelBackStack)
            }

            entry<DirectoryContent>(
                clazzContentKey = { key -> "DirectoryContent_${key.directoryUri}" },
                metadata = pageTransitionMetadata(PageTransitionType.DefaultSpatial)
            ) { key ->
                val animatedVisibilityScope = LocalNavAnimatedContentScope.current
                ProvideCoverOverlayClip(
                    mySlot = CoverShapeSlot.SONG_LIST,
                    otherSlot = CoverShapeSlot.METADATA_EDITOR,
                    transition = animatedVisibilityScope.transition,
                ) {
                DirectoryContentAdaptiveScreen(
                    directoryUri = key.directoryUri,
                    directoryName = key.directoryName,
                    viewModel = libraryViewModel,
                    scanViewModel = libraryScanViewModel,
                    settingsViewModel = librarySettingsViewModel,
                    batchViewModel = libraryBatchViewModel,
                    onNavigateBack = { topLevelBackStack.removeLast() },
                    onNavigateToMetadata = navigateToMetadataEditor,
                    onNavigateToReplayGain = { filePaths ->
                        topLevelBackStack.add(ReplayGainScanner(filePaths))
                    },
                    onNavigateToOnlineMetadata = {
                        topLevelBackStack.add(OnlineMetadata(key.directoryUri))
                    },
                    onNavigateToOnlineLyricsSearch = {
                        topLevelBackStack.add(OnlineLyricsSearch(key.directoryUri))
                    },
                    onNavigateToOnlineCoverSearch = {
                        topLevelBackStack.add(OnlineCoverSearch(key.directoryUri))
                    },
                    onNavigateToLyricsSelector = { filePath, title, artist, album, _ ->
                        topLevelBackStack.add(
                            LyricsSelector(
                                filePath = filePath,
                                title = title,
                                artist = artist,
                                album = album
                            )
                        )
                    },
                    sharedTransitionScope = sharedTransitionScope,
                    animatedVisibilityScope = animatedVisibilityScope
                )
                }
            }

            entry<MetadataEditor>(
                clazzContentKey = { key -> "MetadataEditor_${key.filePath}" },
                metadata = pageTransitionMetadata(PageTransitionType.FastSpatial)
            ) { key ->
                val animatedVisibilityScope = LocalNavAnimatedContentScope.current
                val sourceSlot = remember(key.coverShapeFrom) {
                    CoverShapeSlot.fromNameOrNull(key.coverShapeFrom) ?: CoverShapeSlot.SONG_LIST
                }
                ProvideCoverOverlayClip(
                    mySlot = CoverShapeSlot.METADATA_EDITOR,
                    otherSlot = sourceSlot,
                    transition = animatedVisibilityScope.transition,
                ) {
                MetadataEditorEntry(
                    key = key,
                    topLevelBackStack = topLevelBackStack,
                    sharedTransitionScope = sharedTransitionScope,
                    animatedVisibilityScope = animatedVisibilityScope,
                    coverShapeFrom = sourceSlot,
                )
                }
            }

            entry<ReplayGainScanner>(
                clazzContentKey = { key -> "ReplayGainScanner_${key.filePaths.hashCode()}" },
                metadata = pageTransitionMetadata(PageTransitionType.DefaultSpatial)
            ) { key ->
                ReplayGainScannerEntry(key, topLevelBackStack, coverUriProvider)
            }

            entry<OnlineMetadata>(
                clazzContentKey = { key -> "OnlineMetadata_${key.filePath}" },
                metadata = { key -> supportingPaneExtraMetadata(key.filePath, paneBoundsSpec) }
            ) { key ->
                OnlineMetadataEntry(key, topLevelBackStack)
            }

            entry<OnlineLyricsSearch>(
                clazzContentKey = { key -> "OnlineLyricsSearch_${key.filePath}" },
                metadata = { key -> supportingPaneExtraMetadata(key.filePath, paneBoundsSpec) }
            ) { key ->
                OnlineLyricsSearchEntry(key, topLevelBackStack)
            }

            entry<OnlineCoverSearch>(
                clazzContentKey = { key -> "OnlineCoverSearch_${key.filePath}" },
                metadata = { key -> supportingPaneExtraMetadata(key.filePath, paneBoundsSpec) }
            ) { key ->
                OnlineCoverSearchEntry(key, topLevelBackStack)
            }

            entry<LyricsSelector>(
                clazzContentKey = { key -> "LyricsSelector_${key.filePath}" },
                metadata = pageTransitionMetadata(PageTransitionType.DefaultSpatial)
            ) { key ->
                LyricsSelectorEntry(key, topLevelBackStack)
            }

            entry<LyricsPoster>(
                clazzContentKey = { key -> "LyricsPoster_${key.filePath}" },
                metadata = pageTransitionMetadata(PageTransitionType.DefaultSpatial)
            ) { key ->
                LyricsPosterEntry(key, topLevelBackStack)
            }

            entry<AlbumDetail>(
                clazzContentKey = { key -> "AlbumDetail_${key.albumName}_${key.albumArtist}" },
                metadata = pageTransitionMetadata(PageTransitionType.SlowSpatial)
            ) { key ->
                val animatedVisibilityScope = LocalNavAnimatedContentScope.current
                AlbumDetailEntry(
                    key = key,
                    topLevelBackStack = topLevelBackStack,
                    coverUriProvider = coverUriProvider,
                    sharedTransitionScope = sharedTransitionScope,
                    animatedVisibilityScope = animatedVisibilityScope
                )
            }

            entry<ArtistDetail>(
                clazzContentKey = { key -> "ArtistDetail_${key.artistName}" },
                metadata = pageTransitionMetadata(PageTransitionType.SlowSpatial)
            ) { key ->
                val animatedVisibilityScope = LocalNavAnimatedContentScope.current
                ArtistDetailEntry(
                    key = key,
                    topLevelBackStack = topLevelBackStack,
                    coverUriProvider = coverUriProvider,
                    sharedTransitionScope = sharedTransitionScope,
                    animatedVisibilityScope = animatedVisibilityScope
                )
            }

            entry<ScanDirectorySettings>(
                metadata = pageTransitionMetadata(PageTransitionType.DefaultSpatial)
            ) {
                com.voxly.presentation.screens.ScanDirectorySettingsScreen(
                    onNavigateBack = { topLevelBackStack.removeLast() }
                )
            }

            entry<SourceSettings>(
                metadata = pageTransitionMetadata(PageTransitionType.DefaultSpatial)
            ) {
                SourceSettingsScreen(
                    onNavigateBack = { topLevelBackStack.removeLast() }
                )
            }

            entry<CoverShapeSettingsPage>(
                metadata = pageTransitionMetadata(PageTransitionType.DefaultSpatial)
            ) {
                CoverShapeSettingsScreen(
                    onNavigateBack = { topLevelBackStack.removeLast() }
                )
            }

            entry<PersonalizationPage>(
                metadata = pageTransitionMetadata(PageTransitionType.DefaultSpatial)
            ) {
                PersonalizationScreen(
                    onNavigateBack = { topLevelBackStack.removeLast() },
                    onNavigateToCoverShapeSettings = { topLevelBackStack.add(CoverShapeSettingsPage) }
                )
            }

            entry<LogViewer>(
                metadata = pageTransitionMetadata(PageTransitionType.DefaultSpatial)
            ) {
                LogViewerScreen(
                    onBack = { topLevelBackStack.removeLast() }
                )
            }
        },
        sharedTransitionScope = sharedTransitionScope,
        sceneStrategies = listOf(
            // Overlay strategies must precede non-overlay ones (official BottomSheet recipe).
            BottomSheetSceneStrategy(),
            rememberSupportingPaneSceneStrategy<NavKey>()
        )
    )
}

@Composable
private fun SettingsEntry(topLevelBackStack: TopLevelBackStack<NavKey>) {
    SettingsScreen(
        onNavigateBack = { topLevelBackStack.removeLast() },
        onNavigateToPersonalization = { topLevelBackStack.add(PersonalizationPage) },
        onNavigateToSourceSettings = { topLevelBackStack.add(SourceSettings) },
        onNavigateToLogViewer = { topLevelBackStack.add(LogViewer) },
        onNavigateToScanDirectorySettings = { topLevelBackStack.add(ScanDirectorySettings) }
    )
}

@Composable
private fun MetadataEditorEntry(
    key: MetadataEditor,
    topLevelBackStack: TopLevelBackStack<NavKey>,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
    coverShapeFrom: CoverShapeSlot = CoverShapeSlot.SONG_LIST,
) {
    val viewModel = hiltViewModel<MetadataEditorViewModel, MetadataEditorViewModel.Factory>(
        key = "editor:${key.filePath}",
        creationCallback = { factory -> factory.create(key) }
    )
    MetadataEditorScreen(
        filePath = key.filePath,
        viewModel = viewModel,
        coverTag = key.coverTag.takeIf { it.isNotEmpty() },
        sharedElementKey = key.coverTag.takeIf { it.isNotEmpty() },
        coverUri = key.coverUri.takeIf { it.isNotEmpty() },
        coverShapeFrom = coverShapeFrom,
        onNavigateBack = { topLevelBackStack.removeLast() },
        onNavigateToOnlineMetadata = {
            topLevelBackStack.add(OnlineMetadata(key.filePath))
        },
        onNavigateToOnlineLyricsSearch = {
            topLevelBackStack.add(OnlineLyricsSearch(key.filePath))
        },
        onNavigateToOnlineCoverSearch = {
            topLevelBackStack.add(OnlineCoverSearch(key.filePath))
        },
        onNavigateToLyricsSelector = { _, title, artist, album, _ ->
            topLevelBackStack.add(
                LyricsSelector(
                    filePath = key.filePath,
                    title = title,
                    artist = artist,
                    album = album
                )
            )
        },
        sharedTransitionScope = sharedTransitionScope,
        animatedVisibilityScope = animatedVisibilityScope
    )
}

@Composable
private fun ReplayGainScannerEntry(
    key: ReplayGainScanner,
    topLevelBackStack: TopLevelBackStack<NavKey>,
    coverUriProvider: CoverUriProvider,
) {
    val viewModel = hiltViewModel<ReplayGainViewModel, ReplayGainViewModel.Factory>(
        creationCallback = { factory -> factory.create(key) }
    )
    ReplayGainScannerScreen(
        filePaths = key.filePaths,
        onNavigateBack = { topLevelBackStack.removeLast() },
        onNavigateToMetadata = { filePath, coverTag ->
            topLevelBackStack.replaceLast(
                MetadataEditor(
                    filePath,
                    coverTag ?: "",
                    coverUri = coverUriProvider.peekCoverUri(albumId = null, filePath = filePath)
                        ?.toString() ?: ""
                )
            )
        }
    )
}

@Composable
private fun OnlineMetadataEntry(key: OnlineMetadata, topLevelBackStack: TopLevelBackStack<NavKey>) {
    val viewModel = hiltViewModel<OnlineMetadataViewModel, OnlineMetadataViewModel.Factory>(
        key = "online-metadata:${key.filePath}",
        creationCallback = { factory -> factory.create(key) }
    )
    OnlineMetadataScreen(
        filePath = key.filePath,
        viewModel = viewModel,
        onNavigateBack = { topLevelBackStack.removeLast() },
        onApplyMetadata = { metadata ->
            Timber.d("MP3TagNavHost: onApplyMetadata called, title=${metadata.title}")
            topLevelBackStack.removeLast()
            Timber.d("MP3TagNavHost: backStack popped")
        }
    )
}

@Composable
private fun OnlineLyricsSearchEntry(
    key: OnlineLyricsSearch,
    topLevelBackStack: TopLevelBackStack<NavKey>
) {
    val viewModel = hiltViewModel<OnlineLyricsSearchViewModel, OnlineLyricsSearchViewModel.Factory>(
        key = "online-lyrics:${key.filePath}",
        creationCallback = { factory -> factory.create(key) }
    )
    OnlineLyricsSearchScreen(
        filePath = key.filePath,
        viewModel = viewModel,
        onNavigateBack = { topLevelBackStack.removeLast() },
        onLyricsSelected = { topLevelBackStack.removeLast() }
    )
}

@Composable
private fun OnlineCoverSearchEntry(
    key: OnlineCoverSearch,
    topLevelBackStack: TopLevelBackStack<NavKey>
) {
    val viewModel = hiltViewModel<OnlineCoverSearchViewModel, OnlineCoverSearchViewModel.Factory>(
        creationCallback = { factory -> factory.create(key) }
    )
    OnlineCoverSearchScreen(
        filePath = key.filePath,
        viewModel = viewModel,
        onNavigateBack = { topLevelBackStack.removeLast() },
        onCoverSelected = { topLevelBackStack.removeLast() }
    )
}

@Composable
private fun LyricsSelectorEntry(key: LyricsSelector, topLevelBackStack: TopLevelBackStack<NavKey>) {
    val viewModel = hiltViewModel<LyricsSelectorViewModel, LyricsSelectorViewModel.Factory>(
        key = "lyrics-selector:${key.filePath}",
        creationCallback = { factory -> factory.create(key) }
    )
    LyricsSelectorScreen(
        title = key.title,
        artist = key.artist,
        album = key.album,
        onNavigateBack = { topLevelBackStack.removeLast() },
        onDismiss = { topLevelBackStack.removeLast() },
        onNavigateToLyricsPoster = { lyricsText, selectedIndices ->
            topLevelBackStack.add(
                LyricsPoster(
                    filePath = key.filePath,
                    title = key.title,
                    artist = key.artist,
                    album = key.album,
                    lyricsText = lyricsText,
                    selectedLyricsIndices = selectedIndices
                )
            )
        },
        viewModel = viewModel
    )
}

@Composable
private fun LyricsPosterEntry(key: LyricsPoster, topLevelBackStack: TopLevelBackStack<NavKey>) {
    val viewModel = hiltViewModel<LyricsPosterViewModel, LyricsPosterViewModel.Factory>(
        key = "lyrics-poster:${key.filePath}",
        creationCallback = { factory -> factory.create(key) }
    )
    LyricsPosterScreen(
        filePath = key.filePath,
        title = key.title,
        artist = key.artist,
        album = key.album,
        lyricsText = key.lyricsText,
        selectedLyricsIndices = key.selectedLyricsIndices,
        onNavigateBack = { topLevelBackStack.removeLast() },
        // 返回上一屏（LyricsSelector）重新选择歌词行
        onEditLyrics = { topLevelBackStack.removeLast() },
        viewModel = viewModel
    )
}

@Composable
private fun AlbumDetailEntry(
    key: AlbumDetail,
    topLevelBackStack: TopLevelBackStack<NavKey>,
    coverUriProvider: CoverUriProvider,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null
) {
    Timber.d("AlbumDetailEntry: loading $key")
    val viewModel = hiltViewModel<AlbumDetailViewModel, AlbumDetailViewModel.Factory>(
        key = "${key.albumName}_${key.albumArtist}",
        creationCallback = { factory -> factory.create(key) }
    )
    val albumOnNavigateBack = remember(topLevelBackStack) { { topLevelBackStack.removeLast(); Unit } }
    val albumOnNavigateToMetadata: (String, String?) -> Unit = remember(
        topLevelBackStack, coverUriProvider
    ) {
        { filePath: String, coverTag: String? ->
            topLevelBackStack.add(
                MetadataEditor(
                    filePath,
                    coverTag ?: "",
                    coverUri = coverUriProvider.peekCoverUri(albumId = null, filePath = filePath)
                        ?.toString() ?: ""
                )
            )
        }
    }
    ProvideCoverOverlayClip(
        mySlot = CoverShapeSlot.ALBUM_DETAIL,
        otherSlot = CoverShapeSlot.ALBUM_LIST,
        transition = animatedVisibilityScope?.transition,
    ) {
        AlbumDetailScreen(
            albumName = key.albumName,
            albumArtist = key.albumArtist.takeIf { it.isNotEmpty() },
            onNavigateBack = albumOnNavigateBack,
            onNavigateToMetadata = albumOnNavigateToMetadata,
            viewModel = viewModel,
            initialCoverPath = key.initialCoverPath.takeIf { it.isNotEmpty() },
            initialCoverAlbumId = key.initialCoverAlbumId.takeIf { it > 0 },
            sharedTransitionScope = sharedTransitionScope,
            animatedVisibilityScope = animatedVisibilityScope
        )
    }
}

@Composable
private fun ArtistDetailEntry(
    key: ArtistDetail,
    topLevelBackStack: TopLevelBackStack<NavKey>,
    coverUriProvider: CoverUriProvider,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null
) {
    val viewModel = hiltViewModel<ArtistDetailViewModel, ArtistDetailViewModel.Factory>(
        key = key.artistName,
        creationCallback = { factory -> factory.create(key) }
    )
    val artistOnNavigateBack = remember(topLevelBackStack) { { topLevelBackStack.removeLast(); Unit } }
    val artistOnNavigateToMetadata: (String, String?) -> Unit = remember(
        topLevelBackStack, coverUriProvider
    ) {
        { filePath: String, coverTag: String? ->
            topLevelBackStack.add(
                MetadataEditor(
                    filePath,
                    coverTag ?: "",
                    coverUri = coverUriProvider.peekCoverUri(albumId = null, filePath = filePath)
                        ?.toString() ?: "",
                    coverShapeFrom = CoverShapeSlot.ARTIST_DETAIL.name
                )
            )
        }
    }
    val artistOnNavigateToAlbumDetail = remember(topLevelBackStack) { { albumName: String, albumArtist: String? ->
        topLevelBackStack.add(AlbumDetail(albumName, albumArtist ?: ""))
    } }
    // 本页有两套共享元素：头像 ↔ 艺术家列表头像；歌曲行 ↔ 元数据编辑页封面。
    // 各自预先创建一份 overlay clip，页面内对应元素复用。
    ProvideCoverOverlayClip(
        mySlot = CoverShapeSlot.ARTIST_DETAIL,
        otherSlot = CoverShapeSlot.ARTIST_LIST,
        transition = animatedVisibilityScope?.transition,
    ) {
        ProvideCoverOverlayClip(
            mySlot = CoverShapeSlot.ARTIST_DETAIL,
            otherSlot = CoverShapeSlot.METADATA_EDITOR,
            transition = animatedVisibilityScope?.transition,
        ) {
            ArtistDetailScreen(
                artistName = key.artistName,
                onNavigateBack = artistOnNavigateBack,
                onNavigateToMetadata = artistOnNavigateToMetadata,
                onNavigateToAlbumDetail = artistOnNavigateToAlbumDetail,
                viewModel = viewModel,
                sharedTransitionScope = sharedTransitionScope,
                animatedVisibilityScope = animatedVisibilityScope
            )
        }
    }
}

/**
 * Marks a NavEntry as the "extra pane" of a [SupportingPaneSceneStrategy] scene, paired with
 * the previous [MetadataEditor] entry on the back stack. Same `sceneKey` ⇒ same scene group;
 * we use the audio file path because only one Online* search is open per file at a time.
 */
// Settings is a pushed page (pushed via onNavigateToSettings), not a tab — its own TopAppBar
// back arrow handles navigation back, so it gets full-screen space like the detail screens.
private fun isMainScreenKey(key: Any?): Boolean =
    key != Settings && key in BottomNavItem.entries.map { it.key }

// Uses SupportingPaneSceneStrategy.extraPane — NOT ListDetailSceneStrategy.extraPane, which
// writes a different metadata key the supporting-pane strategy never reads (so the Online*
// entries silently never grouped into a pane scene). The pane bounds spec is the app-level
// page spatial spring, shared with route transitions and cover bounds.
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
private fun supportingPaneExtraMetadata(
    sceneKey: Any,
    paneBoundsSpec: FiniteAnimationSpec<IntRect>,
): Map<String, Any> =
    SupportingPaneSceneStrategy.extraPane(sceneKey) +
        SupportingPaneSceneStrategy.paneAnimation(boundsAnimationSpec = paneBoundsSpec)
