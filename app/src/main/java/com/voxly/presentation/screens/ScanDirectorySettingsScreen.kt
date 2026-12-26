package com.voxly.presentation.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.style.ExperimentalFoundationStyleApi
import androidx.compose.foundation.style.rememberUpdatedStyleState
import androidx.compose.foundation.style.styleable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.voxly.R
import com.voxly.domain.model.WhitelistDirectory
import com.voxly.domain.repository.LibraryScanPhase
import com.voxly.domain.repository.LibraryScanState
import com.voxly.domain.repository.LibraryScanSummary
import com.voxly.domain.usecase.RebuildDatabaseState
import com.voxly.presentation.components.SettingsRow
import com.voxly.presentation.components.SettingsSection
import com.voxly.presentation.components.TopBarTheme
import com.voxly.presentation.components.VoxlyConfirmDialog
import com.voxly.presentation.components.VoxlyScaffold
import com.voxly.presentation.components.VoxlyTopAppBar
import com.voxly.presentation.components.rememberRoleAccent
import com.voxly.presentation.icons.AppIcon
import com.voxly.presentation.theme.VoxlyStyles
import com.voxly.presentation.viewmodel.DirectoryManagementViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Layout constants
private val HorizontalPadding = 16.dp
private val SectionSpacing = 28.dp
private val CardSpacing = 8.dp

/** How long the completion / failure state stays in the card before it hides. */
private const val SCAN_RESULT_VISIBLE_MS = 1_500L

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ScanDirectorySettingsScreen(
    onNavigateBack: () -> Unit,
    viewModel: DirectoryManagementViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val whitelistEnabled by viewModel.whitelistEnabled.collectAsStateWithLifecycle()
    val blacklistEnabled by viewModel.blacklistEnabled.collectAsStateWithLifecycle()
    val directories by viewModel.directories.collectAsStateWithLifecycle()
    val blacklistDirectories by viewModel.blacklistDirectories.collectAsStateWithLifecycle()
    val rebuildState by viewModel.rebuildState.collectAsStateWithLifecycle()
    val scanProgress by viewModel.scanProgress.collectAsStateWithLifecycle()

    var showConfirmDialog by remember { mutableStateOf(false) }
    var showProgressDialog by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    // Scan finished / failed: keep the card's result visible briefly, announce
    // the summary, then consume the terminal state back to Idle. The scan itself
    // lives in the data layer, so this also fires when returning to the page
    // after the scan finished while the user was elsewhere.
    val completedScan = scanProgress as? LibraryScanState.Completed
    LaunchedEffect(completedScan) {
        if (completedScan != null) {
            val message = scanCompletionMessage(context, completedScan.summary)
            scope.launch { snackbarHostState.showSnackbar(message) }
            delay(SCAN_RESULT_VISIBLE_MS)
            viewModel.clearScanResult()
        }
    }
    val failedScan = scanProgress as? LibraryScanState.Failed
    LaunchedEffect(failedScan) {
        if (failedScan != null) {
            scope.launch {
                snackbarHostState.showSnackbar(
                    context.getString(R.string.scan_failed_snackbar, failedScan.message)
                )
            }
            delay(SCAN_RESULT_VISIBLE_MS)
            viewModel.clearScanResult()
        }
    }

    LaunchedEffect(directories) {
        directories.forEach { directory ->
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    android.net.Uri.parse(directory.uri),
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
        }
    }

    LaunchedEffect(rebuildState) {
        when (val state = rebuildState) {
            is RebuildDatabaseState.InProgress -> {
                showProgressDialog = true
            }
            is RebuildDatabaseState.Completed -> {
                showProgressDialog = false
                val durationSeconds = state.durationMs / 1000.0
                snackbarHostState.showSnackbar(
                    context.getString(R.string.rebuild_completed_message, state.totalScanned, durationSeconds)
                )
            }
            is RebuildDatabaseState.Error -> {
                showProgressDialog = false
                snackbarHostState.showSnackbar(
                    context.getString(R.string.rebuild_error_message, state.message)
                )
            }
            RebuildDatabaseState.Idle -> {
                showProgressDialog = false
            }
        }
    }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        uri?.let {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    it,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            viewModel.addDirectory(it)
        }
    }

    val blacklistFolderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        uri?.let {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    it,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            viewModel.addBlacklistDirectory(it)
        }
    }

    if (showConfirmDialog) {
        VoxlyConfirmDialog(
            title = stringResource(R.string.rebuild_database_title),
            message = stringResource(R.string.rebuild_database_confirm_message),
            confirmLabel = stringResource(R.string.rebuild_confirm),
            onConfirm = {
                showConfirmDialog = false
                viewModel.rebuildDatabase()
            },
            onDismiss = { showConfirmDialog = false }
        )
    }

    if (showProgressDialog) {
        val state = rebuildState
        if (state is RebuildDatabaseState.InProgress) {
            AlertDialog(
                onDismissRequest = { },
                title = { Text(stringResource(R.string.rebuild_progress_title)) },
                text = {
                    Column {
                        Text(
                            text = stringResource(
                                R.string.rebuild_progress_count,
                                state.scannedCount
                            )
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        LinearProgressIndicator(
                            progress = { state.progress },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = stringResource(
                                R.string.rebuild_progress_percent,
                                (state.progress * 100).toInt()
                            )
                        )
                        if (state.currentFile != null) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = state.currentFile,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                },
                confirmButton = { }
            )
        }
    }

    VoxlyScaffold(
        topBar = {
            VoxlyTopAppBar(
                large = true,
                theme = TopBarTheme.Library,
                title = { Text(stringResource(R.string.settings_scan_directory_settings)) },
                onBack = onNavigateBack
            )
        },
        snackbarHost = {
            SnackbarHost(snackbarHostState)
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = innerPadding.calculateTopPadding())
                .padding(horizontal = HorizontalPadding),
            contentPadding = PaddingValues(
                top = 8.dp,
                bottom = WindowInsets.navigationBars.asPaddingValues()
                    .calculateBottomPadding() + 24.dp
            )
        ) {
            // Whitelist section
            item {
                Column {
                    SettingsSection(title = stringResource(R.string.scan_directory_section_whitelist)) {
                        SettingsRow(
                            title = stringResource(R.string.settings_whitelist_mode),
                            subtitle = stringResource(R.string.settings_whitelist_mode_subtitle),
                            checked = whitelistEnabled,
                            onCheckedChange = { viewModel.setWhitelistEnabled(it) }
                        )
                    }
                    if (whitelistEnabled) {
                        Spacer(modifier = Modifier.height(12.dp))
                        AddDirectoryButton(
                            text = stringResource(R.string.add_whitelist_directory),
                            onClick = { folderPickerLauncher.launch(null) }
                        )
                        val scanState = scanProgress
                        if (scanState !is LibraryScanState.Idle) {
                            Spacer(modifier = Modifier.height(CardSpacing))
                            ScanProgressCard(
                                state = scanState,
                                onCancel = viewModel::cancelScan
                            )
                        }
                        Spacer(modifier = Modifier.height(CardSpacing))
                        if (directories.isEmpty()) {
                            EmptyDirectoriesState(
                                text = stringResource(R.string.no_whitelist_directories)
                            )
                        } else {
                            directories.forEach { directory ->
                                DirectoryCard(
                                    directory = directory,
                                    onRemove = { viewModel.removeDirectory(directory.uri) }
                                )
                                Spacer(modifier = Modifier.height(CardSpacing))
                            }
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(SectionSpacing)) }

            // Blacklist section
            item {
                Column {
                    SettingsSection(title = stringResource(R.string.scan_directory_section_blacklist)) {
                        SettingsRow(
                            title = stringResource(R.string.settings_blacklist_mode),
                            subtitle = stringResource(R.string.settings_blacklist_mode_subtitle),
                            checked = blacklistEnabled,
                            onCheckedChange = { viewModel.setBlacklistEnabled(it) }
                        )
                    }
                    if (blacklistEnabled) {
                        Spacer(modifier = Modifier.height(12.dp))
                        AddDirectoryButton(
                            text = stringResource(R.string.add_blacklist_directory),
                            onClick = { blacklistFolderPickerLauncher.launch(null) }
                        )
                        Spacer(modifier = Modifier.height(CardSpacing))
                        if (blacklistDirectories.isEmpty()) {
                            EmptyDirectoriesState(
                                text = stringResource(R.string.no_blacklist_directories)
                            )
                        } else {
                            blacklistDirectories.forEach { directory ->
                                DirectoryCard(
                                    directory = directory,
                                    onRemove = { viewModel.removeBlacklistDirectory(directory.uri) }
                                )
                                Spacer(modifier = Modifier.height(CardSpacing))
                            }
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(SectionSpacing)) }

            // Maintenance section
            item {
                SettingsSection(title = stringResource(R.string.scan_directory_section_maintenance)) {
                    RebuildDatabaseRow(
                        onClick = { showConfirmDialog = true }
                    )
                }
            }
        }
    }
}

@Composable
private fun AddDirectoryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    FilledTonalButton(
        onClick = onClick,
        shape = MaterialTheme.shapes.extraLarge,
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(vertical = 14.dp)
    ) {
        Icon(
            imageVector = Icons.Default.Add,
            contentDescription = null,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(text)
    }
}

@Composable
private fun DirectoryCard(
    directory: WhitelistDirectory,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accent = rememberRoleAccent(directory.path)
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Role-accent folder badge
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(accent.container),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = AppIcon.FolderOpen.vector,
                    contentDescription = null,
                    tint = accent.onContainer,
                    modifier = Modifier.size(20.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = directory.path.substringAfterLast('/').ifBlank { directory.path },
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = directory.path,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            FilledTonalIconButton(
                onClick = onRemove,
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = stringResource(R.string.remove_directory),
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun EmptyDirectoriesState(
    text: String,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = AppIcon.FolderOutlined.vector,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.outline,
                modifier = Modifier.size(22.dp)
            )
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@OptIn(ExperimentalFoundationStyleApi::class)
@Composable
private fun RebuildDatabaseRow(
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    // Press scale feedback is owned by VoxlyStyles.pressFeedbackStyle (Style-driven, layout/draw phase).
    val styleState = rememberUpdatedStyleState(interactionSource)
    Card(
        modifier = modifier
            .fillMaxWidth()
            .styleable(styleState, VoxlyStyles.pressFeedbackStyle),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer
        ),
        interactionSource = interactionSource,
        onClick = onClick
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Refresh,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.size(22.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.rebuild_database),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
                Text(
                    text = stringResource(R.string.rebuild_database_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.7f)
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.6f)
            )
        }
    }
}

/**
 * Inline card shown under the whitelist add button for the scan started by
 * adding a directory: indeterminate while the file total is unknown, then a
 * determinate bar with phase / counts / current file, then a brief result.
 */
@Composable
private fun ScanProgressCard(
    state: LibraryScanState,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        when (state) {
            is LibraryScanState.Running -> RunningScanContent(
                state = state,
                onCancel = onCancel,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            )

            is LibraryScanState.Completed -> ScanResultContent(
                icon = Icons.Default.CheckCircle,
                title = stringResource(R.string.scan_progress_completed_title),
                detail = scanSummaryText(state.summary),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            )

            is LibraryScanState.Failed -> ScanResultContent(
                icon = Icons.Default.ErrorOutline,
                title = stringResource(R.string.scan_progress_failed_title),
                detail = state.message,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            )

            LibraryScanState.Idle -> Unit
        }
    }
}

@Composable
private fun RunningScanContent(
    state: LibraryScanState.Running,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val fraction = state.fraction
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Default.MusicNote,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = stringResource(R.string.scan_progress_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f)
            )
            if (fraction != null) {
                Text(
                    text = "${(fraction * 100).toInt()}%",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            FilledTonalIconButton(
                onClick = onCancel,
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = stringResource(R.string.scan_progress_cancel),
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        if (fraction != null) {
            LinearWavyProgressIndicator(
                progress = { fraction },
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
                wavelength = 20.dp
            )
        } else {
            LinearWavyProgressIndicator(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
                wavelength = 20.dp
            )
        }
        Text(
            text = scanProgressDetail(state),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (state.phase == LibraryScanPhase.READING_METADATA && state.currentFile != null) {
            Text(
                text = state.currentFile.substringAfterLast('/').substringAfterLast('\\'),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.outline,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ScanResultContent(
    icon: ImageVector,
    title: String,
    detail: String,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(22.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.titleMedium)
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun scanProgressDetail(state: LibraryScanState.Running): String {
    val phaseLabel = stringResource(
        when (state.phase) {
            LibraryScanPhase.PREPARING -> R.string.scan_progress_phase_preparing
            LibraryScanPhase.FINDING_FILES -> R.string.scan_progress_phase_finding
            LibraryScanPhase.READING_METADATA -> R.string.scan_progress_phase_reading
            LibraryScanPhase.SAVING -> R.string.scan_progress_phase_saving
        }
    )
    return when (state.phase) {
        LibraryScanPhase.FINDING_FILES -> if (state.totalDirectories > 0) {
            stringResource(
                R.string.scan_progress_detail_directories,
                phaseLabel,
                state.processedDirectories,
                state.totalDirectories
            )
        } else {
            phaseLabel
        }

        LibraryScanPhase.READING_METADATA -> when {
            state.totalFiles != null -> stringResource(
                R.string.scan_progress_detail_files,
                phaseLabel,
                state.processedFiles,
                state.totalFiles
            )

            state.processedFiles > 0 -> stringResource(
                R.string.scan_progress_detail_processed,
                phaseLabel,
                state.processedFiles
            )

            else -> phaseLabel
        }

        else -> phaseLabel
    }
}

@Composable
private fun scanSummaryText(summary: LibraryScanSummary): String =
    if (summary.removedFiles > 0) {
        stringResource(
            R.string.scan_summary_counts_with_removed,
            summary.addedFiles,
            summary.updatedFiles,
            summary.removedFiles,
            summary.failedFiles
        )
    } else {
        stringResource(
            R.string.scan_summary_counts,
            summary.addedFiles,
            summary.updatedFiles,
            summary.failedFiles
        )
    }

private fun scanCompletionMessage(context: android.content.Context, summary: LibraryScanSummary): String {
    val changed = summary.addedFiles + summary.updatedFiles + summary.removedFiles + summary.failedFiles
    return when {
        changed == 0 -> context.getString(R.string.scan_completed_snackbar_no_new)
        summary.removedFiles > 0 -> context.getString(
            R.string.scan_completed_snackbar_with_removed,
            summary.addedFiles,
            summary.updatedFiles,
            summary.removedFiles,
            summary.failedFiles
        )

        else -> context.getString(
            R.string.scan_completed_snackbar,
            summary.addedFiles,
            summary.updatedFiles,
            summary.failedFiles
        )
    }
}
