package com.voxly.presentation.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.SearchBarValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.contentColorFor
import androidx.compose.material3.rememberSearchBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.voxly.R
import com.voxly.domain.model.AudioFile
import com.voxly.presentation.viewmodel.LibraryScanViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect

/**
 * Inline library search — a single, self-contained search view laid over the screen's
 * content area while [visible].
 *
 * There is exactly one search bar and one result panel in the composition, both in the
 * host window: the earlier two-component M3 recipe (collapsed `SearchBar` in the content
 * plus an `ExpandedDockedSearchBarWithGap` popup) put an input field in two places, so the
 * expanded dialog could never be a single search view. Here the same official M3 building
 * blocks ([SearchBarDefaults.InputField], docked shapes/colors/gap) are assembled once,
 * inline, with the panel directly below the bar.
 *
 * Self-wires [LibraryScanViewModel.searchFiles] (the unified, filter-respecting, async
 * library search), same as every other entry point. The caller places this in the screen's
 * content area below the top bar (e.g. `Modifier.matchParentSize()`).
 *
 * Closing: the back arrow, system back, and taps on the scrim all report [onDismiss]; the
 * caller keeps owning the open/closed flag. State (query/results) resets on every open.
 */
@Composable
fun InlineLibrarySearchOverlay(
    visible: Boolean,
    onDismiss: () -> Unit,
    onFileClick: (AudioFile) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scanViewModel: LibraryScanViewModel = hiltViewModel()
    val textFieldState = rememberTextFieldState()
    // The input field always renders in its expanded (back-arrow) appearance; this state
    // object is the one M3 expects the field to be bound to.
    val searchBarState = rememberSearchBarState(initialValue = SearchBarValue.Expanded)
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    val bottomBarController = LocalBottomBarVisibilityController.current

    // The search view owns the screen while open: the floating navigation bar slides out of
    // the way (and is restored when search closes or the screen leaves composition).
    DisposableEffect(visible) {
        if (visible) bottomBarController.hide() else bottomBarController.show()
        onDispose { bottomBarController.show() }
    }

    var results by remember { mutableStateOf<List<AudioFile>>(emptyList()) }
    var searchCompleted by remember { mutableStateOf(false) }

    // Result clicks navigate away, so a double tap must not fire twice.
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

    // Fresh search on every open. Focus is requested after the first layout pass so the
    // field exists and the IME opens straight onto it.
    LaunchedEffect(visible) {
        if (visible) {
            textFieldState.clearText()
            results = emptyList()
            searchCompleted = false
            navigating = false
            withFrameNanos { }
            focusRequester.requestFocus()
        }
    }

    if (!visible) return

    BackHandler(onBack = onDismiss)

    val searchBarColors = SearchBarDefaults.colors()
    val containerColor = searchBarColors.containerColor
    val scrimColor = SearchBarDefaults.dockedDropdownScrimColor
    val gapSize = SearchBarDefaults.dockedDropdownGapSize
    val verticalPadding = 8.dp
    val horizontalPadding = 16.dp

    val enterState = remember { MutableTransitionState(false).apply { targetState = true } }
    val scheme = MaterialTheme.motionScheme
    val spatialSpec = scheme.defaultSpatialSpec<IntOffset>()
    val effectsSpec = scheme.fastEffectsSpec<Float>()

    BoxWithConstraints(modifier = modifier.imePadding()) {
        // The panel may use everything above the IME (so results stay visible while typing),
        // capped so the dimmed library behind it is still readable on tall screens.
        val panelMaxHeight = (maxHeight - verticalPadding * 2 -
            SearchBarDefaults.InputFieldHeight - gapSize)
            .coerceAtMost(420.dp)
            .coerceAtLeast(0.dp)

        Box(
            modifier = Modifier
                .matchParentSize()
                .background(scrimColor)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                )
        )

        AnimatedVisibility(
            visibleState = enterState,
            enter = slideInVertically(animationSpec = spatialSpec) { -it / 8 } +
                fadeIn(animationSpec = effectsSpec),
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            Column(
                modifier = Modifier
                    .padding(horizontal = horizontalPadding, vertical = verticalPadding)
                    .widthIn(max = 640.dp)
                    .fillMaxWidth()
                    // Absorb taps on the panel's own surface so only the scrim dismisses.
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    ),
            ) {
                Surface(
                    shape = SearchBarDefaults.dockedShape,
                    color = containerColor,
                    contentColor = contentColorFor(containerColor),
                    tonalElevation = SearchBarDefaults.TonalElevation,
                    shadowElevation = SearchBarDefaults.ShadowElevation,
                ) {
                    SearchBarDefaults.InputField(
                        textFieldState = textFieldState,
                        searchBarState = searchBarState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequester),
                        // Results are already live while typing: the keyboard's search key
                        // only dismisses the IME; leaving the view is the back arrow's job.
                        onSearch = { keyboardController?.hide() },
                        placeholder = {
                            Text(
                                modifier = Modifier.clearAndSetSemantics {},
                                text = stringResource(R.string.file_search_hint),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        leadingIcon = {
                            IconButton(onClick = onDismiss) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                    contentDescription = stringResource(R.string.close_search),
                                )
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

                Spacer(modifier = Modifier.height(gapSize))

                Surface(
                    shape = SearchBarDefaults.dockedDropdownShape,
                    color = containerColor,
                    contentColor = contentColorFor(containerColor),
                    tonalElevation = SearchBarDefaults.TonalElevation,
                    shadowElevation = SearchBarDefaults.ShadowElevation,
                ) {
                    SearchResults(
                        results = results,
                        query = query,
                        searchCompleted = searchCompleted,
                        panelMaxHeight = panelMaxHeight,
                        onFileClick = { audioFile ->
                            if (!navigating) {
                                navigating = true
                                keyboardController?.hide()
                                onFileClick(audioFile)
                            }
                        },
                    )
                }
            }
        }
    }
}

/** Result list and its idle/loading/empty states, shown under the search bar. */
@Composable
private fun SearchResults(
    results: List<AudioFile>,
    query: String,
    searchCompleted: Boolean,
    panelMaxHeight: Dp,
    onFileClick: (AudioFile) -> Unit,
) {
    when {
        results.isNotEmpty() -> {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = panelMaxHeight),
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
                text = stringResource(R.string.file_search_empty),
            )
        }

        query.isNotEmpty() -> {
            // Debounce in progress (or first query still running).
            SearchStateHint(
                icon = {
                    CircularProgressIndicator(
                        modifier = Modifier.size(28.dp),
                        strokeWidth = 3.dp,
                        color = MaterialTheme.colorScheme.primary,
                    )
                },
                text = stringResource(R.string.file_search_searching),
            )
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
                text = stringResource(R.string.search_tip),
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
                // AlbumArtImage paints with fillMaxSize(); the slot must bound it to 48dp,
                // otherwise the cover stretches across the whole results panel.
                modifier = Modifier.size(48.dp),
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

/** Fixed-height centered icon + hint text for the search view's idle/loading/empty states. */
@Composable
private fun SearchStateHint(
    icon: @Composable () -> Unit,
    text: String,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(SearchHintHeight),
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

private val SearchHintHeight = 180.dp
