package com.voxly.presentation.screens.filebrowser

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.voxly.R
import com.voxly.domain.model.AudioFile
import com.voxly.domain.model.WhitelistDirectory
import com.voxly.presentation.components.LibraryRefreshBox
import com.voxly.presentation.components.SkeletonListScreen
import com.voxly.presentation.components.TonalBadge
import com.voxly.presentation.components.navBarsBottomInset
import com.voxly.presentation.icons.AppIcon
import com.voxly.presentation.icons.appIconPainter
import com.voxly.presentation.theme.emphasizedTitleMedium

private val HorizontalPadding = 16.dp

/** Gap between rows of the group (same 4dp rhythm as the settings grouped lists). */
private val RowSpacing = 4.dp

/** M3 Expressive "extra extra large" (48dp) outer caps for the group's first and last rows. */
private val GroupEndCornerRadius = 48.dp

/** Inner corner for the rows that touch their neighbours inside the group. */
private val GroupInnerCornerRadius = 8.dp

/** Taller rows than the stock list item so each directory has more vertical breathing room. */
private val RowVerticalPadding = 28.dp

/** Horizontal content padding inside a row. */
private val RowHorizontalPadding = 16.dp

/**
 * Whitelist directory overview as one grouped list.
 *
 * All directories share a single group — there is no grouping by parent path. The first
 * row rounds its top corners, the last row rounds its bottom corners, and rows sit
 * [RowSpacing] apart. Each row carries a Cookie9Sided role-accent folder badge, the folder
 * name, its full path and a tonal file-count pill.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun DirectoryOverviewContent(
    directories: List<WhitelistDirectory>,
    directoryFiles: Map<String, List<AudioFile>>,
    onOpenDirectory: (String, String) -> Unit,
    onPrewarmDirectory: (String) -> Unit = {},
    isRefreshing: Boolean,
    isInitialLoad: Boolean = false,
    onRefresh: () -> Unit,
    scrollBehavior: TopAppBarScrollBehavior? = null,
    listState: LazyListState? = null,
    bottomPadding: Dp = 0.dp
) {
    val lazyListState = listState ?: rememberLazyListState()

    LibraryRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = onRefresh,
        scrollBehavior = scrollBehavior,
        modifier = Modifier.fillMaxSize()
    ) {
        if (isInitialLoad) {
            SkeletonListScreen(modifier = Modifier.fillMaxSize())
        } else {
            LazyColumn(
                state = lazyListState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = HorizontalPadding,
                    end = HorizontalPadding,
                    top = 8.dp,
                    bottom = 24.dp + bottomPadding + navBarsBottomInset()
                ),
                verticalArrangement = Arrangement.spacedBy(RowSpacing)
            ) {
                itemsIndexed(
                    items = directories,
                    key = { _, directory -> directory.uri },
                    contentType = { _, _ -> "directory-row" }
                ) { index, directory ->
                    DirectoryRow(
                        directory = directory,
                        index = index,
                        count = directories.size,
                        fileCount = directoryFiles[directory.uri].orEmpty().size,
                        onClick = {
                            onOpenDirectory(
                                directory.uri,
                                directoryDisplayName(directory.path)
                            )
                        }
                    )
                }
            }
            // Warm the first screen of every visible folder's song list while the user is
            // still browsing rows: opening one then paints covers on the first frame.
            DirectoryCoverPrewarmer(
                listState = lazyListState,
                directories = directories,
                onPrewarmDirectory = onPrewarmDirectory
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DirectoryRow(
    directory: WhitelistDirectory,
    index: Int,
    count: Int,
    fileCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    SegmentedListItem(
        onClick = onClick,
        shapes = remember(index, count) { directoryRowShapes(index, count) },
        colors = ListItemDefaults.segmentedColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ),
        contentPadding = PaddingValues(
            horizontal = RowHorizontalPadding,
            vertical = RowVerticalPadding
        ),
        modifier = modifier.fillMaxWidth(),
        leadingContent = {
            TonalBadge(
                painter = appIconPainter(AppIcon.FolderOpen),
                contentDescription = stringResource(R.string.cd_directory),
                badgeSize = 48.dp,
                iconSize = 24.dp,
                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer
            )
        },
        content = {
            Text(
                text = directoryDisplayName(directory.path),
                style = emphasizedTitleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        supportingContent = {
            Text(
                text = directory.path,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        trailingContent = {
            val fileCountLabel = stringResource(R.string.file_count, fileCount)
            Surface(
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
            ) {
                Text(
                    text = fileCount.toString(),
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                        .clearAndSetSemantics {
                            contentDescription = fileCountLabel
                        }
                )
            }
        }
    )
}

/**
 * Shape set for a row inside the single directory group: the first row caps the top with
 * [GroupEndCornerRadius], the last row caps the bottom, and every inner edge keeps
 * [GroupInnerCornerRadius] so consecutive rows read as one segmented container.
 */
private fun directoryRowShapes(index: Int, count: Int): ListItemShapes {
    val shape = when {
        count <= 1 || (index == 0 && index == count - 1) ->
            RoundedCornerShape(GroupEndCornerRadius)
        index == 0 -> RoundedCornerShape(
            topStart = GroupEndCornerRadius,
            topEnd = GroupEndCornerRadius,
            bottomStart = GroupInnerCornerRadius,
            bottomEnd = GroupInnerCornerRadius
        )
        index == count - 1 -> RoundedCornerShape(
            topStart = GroupInnerCornerRadius,
            topEnd = GroupInnerCornerRadius,
            bottomStart = GroupEndCornerRadius,
            bottomEnd = GroupEndCornerRadius
        )
        else -> RoundedCornerShape(GroupInnerCornerRadius)
    }
    return ListItemShapes(
        shape = shape,
        selectedShape = shape,
        pressedShape = shape,
        focusedShape = shape,
        hoveredShape = shape,
        draggedShape = shape
    )
}

/** Folder name shown as the row title (falls back to the full path when there is none). */
internal fun directoryDisplayName(path: String): String =
    path.trimEnd('/').substringAfterLast('/').ifBlank { path }

@Composable
private fun DirectoryCoverPrewarmer(
    listState: LazyListState,
    directories: List<WhitelistDirectory>,
    onPrewarmDirectory: (String) -> Unit
) {
    val directoryUris = remember(directories) { directories.mapTo(HashSet()) { it.uri } }
    val visibleDirectoryUris by remember(listState, directoryUris) {
        derivedStateOf {
            listState.layoutInfo.visibleItemsInfo
                .mapNotNull { info -> (info.key as? String)?.takeIf { it in directoryUris } }
        }
    }
    val currentOnPrewarm by rememberUpdatedState(onPrewarmDirectory)
    LaunchedEffect(visibleDirectoryUris) {
        visibleDirectoryUris.forEach { currentOnPrewarm(it) }
    }
}
