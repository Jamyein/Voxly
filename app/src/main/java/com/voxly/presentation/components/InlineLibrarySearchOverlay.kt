package com.voxly.presentation.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.voxly.R
import com.voxly.domain.model.AudioFile
import com.voxly.presentation.theme.ExpressiveAnimations
import com.voxly.presentation.viewmodel.LibraryScanViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect

/**
 * Inline library search: a docked search view that drops in BELOW the screen's top bar
 * (replaces the old ModalBottomSheet search).
 *
 * Single search path — self-wires [LibraryScanViewModel.searchFiles] (the unified,
 * filter-respecting, async library search), same as every other entry point. The caller
 * places this in the screen's content area below the top bar (e.g.
 * `Modifier.matchParentSize()` inside the content Box); when [visible] it covers that
 * area with a search field + results list. The top bar stays visible and untouched (the
 * caller may force it expanded via `scrollBehavior.state.heightOffset = 0f` so the panel
 * position is stable).
 *
 * Layout (per the M3 search-view "docked" pattern): a scrim dims the library behind the
 * panel (so context stays visible — no more opaque full-page cover), and the panel is a
 * rounded-corner sheet (`surfaceContainerHigh`, 28dp top corners) that is centered and
 * capped at 640dp on wide screens. While open, the bottom navigation bar is pinned away
 * via [BottomBarVisibilityController.hide] so the results get the full content height;
 * it is restored on close.
 *
 * Closing: [onDismiss] is also triggered by the system back button while [visible].
 * State (query/results) resets on every open; the field auto-focuses and brings up the
 * IME.
 *
 * Motion (see [ExpressiveAnimations]): the scrim fades in first, the panel then drops
 * with the scheme's default spring, and result rows stagger in per index. Search bar
 * style follows ReadYou's flow-page search: a lifted pill (CircleShape + tonal elevation)
 * hosting a transparent TextField, a Search icon on the left, and a trailing action that
 * crossfades between "clear query" (while typing) and "close" (while empty).
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun InlineLibrarySearchOverlay(
    visible: Boolean,
    onDismiss: () -> Unit,
    onFileClick: (AudioFile) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scanViewModel: LibraryScanViewModel = hiltViewModel()

    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<AudioFile>>(emptyList()) }
    var searchCompleted by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }

    // Debounced query — 250ms after the last keystroke. A single character is
    // enough to search (CJK single-char titles/artists must be findable).
    val debouncedQuery by produceState(
        initialValue = "",
        key1 = query
    ) {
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

    // Fresh search + auto-focus + keyboard on every open; pin the bottom bar away while
    // the search view owns the screen, restore it on close.
    val bottomBarController = LocalBottomBarVisibilityController.current
    val focusManager = LocalFocusManager.current
    LaunchedEffect(visible) {
        if (visible) {
            query = ""
            results = emptyList()
            searchCompleted = false
            bottomBarController.hide()
            withFrameNanos { }
            focusRequester.requestFocus()
        } else {
            // Clear focus the moment the search closes so the IME dismisses immediately,
            // not after the panel's exit animation finishes (the field stays composed — and
            // focused — for the whole slide-out otherwise, delaying the keyboard hide).
            focusManager.clearFocus()
            bottomBarController.show()
        }
    }

    // If this composable leaves composition while open (tab switch), restore the bar.
    DisposableEffect(Unit) {
        onDispose { bottomBarController.show() }
    }

    // System back closes the search first, before navigating.
    BackHandler(enabled = visible) { onDismiss() }

    val scrimColor = MaterialTheme.colorScheme.scrim.copy(alpha = 0.32f)

    Box(modifier = modifier) {
        // Scrim — fades in ahead of the panel so the library reads as dimmed context,
        // not a covered page. Tapping it dismisses (standard search-view behavior); it
        // also doubles as the touch-through guard for the dimmed gutters on wide screens.
        AnimatedVisibility(
            visible = visible,
            enter = ExpressiveAnimations.searchScrimEnter(),
            exit = ExpressiveAnimations.searchScrimExit(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(scrimColor)
                    .clickable(onClick = onDismiss)
            )
        }

        // Panel — rounded docked sheet. Full height, capped width (640dp) and centered on
        // expanded windows so the search view never stretches across a tablet.
        AnimatedVisibility(
            visible = visible,
            enter = ExpressiveAnimations.searchPanelEnter(),
            exit = ExpressiveAnimations.searchPanelExit(),
        ) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                Surface(
                    modifier = Modifier
                        .widthIn(max = 640.dp)
                        .fillMaxSize()
                        // Touch-through guard: this sheet visually covers the whole content
                        // area but a plain Surface is NOT a hit-test target, so taps/scrolls
                        // on its empty areas (below the results, around the search bar) used
                        // to fall through to the library list beneath. Consume at the MAIN
                        // pass — the sheet's own interactive content (search bar, result
                        // items) is a CHILD whose subtree processes before this root's Main,
                        // so typing/tapping results keep working, while everything BELOW
                        // (including the scrim) sees the event as consumed.
                        .pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) {
                                    awaitPointerEvent(PointerEventPass.Main)
                                        .changes.forEach { it.consume() }
                                }
                            }
                        },
                    shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    tonalElevation = 3.dp,
                    shadowElevation = 8.dp,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .imePadding()
                    ) {
                        SearchBar(
                            query = query,
                            onQueryChange = { query = it },
                            onDismiss = onDismiss,
                            focusRequester = focusRequester,
                        )

                        // Search results / states
                        Box(modifier = Modifier.fillMaxSize()) {
                            when {
                                results.isNotEmpty() -> {
                                    LazyColumn(
                                        modifier = Modifier.fillMaxSize(),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                        contentPadding = libraryContentPadding(bottomGap = 24.dp)
                                    ) {
                                        itemsIndexed(results, key = { _, af -> af.path }) { index, audioFile ->
                                            // Staggered entrance per row; animateItem keeps
                                            // placement smooth when the result set reorders.
                                            androidx.compose.animation.AnimatedVisibility(
                                                visible = true,
                                                enter = ExpressiveAnimations.searchResultEnter(index),
                                                modifier = Modifier.animateItem()
                                            ) {
                                                SearchResultItem(
                                                    audioFile = audioFile,
                                                    query = query,
                                                    onClick = { onFileClick(audioFile) }
                                                )
                                            }
                                        }
                                    }
                                }

                                debouncedQuery.isNotEmpty() && searchCompleted -> {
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
                    }
                }
            }
        }
    }
}

/**
 * ReadYou-style search bar: a lifted pill (CircleShape + tonal elevation) hosting a
 * transparent TextField — no outline, no container color, no indicator — with a Search
 * icon on the left and a trailing action on the right. The trailing action crossfades
 * between "clear query" (while typing) and "close" (while empty). The pill's container
 * color deepens one step while the field is focused.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    onDismiss: () -> Unit,
    focusRequester: FocusRequester,
) {
    var fieldFocused by remember { mutableStateOf(false) }
    val scheme = MaterialTheme.motionScheme
    val focusManager = LocalFocusManager.current
    val pillColor by animateColorAsState(
        // One tonal step above the surfaceContainerHigh panel so the pill stays visually
        // separated in both themes; on focus it lifts to the brightest container.
        targetValue = if (fieldFocused) {
            MaterialTheme.colorScheme.surfaceBright
        } else {
            MaterialTheme.colorScheme.surfaceContainerHighest
        },
        animationSpec = scheme.fastEffectsSpec(),
        label = "searchPillColor",
    )

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .height(56.dp),
        shape = CircleShape,
        tonalElevation = 2.dp,
        shadowElevation = 4.dp,
        color = pillColor
    ) {
        Row(
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    modifier = Modifier.padding(start = 16.dp),
                    imageVector = Icons.Rounded.Search,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextField(
                    modifier = Modifier
                        .height(56.dp)
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                        .onFocusChanged { fieldFocused = it.isFocused },
                    colors = TextFieldDefaults.colors(
                        unfocusedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        disabledContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                    ),
                    value = query,
                    onValueChange = onQueryChange,
                    placeholder = {
                        Text(
                            modifier = Modifier.alpha(0.7f),
                            text = stringResource(R.string.file_search_hint),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    textStyle = MaterialTheme.typography.bodyLarge,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(
                        onDone = { focusManager.clearFocus() }
                    )
                )
            }
            AnimatedContent(
                targetState = query.isNotEmpty(),
                transitionSpec = {
                    fadeIn(animationSpec = scheme.fastEffectsSpec()) togetherWith
                        fadeOut(animationSpec = scheme.fastEffectsSpec())
                },
                label = "searchTrailingAction",
            ) { hasQuery ->
                if (hasQuery) {
                    IconButton(onClick = { onQueryChange("") }) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.search_clear_query),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.close_search),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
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

/**
 * Search result item composable for displaying audio file in search results.
 * Supports Container Transform transition to metadata editor.
 *
 * @param audioFile The audio file to display
 * @param query Current search query — matching substrings of the title are highlighted
 * @param onClick Callback when the item is clicked
 * @param modifier Modifier for the item
 */
@Composable
fun SearchResultItem(
    audioFile: AudioFile,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    query: String = "",
) {
    Surface(
        onClick = onClick,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.medium,
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Album artwork with shared container transition
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(MaterialTheme.shapes.small),
                contentAlignment = Alignment.Center
            ) {
                AlbumArtImage(
                    filePath = audioFile.path,
                    albumId = audioFile.mediaStoreAlbumId,
                    contentDescription = stringResource(R.string.cd_album_art),
                    size = 48.dp,
                    modifier = Modifier.fillMaxSize()
                ) {
                    Icon(
                        imageVector = Icons.Default.MusicNote,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = highlightMatches(
                        text = audioFile.metadata.getDisplayTitle(audioFile.name),
                        query = query,
                        highlightColor = MaterialTheme.colorScheme.primary,
                    ),
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                val subtitle = listOfNotNull(
                    audioFile.metadata.artist,
                    audioFile.metadata.album
                ).joinToString(" - ")

                if (subtitle.isNotEmpty()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * Case-insensitive substring highlighting for search results: every occurrence of [query]
 * in [text] gets [highlightColor] (+ bold), so matches are visible at a glance. Returns
 * plain text when the query is blank. Safe for CJK/accented content — the unified search
 * path filters on substrings (lesson: FTS4 cannot tokenize CJK), so highlighting mirrors
 * exactly what matched.
 */
private fun highlightMatches(
    text: String,
    query: String,
    highlightColor: Color,
): AnnotatedString {
    if (query.isBlank()) return AnnotatedString(text)
    val lower = text.lowercase()
    val needle = query.lowercase()
    return buildAnnotatedString {
        append(text)
        var from = 0
        while (true) {
            val idx = lower.indexOf(needle, from)
            if (idx < 0) break
            addStyle(
                SpanStyle(color = highlightColor, fontWeight = FontWeight.Bold),
                idx,
                idx + needle.length,
            )
            from = idx + needle.length
        }
    }
}
