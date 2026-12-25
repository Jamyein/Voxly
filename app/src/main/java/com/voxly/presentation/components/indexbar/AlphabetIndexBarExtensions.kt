package com.voxly.presentation.components.indexbar

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.voxly.presentation.components.scrollbar.LazyGridScrollbarState
import com.voxly.presentation.components.scrollbar.LazyListScrollbarState

/**
 * Creates an A–Z index bar for a LazyColumn. Use it as a sibling composable to the list
 * inside a Box, aligned to the trailing edge, and reserve [AlphabetIndexBarWidth] of extra
 * trailing content padding so the letters never cover list content.
 */
@Composable
fun LazyColumnAlphabetIndexBar(
    state: LazyListState,
    index: AlphabetIndex,
    modifier: Modifier = Modifier
) {
    val scrollbarState = remember(state) { LazyListScrollbarState(state) }
    AlphabetIndexBar(
        index = index,
        state = scrollbarState,
        modifier = modifier
    )
}

/**
 * Creates an A–Z index bar for a LazyVerticalGrid. Use it as a sibling composable to the
 * grid inside a Box, aligned to the trailing edge, and reserve [AlphabetIndexBarWidth] of
 * extra trailing content padding so the letters never cover grid content.
 */
@Composable
fun LazyVerticalGridAlphabetIndexBar(
    state: LazyGridState,
    index: AlphabetIndex,
    modifier: Modifier = Modifier
) {
    val scrollbarState = remember(state) { LazyGridScrollbarState(state) }
    AlphabetIndexBar(
        index = index,
        state = scrollbarState,
        modifier = modifier
    )
}
