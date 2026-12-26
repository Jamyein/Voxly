package com.voxly.presentation.screens.metadata

import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.SharedTransitionScope.SharedContentState
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.derivedStateOf
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.FloatingToolbarExitDirection
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.voxly.R
import com.voxly.core.util.MEDIA_STORE_ALBUM_ART_URI
import com.voxly.data.local.cover.CoverPaletteVariants
import com.voxly.data.local.saf.SafGrantType
import com.voxly.domain.model.CoverShapeSlot
import com.voxly.presentation.icons.AppIcon
import com.voxly.presentation.icons.appIconPainter
import com.voxly.presentation.components.CoverTransitionBridge
import com.voxly.presentation.components.createAlbumArtSharedElementKey
import com.voxly.presentation.theme.LocalCoverShapes
import com.voxly.presentation.ui.bitmapToJpegBytes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber

import com.voxly.presentation.viewmodel.MetadataEditorUiState
import com.voxly.presentation.viewmodel.MetadataEditorViewModel
import com.voxly.presentation.viewmodel.MetadataField
import com.voxly.presentation.viewmodel.ConvertibleField
import com.voxly.presentation.viewmodel.EditHistoryViewModel
import com.voxly.domain.repository.RecentEdit
import com.voxly.presentation.viewmodel.ReplayGainScanError

/**
 * Palette used by this editor visit.
 *
 * - Warm path (list prewarm / persisted cache / synchronous VM seed): the palette is already
 *   present at first composition, so the page (and the shared-element transition into it) carries
 *   the album's dynamic colors from frame one. Later cover edits update it live.
 * - Cold miss: the page keeps the app's base theme for this whole visit instead of showing
 *   wallpaper colors first and then snapping to album colors after the page has loaded
 *   (割裂). The palette still resolves and is cached in the background, so the next visit opens
 *   with the album colors already in place. Once the user edits the cover explicitly
 *   ([coverTouchedByUser]), the newly computed palette applies immediately.
 */
@Composable
private fun rememberEditorCoverPalette(
    palette: CoverPaletteVariants?,
    coverTouchedByUser: Boolean,
): CoverPaletteVariants? {
    val entryPalette = remember { palette }
    return if (entryPalette != null || coverTouchedByUser) palette else null
}

/**
 * Metadata editor screen for viewing and editing audio file metadata.
 */
@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalSharedTransitionApi::class,
    kotlinx.coroutines.FlowPreview::class
)
@Composable
fun MetadataEditorScreen(
    filePath: String,
    viewModel: MetadataEditorViewModel,
    onNavigateBack: () -> Unit,
    onNavigateToOnlineMetadata: () -> Unit,
    onNavigateToOnlineLyricsSearch: () -> Unit,
    onNavigateToOnlineCoverSearch: () -> Unit,
    onNavigateToLyricsSelector: (lyricsText: String, title: String, artist: String, album: String, albumArtBytes: ByteArray?) -> Unit,
    coverTag: String? = null,
    sharedElementKey: String? = null,
    coverUri: String? = null,
    /** 共享封面飞入的来源页面槽位（歌曲列表 / 艺术家详情歌曲行）；null = 无共享元素来源 */
    coverShapeFrom: CoverShapeSlot? = null,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val editedMetadata by viewModel.editedMetadata.collectAsStateWithLifecycle()
    val editState by viewModel.editState.collectAsStateWithLifecycle()
    val hasUnsavedChanges = editState.hasUnsavedChanges
    val saveResult by viewModel.saveResult.collectAsStateWithLifecycle(initialValue = "")
    val modifiedFields = editState.modifiedFields

    var showDiscardDialog by remember { mutableStateOf(false) }
    var showAlbumArtOptions by remember { mutableStateOf(false) }
    var showAlbumArtPreview by remember { mutableStateOf(false) }
    var showConversionDialog by remember { mutableStateOf(false) }
    var showMoreOptionsSheet by remember { mutableStateOf(false) }
    val moreOptionsSheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)
    )
    var showReauthorizeDialog by remember { mutableStateOf(false) }
    var conversionType by remember { mutableStateOf(ConversionType.TO_SIMPLIFIED) }
    var exitAfterSave by remember { mutableStateOf(false) }

    var showEditHistorySheet by remember { mutableStateOf(false) }
    val editHistorySheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)
    )
    val editHistoryViewModel: EditHistoryViewModel = hiltViewModel()
    val allRecentEdits by editHistoryViewModel.recentEdits.collectAsStateWithLifecycle()
    val currentFileEdits = remember(allRecentEdits, filePath) {
        allRecentEdits.filter { it.filePath == filePath }
    }

    val coverFetchMessage by viewModel.coverFetchMessage.collectAsStateWithLifecycle(initialValue = null)
    val coverArtTouchedByUser by viewModel.coverArtTouchedByUser.collectAsStateWithLifecycle()
    val isLyricsTimestampFormatted by viewModel.isLyricsTimestampFormatted.collectAsStateWithLifecycle()
    val metadataEditorDynamicAlbumColor by viewModel.metadataEditorDynamicAlbumColor.collectAsStateWithLifecycle()

    LaunchedEffect(coverFetchMessage) {
        coverFetchMessage?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(Unit) {
        Timber.d("MetadataEditorScreen: checking pending online metadata for filePath=$filePath")
        viewModel.tryApplyPendingOnlineMetadata()
    }

    var pendingMediaStoreIntentSender by remember { mutableStateOf<android.content.IntentSender?>(null) }

    val mediaStorePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        pendingMediaStoreIntentSender = null
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            viewModel.retrySaveAfterMediaStorePermission()
        }
    }

    LaunchedEffect(saveResult) {
        if (saveResult.isNotBlank()) {
            if (saveResult == "Save successful") {
                if (exitAfterSave) {
                    exitAfterSave = false
                    onNavigateBack()
                }
            }
            exitAfterSave = false
        }
    }

    val handleNavigateBack = {
        focusManager.clearFocus()
        if (hasUnsavedChanges) {
            showDiscardDialog = true
        } else {
            onNavigateBack()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            focusManager.clearFocus()
        }
    }

    val discardDialogState = remember { SeekableTransitionState(initialState = false) }

    PredictiveBackHandler(enabled = hasUnsavedChanges) { progress ->
        try {
            progress.collect { backEvent ->
                discardDialogState.seekTo(fraction = backEvent.progress)
            }
            discardDialogState.animateTo(targetState = true)
            showDiscardDialog = true
        } catch (e: CancellationException) {
            discardDialogState.snapTo(targetState = false)
        }
    }

    // 无未保存改动时的返回手势由本页接管，不让 NavDisplay 在手势一开始就进入预测性返回
    // 预览：首次预览会以 deferred 共享过渡首次组合返回目标（歌曲列表），在封面位置闪出一帧
    // 未套上 morph 裁剪的占位层（即使随后取消手势也会出现；取消后再次手势因状态已建立而不再
    // 复现）。拖动过程不做页内预览；手势完成走正常 pop 共享过渡，取消则原地不动。
    PredictiveBackHandler(enabled = !hasUnsavedChanges) { progress ->
        try {
            progress.collect { /* no preview during drag; animate on commit */ }
            onNavigateBack()
        } catch (e: CancellationException) {
            // Cancelled: stay on the editor.
        }
    }

    val launcherState = MetadataEditorLaunchers(
        onImageResult = { bytes -> viewModel.updateAlbumArt(bytes) },
        onTakePhotoResult = { bytes -> viewModel.updateAlbumArt(bytes) },
    )

    val reauthorizeFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let { viewModel.reauthorizeAndRetrySave(it, SafGrantType.DOCUMENT) }
    }

    val reauthorizeDirectoryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        uri?.let { viewModel.reauthorizeAndRetrySave(it, SafGrantType.TREE) }
    }

    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val floatingToolbarScrollBehavior = FloatingToolbarDefaults.exitAlwaysScrollBehavior(
        exitDirection = FloatingToolbarExitDirection.Bottom
    )
    val lyricsScrolling = remember { mutableStateOf(false) }
    // 悬浮工具栏按 consumed.y 显隐；歌词内部滚动的 consumed 会传到 Scaffold，这里按来源标记拦掉
    val toolbarScrollConnection = remember(floatingToolbarScrollBehavior) {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                val fromLyrics = lyricsScrolling.value
                lyricsScrolling.value = false
                return if (fromLyrics) Offset.Zero else
                    floatingToolbarScrollBehavior.onPostScroll(consumed, available, source)
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                val fromLyrics = lyricsScrolling.value
                lyricsScrolling.value = false
                return if (fromLyrics) available else
                    floatingToolbarScrollBehavior.onPostFling(consumed, available)
            }
        }
    }

    val currentSuccessState = uiState as? MetadataEditorUiState.Success
    val isDarkTheme = isSystemInDarkTheme()
    // Palette comes from the ViewModel (shared cache + list prewarm + disk cache), never from a
    // composable-side async resolve. Warm entries are available at first composition so the page
    // opens with the album colors already applied; a cold-miss entry never swaps the theme after
    // load (see rememberEditorCoverPalette).
    val coverPalette by viewModel.coverPalette.collectAsStateWithLifecycle()
    val activePalette = rememberEditorCoverPalette(coverPalette, coverArtTouchedByUser)
    val dynamicPalette = if (metadataEditorDynamicAlbumColor) {
        activePalette?.forDarkTheme(isDarkTheme)
    } else {
        null
    }

    MetadataEditorDynamicTheme(dynamicPalette = dynamicPalette) {
        val backgroundColor = MaterialTheme.colorScheme.background
        val onBackgroundColor = MaterialTheme.colorScheme.onBackground
        // 封面风格由个性化设置决定：沉浸式时封面通栏贴顶，内容延伸到状态栏/顶栏后面
        val immersiveCover = LocalCoverShapes.current.isImmersive(CoverShapeSlot.METADATA_EDITOR)

        CompositionLocalProvider(LocalLyricsScrolling provides lyricsScrolling) {
        Scaffold(
            modifier = Modifier
                .nestedScroll(scrollBehavior.nestedScrollConnection)
                .nestedScroll(toolbarScrollConnection)
                .background(backgroundColor),
            topBar = {
                MetadataEditorTopAppBar(
                    onBack = handleNavigateBack,
                    onMoreOptions = { showMoreOptionsSheet = true },
                    scrollBehavior = scrollBehavior,
                    immersive = immersiveCover
                )
            }
        ) { innerPadding ->
            Surface(
                modifier = Modifier
                    .fillMaxSize()
                    .then(
                        if (immersiveCover) Modifier
                        else Modifier.padding(top = innerPadding.calculateTopPadding())
                    ),
                tonalElevation = 0.dp
            ) {
                MetadataEditorScaffoldContent(
                uiState = uiState,
                filePath = filePath,
                editedMetadata = editedMetadata,
                audioFile = (uiState as? MetadataEditorUiState.Success)?.audioFile,
                albumArt = editedMetadata?.albumArt,
                coverAlbumId = (uiState as? MetadataEditorUiState.Success)?.audioFile?.coverAlbumId,
                coverUri = coverUri,
                coverArtTouchedByUser = coverArtTouchedByUser,
                bottomPadding = WindowInsets.navigationBars.exclude(WindowInsets.ime).asPaddingValues().calculateBottomPadding() + 80.dp,
                modifiedFields = modifiedFields,
                coverTag = coverTag,
                coverShapeFrom = coverShapeFrom,
                hasUnsavedChanges = hasUnsavedChanges,
                viewModel = viewModel,
                onTitleChange = { viewModel.updateDebouncedTextField(MetadataField.TITLE, it) },
                onArtistChange = { viewModel.updateDebouncedTextField(MetadataField.ARTIST, it) },
                onAlbumChange = { viewModel.updateDebouncedTextField(MetadataField.ALBUM, it) },
                onAlbumArtistChange = { viewModel.updateDebouncedTextField(MetadataField.ALBUM_ARTIST, it) },
                onYearChange = { viewModel.updateDebouncedTextField(MetadataField.YEAR, it) },
                onGenreChange = { viewModel.updateDebouncedTextField(MetadataField.GENRE, it) },
                onComposerChange = { viewModel.updateDebouncedTextField(MetadataField.COMPOSER, it) },
                onLyricistChange = { viewModel.updateDebouncedTextField(MetadataField.LYRICIST, it) },
                onCommentChange = { viewModel.updateDebouncedTextField(MetadataField.COMMENT, it) },
                onLyricsChange = { viewModel.updateDebouncedTextField(MetadataField.LYRICS, it) },
                onTrackNumberChange = { track, total ->
                    viewModel.updateTrackNumber(track.toIntOrNull(), total.toIntOrNull())
                },
                onDiscNumberChange = { disc, total ->
                    viewModel.updateDiscNumber(disc.toIntOrNull(), total.toIntOrNull())
                },
                onPickAlbumArt = { showAlbumArtOptions = true },
                onZoomAlbumArt = { showAlbumArtPreview = true },
                onRotateAlbumArt = { viewModel.rotateAlbumArt(90f) },
                onRemoveAlbumArt = { viewModel.updateAlbumArt(null) },
                onScanReplayGain = { viewModel.scanReplayGain() },
                onClearReplayGain = { viewModel.clearReplayGainInfo() },
                onNavigateToOnlineMetadata = onNavigateToOnlineMetadata,
                onNavigateToOnlineLyricsSearch = onNavigateToOnlineLyricsSearch,
                onNavigateToLyricsSelector = onNavigateToLyricsSelector,
                onSave = { viewModel.saveMetadata() },
                onSyncDebouncedFields = {
                    val metadata = (uiState as? MetadataEditorUiState.Success)?.editedMetadata ?: return@MetadataEditorScaffoldContent
                    viewModel.updateDebouncedTextField(MetadataField.TITLE, metadata.title)
                    viewModel.updateDebouncedTextField(MetadataField.ARTIST, metadata.artist)
                    viewModel.updateDebouncedTextField(MetadataField.ALBUM, metadata.album)
                    viewModel.updateDebouncedTextField(MetadataField.ALBUM_ARTIST, metadata.albumArtist)
                    viewModel.updateDebouncedTextField(MetadataField.YEAR, metadata.year)
                    viewModel.updateDebouncedTextField(MetadataField.GENRE, metadata.genre)
                    viewModel.updateDebouncedTextField(MetadataField.COMPOSER, metadata.composer)
                    viewModel.updateDebouncedTextField(MetadataField.LYRICIST, metadata.lyricist)
                    viewModel.updateDebouncedTextField(MetadataField.COMMENT, metadata.comment)
                    viewModel.updateDebouncedTextField(MetadataField.LYRICS, metadata.lyrics)
                },
                floatingToolbarScrollBehavior = floatingToolbarScrollBehavior,
                sharedTransitionScope = sharedTransitionScope,
                animatedVisibilityScope = animatedVisibilityScope
            )
        }
    }
        }
    }

    MetadataEditorDialogsAndSheets(
        showEditHistorySheet = showEditHistorySheet,
        onShowEditHistorySheetChange = { showEditHistorySheet = it },
        editHistorySheetState = editHistorySheetState,
        currentFileEdits = currentFileEdits,
        showMoreOptionsSheet = showMoreOptionsSheet,
        onShowMoreOptionsSheetChange = { showMoreOptionsSheet = it },
        moreOptionsSheetState = moreOptionsSheetState,
        isLyricsTimestampFormatted = isLyricsTimestampFormatted,
        hasLyrics = editedMetadata?.lyrics?.isNotBlank() == true,
    showDiscardDialog = showDiscardDialog,
    onShowDiscardDialogChange = { showDiscardDialog = it },
    onSaveFromDiscardDialog = {
        viewModel.saveMetadata()
    },
    onDiscardChanges = {
        viewModel.discardChanges()
        onNavigateBack()
    },
        showReauthorizeDialog = showReauthorizeDialog,
        onShowReauthorizeDialogChange = { showReauthorizeDialog = it },
        onReauthorizeDirectory = { reauthorizeDirectoryLauncher.launch(null) },
        onReauthorizeFile = { reauthorizeFileLauncher.launch(arrayOf("audio/*", "*/*")) },
        showAlbumArtOptions = showAlbumArtOptions,
        onShowAlbumArtOptionsChange = { showAlbumArtOptions = it },
        hasAlbumArt = editedMetadata?.albumArt != null,
        onPickFromGallery = { launcherState.galleryPickerLauncher.launch("image/*") },
        onTakePhoto = { launcherState.cameraLauncher.launch(null) },
        onFetchOnlineCover = onNavigateToOnlineCoverSearch,
        onViewArt = { showAlbumArtPreview = true },
        onRotateArt = { viewModel.rotateAlbumArt(90f) },
        onRemoveArt = { viewModel.updateAlbumArt(null) },
        showAlbumArtPreview = showAlbumArtPreview,
        onShowAlbumArtPreviewChange = { showAlbumArtPreview = it },
        previewAlbumArt = editedMetadata?.albumArt,
        audioFilePath = (uiState as? MetadataEditorUiState.Success)?.audioFile?.path,
        showConversionDialog = showConversionDialog,
        onShowConversionDialogChange = { showConversionDialog = it },
        conversionType = conversionType,
        onConversionTypeChange = { conversionType = it },
        onConvert = { selectedFields ->
            if (conversionType == ConversionType.TO_SIMPLIFIED) {
                viewModel.convertToSimplified(selectedFields)
            } else {
                viewModel.convertToTraditional(selectedFields)
            }
        },
        onToggleLyricsTimestampFormat = { viewModel.toggleLyricsTimestampFormat() }
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalSharedTransitionApi::class)
@Composable
private fun MetadataEditorScaffoldContent(
    uiState: MetadataEditorUiState,
    filePath: String,
    editedMetadata: com.voxly.domain.model.AudioMetadata?,
    audioFile: com.voxly.domain.model.AudioFile?,
    albumArt: ByteArray?,
    coverAlbumId: Long?,
    coverUri: String? = null,
    coverArtTouchedByUser: Boolean = false,
    bottomPadding: androidx.compose.ui.unit.Dp,
    modifiedFields: Set<MetadataField>,
    coverTag: String?,
    coverShapeFrom: CoverShapeSlot?,
    hasUnsavedChanges: Boolean,
    viewModel: MetadataEditorViewModel,
    onTitleChange: (String) -> Unit,
    onArtistChange: (String) -> Unit,
    onAlbumChange: (String) -> Unit,
    onAlbumArtistChange: (String) -> Unit,
    onYearChange: (String) -> Unit,
    onGenreChange: (String) -> Unit,
    onComposerChange: (String) -> Unit,
    onLyricistChange: (String) -> Unit,
    onCommentChange: (String) -> Unit,
    onLyricsChange: (String) -> Unit,
    onTrackNumberChange: (String, String) -> Unit,
    onDiscNumberChange: (String, String) -> Unit,
    onPickAlbumArt: () -> Unit,
    onZoomAlbumArt: () -> Unit,
    onRotateAlbumArt: () -> Unit,
    onRemoveAlbumArt: () -> Unit,
    onScanReplayGain: () -> Unit,
    onClearReplayGain: () -> Unit,
    onNavigateToOnlineMetadata: () -> Unit,
    onNavigateToOnlineLyricsSearch: () -> Unit,
    onNavigateToLyricsSelector: (String, String, String, String, ByteArray?) -> Unit,
    onSave: () -> Unit,
    onSyncDebouncedFields: () -> Unit,
    floatingToolbarScrollBehavior: androidx.compose.material3.FloatingToolbarScrollBehavior,
    modifier: Modifier = Modifier,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null
) {
    var showLoadingIndicator by remember { mutableStateOf(false) }
    val scrollState = rememberScrollState()
    val displayedPainterState = remember(filePath) {
        mutableStateOf(CoverTransitionBridge.takeSource(filePath))
    }

    DisposableEffect(filePath) {
        onDispose { CoverTransitionBridge.clear(filePath) }
    }

    val coverKey = coverTag ?: createAlbumArtSharedElementKey(filePath)
    val sharedContentState = if (sharedTransitionScope != null && animatedVisibilityScope != null) {
        with(sharedTransitionScope) { rememberSharedContentState(key = coverKey) }
    } else {
        null
    }
    // 显示源与编辑载荷分离：未改封面前保持列表/过渡所用的稳定 URI，避免内嵌字节到达时
    // URI→ByteArray 触发第二次解码与闪烁。字节仍加载用于保存，仅在用户改封面后作为显示源。
    val coverFallbackUri = remember(coverUri, coverAlbumId, coverArtTouchedByUser) {
        if (coverArtTouchedByUser) {
            null
        } else {
            coverUri?.takeIf { it.isNotBlank() }?.let(Uri::parse)
                ?: coverAlbumId?.takeIf { it > 0 }?.let { albumId ->
                    android.content.ContentUris.withAppendedId(MEDIA_STORE_ALBUM_ART_URI, albumId)
                }
        }
    }

    // 用户移除封面：同步关掉桥接占位，避免 albumArtRequest 变 null 的那一帧复用旧 Painter。
    val coverRemoved = coverArtTouchedByUser && albumArt == null
    LaunchedEffect(coverRemoved) {
        if (coverRemoved) {
            displayedPainterState.value = null
        }
    }

    LaunchedEffect(uiState) {
        if (uiState is MetadataEditorUiState.Loading) {
            delay(200L)
            showLoadingIndicator = true
        } else {
            showLoadingIndicator = false
        }
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        when (val state = uiState) {
            is MetadataEditorUiState.Loading, is MetadataEditorUiState.Success -> {
                // Loading 与 Success 共用同一个组合槽位：AlbumArtSection 不随 TagLib 读取完成而
                // 卸载/重建，避免共享元素在过渡中途被取消或重新录制导致闪烁。
                MetadataEditorContent(
                    state = state,
                    filePath = filePath,
                    editedMetadata = editedMetadata ?: (state as? MetadataEditorUiState.Success)?.editedMetadata,
                    albumArt = albumArt,
                    coverFallbackUri = coverFallbackUri,
                    coverRemoved = coverRemoved,
                    showLoadingIndicator = showLoadingIndicator,
                    scrollState = scrollState,
                    displayedPainterState = displayedPainterState,
                    sharedContentState = sharedContentState,
                    bottomPadding = bottomPadding,
                    modifiedFields = modifiedFields,
                    coverTag = coverTag,
                    coverShapeFrom = coverShapeFrom,
                    hasUnsavedChanges = hasUnsavedChanges,
                    viewModel = viewModel,
                    onTitleChange = onTitleChange,
                    onArtistChange = onArtistChange,
                    onAlbumChange = onAlbumChange,
                    onAlbumArtistChange = onAlbumArtistChange,
                    onYearChange = onYearChange,
                    onGenreChange = onGenreChange,
                    onComposerChange = onComposerChange,
                    onLyricistChange = onLyricistChange,
                    onCommentChange = onCommentChange,
                    onLyricsChange = onLyricsChange,
                    onTrackNumberChange = onTrackNumberChange,
                    onDiscNumberChange = onDiscNumberChange,
                    onPickAlbumArt = onPickAlbumArt,
                    onZoomAlbumArt = onZoomAlbumArt,
                    onRotateAlbumArt = onRotateAlbumArt,
                    onRemoveAlbumArt = onRemoveAlbumArt,
                    onScanReplayGain = onScanReplayGain,
                    onClearReplayGain = onClearReplayGain,
                    onNavigateToOnlineMetadata = onNavigateToOnlineMetadata,
                    onNavigateToOnlineLyricsSearch = onNavigateToOnlineLyricsSearch,
                    onNavigateToLyricsSelector = onNavigateToLyricsSelector,
                    onSave = onSave,
                    onSyncDebouncedFields = onSyncDebouncedFields,
                    floatingToolbarScrollBehavior = floatingToolbarScrollBehavior,
                    sharedTransitionScope = sharedTransitionScope,
                    animatedVisibilityScope = animatedVisibilityScope
                )
            }
            is MetadataEditorUiState.Saving -> {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    LoadingIndicator()
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(stringResource(R.string.saving_metadata))
                }
            }
            is MetadataEditorUiState.Error -> {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        painter = appIconPainter(AppIcon.Error),
                        contentDescription = stringResource(R.string.cd_error),
                        tint = MaterialTheme.colorScheme.error
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        state.message,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalSharedTransitionApi::class)
@Composable
private fun MetadataEditorContent(
    state: MetadataEditorUiState,
    filePath: String,
    editedMetadata: com.voxly.domain.model.AudioMetadata?,
    albumArt: ByteArray?,
    coverFallbackUri: Uri?,
    coverRemoved: Boolean,
    showLoadingIndicator: Boolean,
    scrollState: androidx.compose.foundation.ScrollState,
    displayedPainterState: MutableState<Painter?>,
    sharedContentState: SharedContentState?,
    bottomPadding: androidx.compose.ui.unit.Dp,
    modifiedFields: Set<MetadataField>,
    coverTag: String?,
    coverShapeFrom: CoverShapeSlot?,
    hasUnsavedChanges: Boolean,
    viewModel: MetadataEditorViewModel,
    onTitleChange: (String) -> Unit,
    onArtistChange: (String) -> Unit,
    onAlbumChange: (String) -> Unit,
    onAlbumArtistChange: (String) -> Unit,
    onYearChange: (String) -> Unit,
    onGenreChange: (String) -> Unit,
    onComposerChange: (String) -> Unit,
    onLyricistChange: (String) -> Unit,
    onCommentChange: (String) -> Unit,
    onLyricsChange: (String) -> Unit,
    onTrackNumberChange: (String, String) -> Unit,
    onDiscNumberChange: (String, String) -> Unit,
    onPickAlbumArt: () -> Unit,
    onZoomAlbumArt: () -> Unit,
    onRotateAlbumArt: () -> Unit,
    onRemoveAlbumArt: () -> Unit,
    onScanReplayGain: () -> Unit,
    onClearReplayGain: () -> Unit,
    onNavigateToOnlineMetadata: () -> Unit,
    onNavigateToOnlineLyricsSearch: () -> Unit,
    onNavigateToLyricsSelector: (String, String, String, String, ByteArray?) -> Unit,
    onSave: () -> Unit,
    onSyncDebouncedFields: () -> Unit,
    floatingToolbarScrollBehavior: androidx.compose.material3.FloatingToolbarScrollBehavior,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null
) {
    val successState = state as? MetadataEditorUiState.Success
    val shouldEnhanceToolbarShadow by remember {
        derivedStateOf { scrollState.isScrollInProgress || scrollState.value > 0 }
    }
    val overlayClipViewport = remember { mutableStateOf(Rect.Zero) }
    val immersiveCover = LocalCoverShapes.current.isImmersive(CoverShapeSlot.METADATA_EDITOR)
    // 沉浸式内容面板上沿的 root-Y（px），供共享过渡的 overlay 裁剪：过渡全程封面都在面板之下
    val sheetTopY = remember { mutableStateOf(0f) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned { overlayClipViewport.value = it.boundsInRoot() }
    ) {
        val fieldsContent: @Composable () -> Unit = {
            if (successState != null && editedMetadata != null) {
                MetadataFieldsContent(
                    metadata = editedMetadata,
                    audioFile = successState.audioFile,
                    modifiedFields = modifiedFields,
                    onTitleChange = onTitleChange,
                    onArtistChange = onArtistChange,
                    onAlbumChange = onAlbumChange,
                    onAlbumArtistChange = onAlbumArtistChange,
                    onYearChange = onYearChange,
                    onGenreChange = onGenreChange,
                    onComposerChange = onComposerChange,
                    onLyricistChange = onLyricistChange,
                    onCommentChange = onCommentChange,
                    onLyricsChange = onLyricsChange,
                    onTrackNumberChange = onTrackNumberChange,
                    onDiscNumberChange = onDiscNumberChange,
                    replayGainSection = {
                        MetadataReplayGainSection(
                            viewModel = viewModel,
                            onScanReplayGain = onScanReplayGain,
                            onClearReplayGain = onClearReplayGain
                        )
                    }
                )
            } else if (showLoadingIndicator) {
                LoadingIndicator()
            }
        }
        if (immersiveCover) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .imePadding()
                    .verticalScroll(scrollState)
                    .padding(bottom = 16.dp + bottomPadding)
            ) {
                AlbumArtSection(
                    albumArt = editedMetadata?.albumArt ?: albumArt,
                    fallbackUri = coverFallbackUri,
                    onPickAlbumArt = if (successState != null) onPickAlbumArt else ({ }),
                    coverTag = coverTag,
                    onZoomAlbumArt = if (successState != null) onZoomAlbumArt else ({ }),
                    onRotateAlbumArt = if (successState != null) onRotateAlbumArt else ({ }),
                    onRemoveAlbumArt = if (successState != null) onRemoveAlbumArt else ({ }),
                    filePath = filePath,
                    formatLabel = successState?.audioFile?.format?.displayName,
                    displayedPainterState = displayedPainterState,
                    coverRemoved = coverRemoved,
                    // 沉浸式封面贴顶铺到顶栏后面：overlay 不再按旧顶栏位置视口裁剪
                    overlayClipViewport = null,
                    sharedContentState = sharedContentState,
                    sharedTransitionScope = sharedTransitionScope,
                    animatedContentScope = animatedVisibilityScope,
                    coverShapeFrom = coverShapeFrom,
                    sheetCutTopY = sheetTopY,
                    modifier = Modifier.fillMaxWidth(),
                )
                // 沉浸式：内容面板顶部 28dp 圆角，向上叠压封面底部 28dp，形成明确的分层边界
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .offset(y = (-28).dp)
                        .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                        .background(MaterialTheme.colorScheme.surface)
                        .onGloballyPositioned {
                            sheetTopY.value = it.boundsInRoot().top
                        }
                        // 面板叠压封面底部 28dp：吸收落在面板空白处的点击，避免穿透到封面
                        // 的「选择专辑封面」点击区（不拦截滑动手势，滚动照常）
                        .pointerInput(Unit) { detectTapGestures { } }
                        .padding(top = 20.dp)
                ) {
                    MetadataFilePill(
                        filePath = filePath,
                        formatLabel = successState?.audioFile?.format?.displayName,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                        fieldsContent()
                    }
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .imePadding()
                    .verticalScroll(scrollState)
                    .padding(
                        start = 16.dp,
                        top = 16.dp,
                        end = 16.dp,
                        bottom = 16.dp + bottomPadding
                    )
            ) {
                AlbumArtSection(
                    albumArt = editedMetadata?.albumArt ?: albumArt,
                    fallbackUri = coverFallbackUri,
                    onPickAlbumArt = if (successState != null) onPickAlbumArt else ({ }),
                    coverTag = coverTag,
                    onZoomAlbumArt = if (successState != null) onZoomAlbumArt else ({ }),
                    onRotateAlbumArt = if (successState != null) onRotateAlbumArt else ({ }),
                    onRemoveAlbumArt = if (successState != null) onRemoveAlbumArt else ({ }),
                    filePath = filePath,
                    formatLabel = successState?.audioFile?.format?.displayName,
                    displayedPainterState = displayedPainterState,
                    coverRemoved = coverRemoved,
                    overlayClipViewport = overlayClipViewport,
                    sharedContentState = sharedContentState,
                    sharedTransitionScope = sharedTransitionScope,
                    animatedContentScope = animatedVisibilityScope,
                    coverShapeFrom = coverShapeFrom,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(modifier = Modifier.height(16.dp))
                fieldsContent()
            }
        }

        if (successState != null && editedMetadata != null) {
            Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(start = 16.dp, end = 16.dp)
        ) {
            val toolbarContainerColor = MaterialTheme.colorScheme.primaryContainer
            val toolbarContentColor = MaterialTheme.colorScheme.onPrimaryContainer
            val toolbarColors = FloatingToolbarDefaults.standardFloatingToolbarColors().copy(
                toolbarContainerColor = toolbarContainerColor,
                toolbarContentColor = toolbarContentColor,
                fabContainerColor = MaterialTheme.colorScheme.primary,
                fabContentColor = MaterialTheme.colorScheme.onPrimary
            )

            HorizontalFloatingToolbar(
                expanded = true,
                modifier = Modifier
                    .navigationBarsPadding()
                    .padding(bottom = 8.dp),
                scrollBehavior = floatingToolbarScrollBehavior,
                colors = toolbarColors,
                expandedShadowElevation = if (shouldEnhanceToolbarShadow) 12.dp else 0.dp,
                collapsedShadowElevation = if (shouldEnhanceToolbarShadow) 6.dp else 0.dp
            ) {
                val hasLyrics = editedMetadata.lyrics?.isNotBlank() == true
                if (hasLyrics) {
                    IconButton(
                        onClick = {
                            onNavigateToLyricsSelector(
                                editedMetadata.lyrics,
                                editedMetadata.getDisplayTitle(successState.audioFile.name),
                                editedMetadata.artist ?: "",
                                editedMetadata.album ?: "",
                                editedMetadata.albumArt
                            )
                        }
                    ) {
                        Icon(
                            Icons.Default.Lyrics,
                            contentDescription = stringResource(R.string.select_lyrics_for_poster),
                            tint = toolbarContentColor
                        )
                    }
                }

                IconButton(onClick = onNavigateToOnlineLyricsSearch) {
                    Icon(
                        painter = appIconPainter(AppIcon.MusicNote),
                        contentDescription = stringResource(R.string.cd_online_lyrics),
                        tint = toolbarContentColor
                    )
                }

                IconButton(onClick = onNavigateToOnlineMetadata) {
                    Icon(
                        painter = appIconPainter(AppIcon.CloudDownload),
                        contentDescription = stringResource(R.string.cd_online_metadata),
                        tint = toolbarContentColor
                    )
                }

                IconButton(
                    onClick = {
                        if (hasUnsavedChanges) {
                            onSave()
                        }
                    },
                    enabled = hasUnsavedChanges
                ) {
                    Icon(
                        Icons.Default.Save,
                        contentDescription = stringResource(R.string.cd_save),
                        tint = toolbarContentColor
                    )
                }
            }
        }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MetadataEditorDialogsAndSheets(
    showEditHistorySheet: Boolean,
    onShowEditHistorySheetChange: (Boolean) -> Unit,
    editHistorySheetState: androidx.compose.material3.SheetState,
    currentFileEdits: List<RecentEdit>,
    showMoreOptionsSheet: Boolean,
    onShowMoreOptionsSheetChange: (Boolean) -> Unit,
    moreOptionsSheetState: androidx.compose.material3.SheetState,
    isLyricsTimestampFormatted: Boolean,
    hasLyrics: Boolean,
    showDiscardDialog: Boolean,
    onShowDiscardDialogChange: (Boolean) -> Unit,
    onSaveFromDiscardDialog: () -> Unit,
    onDiscardChanges: () -> Unit,
    showReauthorizeDialog: Boolean,
    onShowReauthorizeDialogChange: (Boolean) -> Unit,
    onReauthorizeDirectory: () -> Unit,
    onReauthorizeFile: () -> Unit,
    showAlbumArtOptions: Boolean,
    onShowAlbumArtOptionsChange: (Boolean) -> Unit,
    hasAlbumArt: Boolean,
    onPickFromGallery: () -> Unit,
    onTakePhoto: () -> Unit,
    onFetchOnlineCover: () -> Unit,
    onViewArt: () -> Unit,
    onRotateArt: () -> Unit,
    onRemoveArt: () -> Unit,
    showAlbumArtPreview: Boolean,
    onShowAlbumArtPreviewChange: (Boolean) -> Unit,
    previewAlbumArt: ByteArray?,
    audioFilePath: String?,
    showConversionDialog: Boolean,
    onShowConversionDialogChange: (Boolean) -> Unit,
    conversionType: ConversionType,
    onConversionTypeChange: (ConversionType) -> Unit,
    onConvert: (Set<ConvertibleField>) -> Unit,
    onToggleLyricsTimestampFormat: () -> Unit
) {
    if (showEditHistorySheet) {
        EditHistorySheet(
            sheetState = editHistorySheetState,
            onDismiss = { onShowEditHistorySheetChange(false) },
            recentEdits = currentFileEdits
        )
    }

    if (showMoreOptionsSheet) {
        MoreOptionsSheet(
            sheetState = moreOptionsSheetState,
            onDismiss = { onShowMoreOptionsSheetChange(false) },
            onEditHistoryClick = {
                onShowMoreOptionsSheetChange(false)
                onShowEditHistorySheetChange(true)
            },
            onConvertToSimplifiedClick = {
                onShowMoreOptionsSheetChange(false)
                onConversionTypeChange(ConversionType.TO_SIMPLIFIED)
                onShowConversionDialogChange(true)
            },
            onConvertToTraditionalClick = {
                onShowMoreOptionsSheetChange(false)
                onConversionTypeChange(ConversionType.TO_TRADITIONAL)
                onShowConversionDialogChange(true)
            },
            onToggleLyricsTimestampClick = {
                onShowMoreOptionsSheetChange(false)
                onToggleLyricsTimestampFormat()
            },
            isLyricsTimestampFormatted = isLyricsTimestampFormatted,
            hasLyrics = hasLyrics
        )
    }

    if (showDiscardDialog) {
        DiscardChangesDialog(
            onDismiss = { onShowDiscardDialogChange(false) },
            onSave = {
                onShowDiscardDialogChange(false)
                onSaveFromDiscardDialog()
            },
            onDiscard = {
                onShowDiscardDialogChange(false)
                onDiscardChanges()
            }
        )
    }

    if (showReauthorizeDialog) {
        ReauthorizeDialog(
            onDismiss = { onShowReauthorizeDialogChange(false) },
            onSelectDirectory = {
                onShowReauthorizeDialogChange(false)
                onReauthorizeDirectory()
            },
            onSelectFile = {
                onShowReauthorizeDialogChange(false)
                onReauthorizeFile()
            }
        )
    }

    if (showAlbumArtOptions) {
        AlbumArtOptionsSheet(
            hasAlbumArt = hasAlbumArt,
            albumArt = previewAlbumArt,
            onDismiss = { onShowAlbumArtOptionsChange(false) },
            onPickFromGallery = {
                onShowAlbumArtOptionsChange(false)
                onPickFromGallery()
            },
            onTakePhoto = {
                onShowAlbumArtOptionsChange(false)
                onTakePhoto()
            },
            onFetchOnline = {
                onShowAlbumArtOptionsChange(false)
                onFetchOnlineCover()
            },
            onViewArt = {
                onShowAlbumArtOptionsChange(false)
                onViewArt()
            },
            onRotateArt = {
                onShowAlbumArtOptionsChange(false)
                onRotateArt()
            },
            onRemoveArt = {
                onShowAlbumArtOptionsChange(false)
                onRemoveArt()
            }
        )
    }

    if (showAlbumArtPreview) {
        AlbumArtPreviewDialog(
            albumArt = previewAlbumArt,
            filePath = audioFilePath,
            onDismiss = { onShowAlbumArtPreviewChange(false) }
        )
    }

    if (showConversionDialog) {
        ConversionDialog(
            conversionType = conversionType,
            onDismiss = { onShowConversionDialogChange(false) },
            onConfirm = { selectedFields ->
                onConvert(selectedFields)
                onShowConversionDialogChange(false)
            }
        )
    }
}

@Composable
private fun MetadataReplayGainSection(
    viewModel: MetadataEditorViewModel,
    onScanReplayGain: () -> Unit,
    onClearReplayGain: () -> Unit
) {
    val isScanningReplayGain by viewModel.isScanningReplayGain.collectAsStateWithLifecycle()
    val pendingReplayGainInfo by viewModel.pendingReplayGainInfo.collectAsStateWithLifecycle()
    val replayGainScanError by viewModel.replayGainScanError.collectAsStateWithLifecycle(initialValue = null)

    ReplayGainSection(
        replayGainInfo = pendingReplayGainInfo,
        isScanning = isScanningReplayGain,
        onScan = onScanReplayGain,
        onClear = onClearReplayGain,
        error = replayGainScanError
    )
}

/**
 * Editable metadata fields, shown below the shared cover once loading succeeds.
 */
@Composable
private fun MetadataFieldsContent(
    metadata: com.voxly.domain.model.AudioMetadata,
    audioFile: com.voxly.domain.model.AudioFile,
    modifiedFields: Set<MetadataField>,
    onTitleChange: (String) -> Unit,
    onArtistChange: (String) -> Unit,
    onAlbumChange: (String) -> Unit,
    onAlbumArtistChange: (String) -> Unit,
    onYearChange: (String) -> Unit,
    onGenreChange: (String) -> Unit,
    onComposerChange: (String) -> Unit,
    onLyricistChange: (String) -> Unit,
    onCommentChange: (String) -> Unit,
    onLyricsChange: (String) -> Unit,
    onTrackNumberChange: (String, String) -> Unit,
    onDiscNumberChange: (String, String) -> Unit,
    replayGainSection: (@Composable () -> Unit)? = null
) {
    val focusManager = LocalFocusManager.current
    LaunchedEffect(Unit) {
        focusManager.clearFocus()
    }

    MetadataFieldsSection(
        metadata = metadata,
        modifiedFields = modifiedFields,
        onTitleChange = onTitleChange,
        onArtistChange = onArtistChange,
        onAlbumChange = onAlbumChange,
        onAlbumArtistChange = onAlbumArtistChange,
        onYearChange = onYearChange,
        onGenreChange = onGenreChange,
        onComposerChange = onComposerChange,
        onLyricistChange = onLyricistChange,
        onCommentChange = onCommentChange,
        onLyricsChange = onLyricsChange,
        onTrackNumberChange = onTrackNumberChange,
        onDiscNumberChange = onDiscNumberChange,
        audioFile = audioFile
    )

    Spacer(modifier = Modifier.height(16.dp))

    replayGainSection?.invoke()
}

@Composable
private fun MetadataEditorTopAppBar(
    onBack: () -> Unit,
    onMoreOptions: () -> Unit,
    scrollBehavior: TopAppBarScrollBehavior? = null,
    immersive: Boolean = false,
    modifier: Modifier = Modifier
) {
    if (immersive) {
        // 沉浸式封面：顶栏透明叠加在通栏封面上；顶部黑色渐变 + 白色图标/标题保证可读性
        Box(
            modifier = modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.Black.copy(alpha = 0.50f),
                            Color.Black.copy(alpha = 0.22f),
                            Color.Transparent
                        )
                    )
                )
        ) {
            TopAppBar(
                title = { },
                scrollBehavior = scrollBehavior,
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    scrolledContainerColor = Color.Transparent,
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White,
                    actionIconContentColor = Color.White
                ),
                navigationIcon = {
                    FilledTonalIconButton(
                        onClick = onBack,
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = Color.Black.copy(alpha = 0.35f),
                            contentColor = Color.White
                        )
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back)
                        )
                    }
                },
                actions = {
                    // 与返回按钮一致：圆形（FilledTonalIconButton）半透明深色底 + 白色图标
                    FilledTonalIconButton(
                        onClick = onMoreOptions,
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = Color.Black.copy(alpha = 0.35f),
                            contentColor = Color.White
                        )
                    ) {
                        Icon(
                            Icons.Default.MoreVert,
                            contentDescription = stringResource(R.string.cd_more_options),
                        )
                    }
                }
            )
        }
        return
    }

    // The editor's content sits on a Surface (surface/onSurface tokens), and this bar may be
    // rendered while the dynamic cover palette is active. Use the same surface token for both
    // the rest and scrolled states so the bar always matches the content background exactly.
    TopAppBar(
        title = { },
        scrollBehavior = scrollBehavior,
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.surface,
            scrolledContainerColor = MaterialTheme.colorScheme.surface,
            titleContentColor = MaterialTheme.colorScheme.onSurface,
            navigationIconContentColor = MaterialTheme.colorScheme.onSurface,
            actionIconContentColor = MaterialTheme.colorScheme.onSurface
        ),
        navigationIcon = {
            FilledTonalIconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.cd_back)
                )
            }
        },
        actions = {
            // 与返回按钮一致：同为圆形 tonal 图标按钮
            FilledTonalIconButton(onClick = onMoreOptions) {
                Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.cd_more_options))
            }
        }
    )
}

data class LauncherState(
    val galleryPickerLauncher: ActivityResultLauncher<String>,
    val cameraLauncher: ActivityResultLauncher<Void?>,
)

@Composable
private fun MetadataEditorLaunchers(
    onImageResult: (ByteArray) -> Unit,
    onTakePhotoResult: (ByteArray) -> Unit,
): LauncherState {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val galleryPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        // Reading/decoding the picked image on the main thread froze the editor frame.
        scope.launch {
            val bytes = withContext(Dispatchers.IO) { readBytesFromUri(context, uri) }
            bytes?.let(onImageResult)
        }
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicturePreview()
    ) { bitmap: Bitmap? ->
        bitmap ?: return@rememberLauncherForActivityResult
        scope.launch {
            val bytes = withContext(Dispatchers.IO) { bitmapToJpegBytes(bitmap) }
            bytes?.let(onTakePhotoResult)
        }
    }

    return LauncherState(galleryPickerLauncher, cameraLauncher)
}
