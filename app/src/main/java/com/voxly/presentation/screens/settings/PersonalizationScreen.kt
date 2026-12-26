package com.voxly.presentation.screens.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.voxly.R
import com.voxly.domain.model.CoverStyle
import com.voxly.domain.model.CoverStylePage
import com.voxly.presentation.components.SegmentedOption
import com.voxly.presentation.components.SettingsRow
import com.voxly.presentation.components.SettingsSection
import com.voxly.presentation.components.TopBarTheme
import com.voxly.presentation.components.VoxlyScaffold
import com.voxly.presentation.components.VoxlyTopAppBar
import com.voxly.presentation.viewmodel.SettingsViewModel

private val HorizontalPadding = 16.dp
private val SectionSpacing = 16.dp

/**
 * 「个性化」子页面（设置 → 外观 → 个性化）。
 *
 * 按功能分组：
 * - 封面：封面形状入口（子页面内六页分别选形状）、元数据编辑页封面风格、专辑详情页封面风格
 * - 颜色：元数据编辑器的动态专辑颜色开关
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PersonalizationScreen(
    onNavigateBack: () -> Unit = {},
    onNavigateToCoverShapeSettings: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    val cardLabel = stringResource(R.string.settings_cover_style_card)
    val immersiveLabel = stringResource(R.string.settings_cover_style_immersive)
    val styleOptions = remember(cardLabel, immersiveLabel) {
        listOf(
            SegmentedOption(value = CoverStyle.SHAPED_CARD, label = cardLabel),
            SegmentedOption(value = CoverStyle.IMMERSIVE_COVER, label = immersiveLabel),
        )
    }

    VoxlyScaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            VoxlyTopAppBar(
                large = true,
                theme = TopBarTheme.Library,
                title = { Text(stringResource(R.string.settings_section_personalization)) },
                scrollBehavior = scrollBehavior,
                onBack = onNavigateBack
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = innerPadding.calculateTopPadding())
                .padding(horizontal = HorizontalPadding)
                .verticalScroll(rememberScrollState())
        ) {
            SettingsSection(
                title = stringResource(R.string.settings_personalization_section_cover),
                modifier = Modifier.fillMaxWidth()
            ) {
                SettingsRow(
                    title = stringResource(R.string.settings_section_cover_shape),
                    subtitle = stringResource(R.string.settings_cover_shape_entry_subtitle),
                    onClick = onNavigateToCoverShapeSettings,
                    index = 0,
                    count = 3
                )
                SettingsRow(
                    title = stringResource(R.string.settings_cover_style_metadata_editor),
                    options = styleOptions,
                    selectedValue = uiState.coverStyles.metadataEditor,
                    onSelected = { viewModel.setCoverStyle(CoverStylePage.METADATA_EDITOR, it) },
                    asDropdown = true,
                    index = 1,
                    count = 3
                )
                SettingsRow(
                    title = stringResource(R.string.settings_cover_style_album_detail),
                    options = styleOptions,
                    selectedValue = uiState.coverStyles.albumDetail,
                    onSelected = { viewModel.setCoverStyle(CoverStylePage.ALBUM_DETAIL, it) },
                    asDropdown = true,
                    index = 2,
                    count = 3
                )
            }

            Spacer(modifier = Modifier.height(SectionSpacing))

            SettingsSection(
                title = stringResource(R.string.settings_personalization_section_color),
                modifier = Modifier.fillMaxWidth()
            ) {
                SettingsRow(
                    title = stringResource(R.string.settings_metadata_editor_dynamic_album_color),
                    subtitle = stringResource(R.string.settings_metadata_editor_dynamic_album_color_subtitle),
                    checked = uiState.metadataEditorDynamicAlbumColor,
                    onCheckedChange = viewModel::setMetadataEditorDynamicAlbumColor,
                    index = 0,
                    count = 1
                )
            }

            Spacer(modifier = Modifier.height(24.dp))
            Spacer(modifier = Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
        }
    }
}
