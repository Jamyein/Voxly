package com.voxly.presentation.screens.filebrowser

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.voxly.R
import com.voxly.core.util.SortUtil
import com.voxly.data.local.DirFileSortOption
import com.voxly.data.local.FileSortOption
import com.voxly.domain.model.AudioFile
import com.voxly.presentation.components.indexbar.AlphabetIndex
import com.voxly.presentation.components.indexbar.LazyColumnAlphabetIndexBar
import com.voxly.presentation.components.indexbar.alphabetIndexContentPadding
import com.voxly.presentation.components.scrollbar.LazyColumnScrollbar
import com.voxly.presentation.components.AudioFileStandardRow
import com.voxly.presentation.components.LazyListCoverPreloader
import com.voxly.presentation.components.AudioFileStandardRowCompact
import com.voxly.presentation.components.AudioFileAction
import com.voxly.presentation.components.createAlbumArtSharedElementKey


@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun AudioFileItem(
    audioFile: AudioFile,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {},
    showActions: Boolean,
    onEditMetadata: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onFetchOnlineMetadata: () -> Unit,
    onFixMetadata: () -> Unit,
    compactMode: Boolean = false,
    sharedElementKey: String? = null,
    modifier: Modifier = Modifier,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null
) {
    if (compactMode) {
        AudioFileStandardRowCompact(
            audioFile = audioFile,
            isSelected = isSelected,
            onClick = onClick,
            onLongClick = onLongClick,
            sharedElementKey = sharedElementKey,
            modifier = modifier,
            sharedTransitionScope = sharedTransitionScope,
            animatedVisibilityScope = animatedVisibilityScope
        )
    } else {
        // One stable call site for the full row: selection mode only turns the trailing action
        // menu off. Branching to a separate wrapper composable here would dispose and recreate the
        // whole row (and its cover painter, shared-element state and remembered layout) on every
        // selection enter/exit, which showed up as a one-frame flash across the list.
        AudioFileStandardRow(
            audioFile = audioFile,
            isSelected = isSelected,
            onClick = onClick,
            onLongClick = onLongClick,
            onAction = if (showActions) {
                { action ->
                    when (action) {
                        is AudioFileAction.EditMetadata -> onEditMetadata()
                        is AudioFileAction.Rename -> onRename()
                        is AudioFileAction.Delete -> onDelete()
                        is AudioFileAction.FetchOnlineMetadata -> onFetchOnlineMetadata()
                        is AudioFileAction.FixMetadata -> onFixMetadata()
                    }
                }
            } else null,
            sharedElementKey = sharedElementKey,
            modifier = modifier,
            sharedTransitionScope = sharedTransitionScope,
            animatedVisibilityScope = animatedVisibilityScope
        )
    }
}

internal fun FileSortOption.labelResId(): Int = when (this) {
    FileSortOption.NAME_ASC -> R.string.file_sort_name_asc
    FileSortOption.NAME_DESC -> R.string.file_sort_name_desc
    FileSortOption.SIZE_DESC -> R.string.file_sort_size_desc
    FileSortOption.DURATION_DESC -> R.string.file_sort_duration_desc
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun AudioFileList(
    files: List<AudioFile>,
    listState: LazyListState,
    selectedFilesState: State<Set<String>>,
    modifier: Modifier = Modifier,
    onFileClick: (AudioFile) -> Unit,
    onFileLongClick: (AudioFile) -> Unit,
    onEditFileMetadata: (AudioFile) -> Unit,
    onRenameFile: (AudioFile) -> Unit,
    onDeleteFile: (AudioFile) -> Unit,
    onFetchOnlineMetadata: (AudioFile) -> Unit,
    onFixMetadata: (AudioFile) -> Unit,
    bottomPadding: Dp = 0.dp,
    contentEndPadding: Dp = 8.dp,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null
) {
    // Only flips on enter/exit, not on every selected-count change: rows already observe their own
    // membership through derivedStateOf, so the list itself doesn't need to recompose while
    // ticking items on and off in selection mode.
    val isSelectionMode by remember(selectedFilesState) {
        derivedStateOf { selectedFilesState.value.isNotEmpty() }
    }

    LazyColumn(
        modifier = modifier,
        state = listState,
        contentPadding = PaddingValues(
            start = 8.dp,
            end = contentEndPadding,
            top = 4.dp,
            bottom = 4.dp + bottomPadding
        )
    ) {
        items(files, key = { it.path }) { audioFile ->
            val isSelected by remember(audioFile.path) {
                derivedStateOf { audioFile.path in selectedFilesState.value }
            }
            val onFileClickState by rememberUpdatedState(onFileClick)
            val onFileLongClickState by rememberUpdatedState(onFileLongClick)
            val onEditMetadataState by rememberUpdatedState(onEditFileMetadata)
            val onRenameState by rememberUpdatedState(onRenameFile)
            val onDeleteState by rememberUpdatedState(onDeleteFile)
            val onFetchOnlineState by rememberUpdatedState(onFetchOnlineMetadata)
            val onFixMetadataState by rememberUpdatedState(onFixMetadata)

            val onClickCallback = remember(audioFile.path) { { onFileClickState(audioFile) } }
            val onLongClickCallback = remember(audioFile.path) { { onFileLongClickState(audioFile) } }

            AudioFileItem(
                audioFile = audioFile,
                isSelected = isSelected,
                onClick = onClickCallback,
                onLongClick = onLongClickCallback,
                showActions = !isSelectionMode,
                onEditMetadata = remember(audioFile.path) { { onEditMetadataState(audioFile) } },
                onRename = remember(audioFile.path) { { onRenameState(audioFile) } },
                onDelete = remember(audioFile.path) { { onDeleteState(audioFile) } },
                onFetchOnlineMetadata = remember(audioFile.path) { { onFetchOnlineState(audioFile) } },
                onFixMetadata = remember(audioFile.path) { { onFixMetadataState(audioFile) } },
                sharedElementKey = createAlbumArtSharedElementKey(audioFile.path),
                sharedTransitionScope = sharedTransitionScope,
                animatedVisibilityScope = animatedVisibilityScope
            )
        }
    }
}

@Composable
internal fun AudioFileListWithIndexer(
    files: List<AudioFile>,
    listState: LazyListState,
    selectedFilesState: State<Set<String>>,
    sortOption: DirFileSortOption,
    modifier: Modifier = Modifier,
    onFileClick: (AudioFile) -> Unit,
    onFileLongClick: (AudioFile) -> Unit,
    onEditFileMetadata: (AudioFile) -> Unit,
    onRenameFile: (AudioFile) -> Unit,
    onDeleteFile: (AudioFile) -> Unit,
    onFetchOnlineMetadata: (AudioFile) -> Unit,
    onFixMetadata: (AudioFile) -> Unit,
    bottomPadding: Dp = 0.dp,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null
) {
    val isNameSort = sortOption == DirFileSortOption.NAME_ASC || sortOption == DirFileSortOption.NAME_DESC
    val alphabetIndex = remember(files, sortOption) {
        if (isNameSort) {
            AlphabetIndex.build(
                items = files,
                descending = sortOption == DirFileSortOption.NAME_DESC
            ) { audio ->
                SortUtil.indexLabel(audio.metadata.getDisplayTitle(audio.name))
            }
        } else {
            AlphabetIndex.Empty
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        AudioFileList(
            files = files,
            listState = listState,
            selectedFilesState = selectedFilesState,
            modifier = modifier,
            contentEndPadding = if (isNameSort) alphabetIndexContentPadding(8.dp) else 8.dp,
            onFileClick = onFileClick,
            onFileLongClick = onFileLongClick,
            onEditFileMetadata = onEditFileMetadata,
            onRenameFile = onRenameFile,
            onDeleteFile = onDeleteFile,
            onFetchOnlineMetadata = onFetchOnlineMetadata,
            onFixMetadata = onFixMetadata,
            bottomPadding = bottomPadding,
            sharedTransitionScope = sharedTransitionScope,
            animatedVisibilityScope = animatedVisibilityScope
        )

        LazyListCoverPreloader(
            listState = listState,
            covers = remember(files) { files.map { it.path to it.coverAlbumId } }
        )

        if (files.isNotEmpty()) {
            if (isNameSort) {
                LazyColumnAlphabetIndexBar(
                    state = listState,
                    index = alphabetIndex,
                    modifier = Modifier.align(Alignment.CenterEnd)
                )
            } else {
                LazyColumnScrollbar(
                    state = listState,
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 4.dp)
                )
            }
        }
    }
}
