package com.voxly.presentation.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExpandedDockedSearchBarWithGap
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SearchBar
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.SearchBarValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSearchBarWithGapState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.voxly.R
import com.voxly.domain.model.AudioFile
import com.voxly.presentation.viewmodel.LibraryScanViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

/**
 * Inline library search built on the official M3 search-view components.
 *
 * [SearchBar] is the collapsed pill and the animation anchor; [ExpandedDockedSearchBarWithGap]
 * opens a drop-down with the results at every width, so search never takes over the whole
 * screen. Colors, shapes and motion are the official M3 Expressive docked preset: a 2dp gap
 * above the drop-down and a scrim behind it.
 *
 * Single search path — self-wires [LibraryScanViewModel.searchFiles] (the unified,
 * filter-respecting, async library search), same as every other entry point. The caller
 * places this in the screen's content area below the top bar (e.g.
 * `Modifier.matchParentSize()`); when [visible] the collapsed bar appears there and expands.
 *
 * Closing: the bar's back arrow, the popup's back gesture and outside taps all collapse the
 * bar; the collapsed state is reported to the host through [onDismiss], so the caller keeps
 * owning the open/closed flag. State (query/results) resets on every open.
 */
@Composable
fun InlineLibrarySearchOverlay(
    visible: Boolean,
    onDismiss: () -> Unit,
    onFileClick: (AudioFile) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scanViewModel: LibraryScanViewModel = hiltViewModel()
    val searchBarState = rememberSearchBarWithGapState()
    val textFieldState = rememberTextFieldState()
    val scope = rememberCoroutineScope()

    var results by remember { mutableStateOf<List<AudioFile>>(emptyList()) }
    var searchCompleted by remember { mutableStateOf(false) }

    // Result clicks collapse the bar first, so a double tap cannot navigate twice.
    var navigating by remember { mutableStateOf(false) }

    val query = textFieldState.text.toString()

    // Debounced query — 250ms after the last keystroke. A single character is
    // enough to search (CJK single-char titles/artists must be findable).
    val debouncedQuery by produceState(initialValue = "", key1 = query) {
        if (query.isEmpty()) {
            value = ""
            return@produceState
        }
        delay(250)
        value = query
    }

    LaunchedEffect(debouncedQuery) {
        if (debouncedQuery.isEmpty()) {
            results = emptyList()
            searchCompleted = false
        } else {
            searchCompleted = false
            scanViewModel.searchFiles(debouncedQuery).collect { found ->
                results = found
                searchCompleted = true
            }
        }
    }

    // Fresh search on every open. The frame wait lets the collapsed bar lay out first, so
    // the expanded view animates out of its real bounds instead of the fallback box.
    var wasExpanded by remember { mutableStateOf(false) }
    LaunchedEffect(visible) {
        if (visible) {
            textFieldState.clearText()
            results = emptyList()
            searchCompleted = false
            navigating = false
            withFrameNanos { }
            searchBarState.animateToExpanded()
        } else {
            // The host closed us (or a result was clicked): drop any expanded state so the
            // next open starts from the collapsed bar and does not re-report a dismissal.
            wasExpanded = false
            searchBarState.snapTo(0f)
        }
    }

    // The component collapses itself (back arrow / back gesture / scrim tap). Report that
    // once, so the host can clear its flag; the host driving `visible = false` stays silent.
    LaunchedEffect(searchBarState.currentValue) {
        when (searchBarState.currentValue) {
            SearchBarValue.Expanded -> wasExpanded = true
            SearchBarValue.Collapsed -> if (wasExpanded) {
                wasExpanded = false
                onDismiss()
            }
        }
    }

    if (!visible) return

    val inputField: @Composable () -> Unit = {
        SearchBarDefaults.InputField(
            textFieldState = textFieldState,
            searchBarState = searchBarState,
            // Live results: the keyboard's search key collapses the bar, like the official sample.
            onSearch = { scope.launch { searchBarState.animateToCollapsed() } },
            placeholder = {
                Text(
                    modifier = Modifier.clearAndSetSemantics {},
                    text = stringResource(R.string.file_search_hint),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            leadingIcon = {
                if (searchBarState.currentValue == SearchBarValue.Expanded) {
                    IconButton(onClick = { scope.launch { searchBarState.animateToCollapsed() } }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.close_search),
                        )
                    }
                } else {
                    Icon(imageVector = Icons.Rounded.Search, contentDescription = null)
                }
            },
            trailingIcon = {
                if (textFieldState.text.isNotEmpty()) {
                    IconButton(onClick = { textFieldState.clearText() }) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.search_clear_query),
                        )
                    }
                }
            },
        )
    }

    Box(modifier = modifier) {
        SearchBar(
            state = searchBarState,
            inputField = inputField,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .widthIn(max = 640.dp)
                .fillMaxWidth(),
        )

        val content: @Composable ColumnScope.() -> Unit = {
            SearchResults(
                results = results,
                query = query,
                searchCompleted = searchCompleted,
                // Collapse first, then navigate — the results list should not vanish mid-tap.
                onFileClick = { audioFile ->
                    if (!navigating) {
                        navigating = true
                        scope.launch {
                            searchBarState.animateToCollapsed()
                            onFileClick(audioFile)
                        }
                    }
                },
            )
        }

        ExpandedDockedSearchBarWithGap(
            state = searchBarState,
            inputField = inputField,
            content = content,
        )
    }
}

/** Result list and its idle/loading/empty states, shown under the search bar. */
@Composable
private fun SearchResults(
    results: List<AudioFile>,
    query: String,
    searchCompleted: Boolean,
    onFileClick: (AudioFile) -> Unit,
) {
    when {
        results.isNotEmpty() -> {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(vertical = 8.dp),
            ) {
                items(results, key = { it.path }) { audioFile ->
                    SearchResultItem(
                        audioFile = audioFile,
                        onClick = { onFileClick(audioFile) },
                        modifier = Modifier.animateItem(),
                    )
                }
            }
        }

        query.isNotEmpty() && searchCompleted -> {
            SearchStateHint(
                icon = {
                    Icon(
                        imageVector = Icons.Rounded.SearchOff,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .size(48.dp)
                            .alpha(0.5f)
                    )
                },
                text = stringResource(R.string.file_search_empty)
            )
        }

        query.isNotEmpty() -> {
            // Debounce in progress (or first query still running).
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(28.dp),
                    strokeWidth = 3.dp,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = stringResource(R.string.file_search_searching),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        else -> {
            SearchStateHint(
                icon = {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .size(48.dp)
                            .alpha(0.5f)
                    )
                },
                text = stringResource(R.string.search_tip)
            )
        }
    }
}

/**
 * One search hit as an official [ListItem]: cover as leading content, title as headline,
 * "artist - album" as supporting line.
 */
@Composable
private fun SearchResultItem(
    audioFile: AudioFile,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val subtitle = listOfNotNull(
        audioFile.metadata.artist,
        audioFile.metadata.album
    ).joinToString(" - ")

    ListItem(
        onClick = onClick,
        modifier = modifier,
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = {
            AlbumArtImage(
                filePath = audioFile.path,
                albumId = audioFile.coverAlbumId,
                contentDescription = stringResource(R.string.cd_album_art),
                size = 48.dp,
                clipShape = MaterialTheme.shapes.small,
            ) {
                Icon(
                    imageVector = Icons.Default.MusicNote,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.size(24.dp)
                )
            }
        },
        supportingContent = if (subtitle.isEmpty()) {
            null
        } else {
            {
                Text(
                    text = subtitle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        content = {
            Text(
                text = audioFile.metadata.getDisplayTitle(audioFile.name),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
    )
}

/** Centered icon + hint text for the search view's idle/empty states. */
@Composable
private fun SearchStateHint(
    icon: @Composable () -> Unit,
    text: String,
) {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        icon()
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
