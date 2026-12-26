package com.voxly.presentation.screens.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.voxly.R
import com.voxly.domain.model.CoverShapeSettings
import com.voxly.domain.model.CoverShapeSlot
import com.voxly.presentation.components.SettingsRow
import com.voxly.presentation.theme.CoverShapeOption

@StringRes
internal fun CoverShapeSlot.labelRes(): Int = when (this) {
    CoverShapeSlot.SONG_LIST -> R.string.settings_cover_shape_song_list
    CoverShapeSlot.METADATA_EDITOR -> R.string.settings_cover_shape_metadata_editor
    CoverShapeSlot.ALBUM_LIST -> R.string.settings_cover_shape_album_list
    CoverShapeSlot.ALBUM_DETAIL -> R.string.settings_cover_shape_album_detail
    CoverShapeSlot.ARTIST_LIST -> R.string.settings_cover_shape_artist_list
    CoverShapeSlot.ARTIST_DETAIL -> R.string.settings_cover_shape_artist_detail
}

/**
 * 六个页面的封面形状入口列表（「封面形状」子页面使用）：每页一行，点击打开
 * 35 个 MaterialShapes 的形状选择器。每行右侧直接显示当前所选形状的预览色块（不显示文字）。
 */
@Composable
fun CoverShapeSettingsSection(
    settings: CoverShapeSettings,
    onPick: (CoverShapeSlot) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        CoverShapeSlot.entries.forEachIndexed { index, slot ->
            val current = CoverShapeOption.fromId(settings[slot])
            SettingsRow(
                title = stringResource(slot.labelRes()),
                index = index,
                count = CoverShapeSlot.entries.size,
                onClick = { onPick(slot) },
                trailing = { CoverShapeSwatch(option = current, size = 28.dp) },
            )
        }
    }
}

/**
 * 单个页面的封面形状选择底部弹层：MaterialShapes 全套 35 个形状的预览网格。
 *
 * 点击某个形状只更新弹层内的「待确认」选择；只有点击**确认**才通过 [onConfirm] 提交最终
 * 形状。下滑/点遮罩/返回/取消均不保存。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CoverShapePickerSheet(
    slot: CoverShapeSlot,
    selectedId: String,
    onConfirm: (CoverShapeOption) -> Unit,
    onDismiss: () -> Unit,
) {
    var pending by remember(selectedId) { mutableStateOf(CoverShapeOption.fromId(selectedId)) }
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp)
        ) {
            Text(
                text = stringResource(
                    R.string.settings_cover_shape_picker_title,
                    stringResource(slot.labelRes())
                ),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(top = 8.dp, bottom = 16.dp)
            )

            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 72.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 340.dp),
                contentPadding = PaddingValues(vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items(CoverShapeOption.entries, key = { it.id }) { option ->
                    CoverShapeTile(
                        option = option,
                        selected = option == pending,
                        onClick = { pending = option },
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.dialog_cancel))
                }
                Button(onClick = { onConfirm(pending) }) {
                    Text(stringResource(R.string.settings_cover_shape_confirm))
                }
            }
        }
    }
}

/**
 * 形状预览块：统一主色实色填充、无描边、无图标，尺寸 36dp。
 * 选中态只用「色块容器 + 标签强调色/字重」表达，不改变形状本身的填充与轮廓。
 */
@Composable
private fun CoverShapeTile(
    option: CoverShapeOption,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val labelColor = if (selected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .selectable(selected = selected, onClick = onClick, role = Role.RadioButton)
            .padding(vertical = 8.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CoverShapeSwatch(option = option, size = 36.dp)
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = option.id,
            style = MaterialTheme.typography.labelSmall,
            color = labelColor,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * 当前形状的静态预览色块：统一主色实色、无描边、无图标。
 * 子页面行尾（28dp）与底部弹层网格（36dp）共用，保证两处对同一形状的呈现一致。
 */
@Composable
private fun CoverShapeSwatch(
    option: CoverShapeOption,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    val shape = option.polygon.toShape()
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(MaterialTheme.colorScheme.primary)
            .semantics { contentDescription = option.id },
    )
}
