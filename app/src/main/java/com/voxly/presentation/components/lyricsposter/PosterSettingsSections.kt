@file:OptIn(ExperimentalMaterial3Api::class)

package com.voxly.presentation.components.lyricsposter

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import com.voxly.R
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/**
 * 歌词海报设置区块（从 LyricsPosterScreen 拆出，保持 Screen 专注预览/操作）。
 * 所有区块均为内部组件，仅供海报编辑屏使用。
 */

/**
 * 海报风格选择器（带迷你缩略图预览）。
 */
@Composable
internal fun StyleSelector(
    selectedStyle: PosterStyle,
    onStyleSelected: (PosterStyle) -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.medium
    ) {
        Column(
            modifier = Modifier.padding(16.dp)
        ) {
            Text(
                text = stringResource(R.string.poster_style_title),
                style = MaterialTheme.typography.titleMedium
            )

            Spacer(modifier = Modifier.height(12.dp))

            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(vertical = 4.dp)
            ) {
                items(PosterStyle.entries) { style ->
                    StyleOptionCard(
                        style = style,
                        isSelected = selectedStyle == style,
                        onClick = { onStyleSelected(style) }
                    )
                }
            }
        }
    }
}

@Composable
private fun StyleOptionCard(
    style: PosterStyle,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .border(
                width = if (isSelected) 2.dp else 1.dp,
                color = if (isSelected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.outlineVariant,
                shape = RoundedCornerShape(12.dp)
            )
            .clickable(onClick = onClick)
            .padding(8.dp)
    ) {
        StyleThumbnail(
            style = style,
            modifier = Modifier.size(72.dp, 48.dp)
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = stringResource(style.displayNameRes),
            style = MaterialTheme.typography.labelSmall,
            color = if (isSelected) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private val PosterStyle.displayNameRes: Int
    get() = when (this) {
        PosterStyle.CARD -> R.string.poster_style_card
        PosterStyle.IMMERSIVE -> R.string.poster_style_immersive
        PosterStyle.TYPOGRAPHY -> R.string.poster_style_typography
        PosterStyle.COLLAGE -> R.string.poster_style_collage
        PosterStyle.NEON -> R.string.poster_style_neon
        PosterStyle.EDITORIAL -> R.string.poster_style_editorial
    }

/**
 * 每种模板的迷你布局示意（静态示意，非真实海报）。
 */
@Composable
private fun StyleThumbnail(
    style: PosterStyle,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier.clip(RoundedCornerShape(8.dp))) {
        when (style) {
            PosterStyle.CARD -> {
                // 深蓝紫底 + 左上封面 + 文字行 + 底部水印线
                Box(Modifier.fillMaxSize().background(Color(0xFF1A1A2E)))
                Box(
                    Modifier
                        .padding(start = 5.dp, top = 5.dp)
                        .size(16.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(Brush.linearGradient(listOf(Color(0xFF667EEA), Color(0xFF764BA2))))
                )
                Column(
                    modifier = Modifier.padding(start = 26.dp, top = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Box(Modifier.width(28.dp).height(3.dp).background(Color.White.copy(alpha = 0.9f)))
                    Box(Modifier.width(20.dp).height(3.dp).background(Color.White.copy(alpha = 0.45f)))
                }
                Box(
                    Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 5.dp, bottom = 5.dp)
                        .width(16.dp)
                        .height(2.dp)
                        .background(Color.White.copy(alpha = 0.25f))
                )
            }

            PosterStyle.IMMERSIVE -> {
                // 深色渐变 + 居中歌词 + 底部装饰线
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(listOf(Color(0xFF1A3A4A), Color(0xFF0D1B2A)))
                    )
                )
                Column(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Box(Modifier.fillMaxWidth(0.7f).height(3.dp).background(Color.White.copy(alpha = 0.9f)))
                    Spacer(modifier = Modifier.height(4.dp))
                    Box(Modifier.fillMaxWidth(0.45f).height(3.dp).background(Color.White.copy(alpha = 0.6f)))
                }
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 4.dp)
                        .width(22.dp)
                        .height(2.dp)
                        .background(Color.White.copy(alpha = 0.3f))
                )
            }

            PosterStyle.TYPOGRAPHY -> {
                // 暖白底 + 标题/红色下划线/斜体歌词 + 右上角印章
                Box(Modifier.fillMaxSize().background(Color(0xFFFAF8F5)))
                Box(
                    Modifier
                        .padding(start = 5.dp, top = 5.dp)
                        .width(20.dp)
                        .height(3.dp)
                        .background(Color(0xFF1A1A2E))
                )
                Box(
                    Modifier
                        .padding(start = 5.dp, top = 10.dp)
                        .width(10.dp)
                        .height(2.dp)
                        .background(Color(0xFFC0392B))
                )
                Column(
                    modifier = Modifier.padding(start = 5.dp, top = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Box(Modifier.width(22.dp).height(2.dp).background(Color(0xFF34495E).copy(alpha = 0.6f)))
                    Box(Modifier.width(16.dp).height(2.dp).background(Color(0xFF34495E).copy(alpha = 0.4f)))
                }
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(5.dp)
                        .size(12.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(Color(0xFF667EEA))
                )
            }

            PosterStyle.COLLAGE -> {
                // 蓝紫渐变 + 顶部大字块 + 旋转封面 + 右侧歌词
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(listOf(Color(0xFF1E3C72), Color(0xFF2A5298), Color(0xFF7E8BA3)))
                    )
                )
                Box(
                    Modifier
                        .padding(start = 6.dp, top = 6.dp)
                        .width(24.dp)
                        .height(3.dp)
                        .background(Color.White)
                )
                Box(
                    Modifier
                        .padding(start = 6.dp, top = 11.dp)
                        .width(18.dp)
                        .height(3.dp)
                        .background(Color.White.copy(alpha = 0.85f))
                )
                Box(
                    Modifier
                        .padding(start = 6.dp, top = 18.dp)
                        .size(14.dp)
                        .graphicsLayer { rotationZ = -8f }
                        .clip(RoundedCornerShape(3.dp))
                        .background(Brush.linearGradient(listOf(Color(0xFF667EEA), Color(0xFF764BA2))))
                )
                Column(
                    modifier = Modifier.padding(start = 26.dp, top = 19.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Box(Modifier.width(14.dp).height(2.dp).background(Color.White.copy(alpha = 0.8f)))
                    Box(Modifier.width(10.dp).height(2.dp).background(Color.White.copy(alpha = 0.55f)))
                }
            }

            PosterStyle.NEON -> {
                // 近黑底 + 中央渐变文字（霓虹）+ 底部辉光条
                Box(Modifier.fillMaxSize().background(Color(0xFF0A0A12)))
                Column(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Box(Modifier.fillMaxWidth(0.7f).height(4.dp).background(Brush.horizontalGradient(listOf(Color(0xFF22D3EE), Color(0xFFA855F7)))))
                    Spacer(modifier = Modifier.height(4.dp))
                    Box(Modifier.fillMaxWidth(0.45f).height(3.dp).background(Color.White.copy(alpha = 0.75f)))
                }
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 4.dp)
                        .width(22.dp)
                        .height(2.dp)
                        .background(Color(0xFF22D3EE).copy(alpha = 0.6f))
                )
            }

            PosterStyle.EDITORIAL -> {
                // 顶部出血封面带 + 大标题 + 规则线 + 分栏歌词
                Box(Modifier.fillMaxSize().background(Color(0xFFF7F5F0)))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(20.dp)
                        .background(Brush.horizontalGradient(listOf(Color(0xFF1E3C72), Color(0xFF7E8BA3))))
                )
                Box(
                    Modifier
                        .padding(start = 6.dp, top = 25.dp)
                        .width(30.dp)
                        .height(4.dp)
                        .background(Color(0xFF1A1A2E))
                )
                Box(
                    Modifier
                        .padding(start = 6.dp, top = 33.dp)
                        .width(36.dp)
                        .height(1.dp)
                        .background(Color(0xFFC0392B))
                )
                Column(
                    modifier = Modifier.padding(start = 6.dp, top = 37.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Box(Modifier.width(18.dp).height(2.dp).background(Color(0xFF2C3E50)))
                    Box(Modifier.width(14.dp).height(2.dp).background(Color(0xFF2C3E50).copy(alpha = 0.6f)))
                }
            }
        }
    }
}

/**
 * 形状选择器
 */
@Composable
internal fun ShapeSelector(
    selectedShape: PosterShape,
    onShapeSelected: (PosterShape) -> Unit
) {
    val standardShapes = PosterShape.standardShapes()
    val expressiveShapes = PosterShape.expressiveShapes()

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.medium
    ) {
        Column(
            modifier = Modifier.padding(16.dp)
        ) {
            Text(
                text = stringResource(R.string.poster_shape_title),
                style = MaterialTheme.typography.titleMedium
            )

            Spacer(modifier = Modifier.height(12.dp))

            Text(
                text = stringResource(R.string.poster_shape_standard),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 8.dp)
            ) {
                items(standardShapes, key = { it }) { shape ->
                    ShapeChip(
                        shape = shape,
                        isSelected = selectedShape == shape,
                        onClick = { onShapeSelected(shape) }
                    )
                }
            }

            Surface(
                color = MaterialTheme.colorScheme.outlineVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .padding(vertical = 8.dp)
            ) {}

            Text(
                text = stringResource(R.string.poster_shape_creative),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 8.dp)
            ) {
                items(expressiveShapes, key = { it }) { shape ->
                    ShapeChip(
                        shape = shape,
                        isSelected = selectedShape == shape,
                        onClick = { onShapeSelected(shape) }
                    )
                }
            }
        }
    }
}

@Composable
private fun ShapeChip(
    shape: PosterShape,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    FilterChip(
        selected = isSelected,
        onClick = onClick,
        label = { Text(stringResource(shape.getDisplayNameRes())) },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
        )
    )
}

@Composable
internal fun ColorThemeSelector(
    selectedTheme: PosterColorTheme,
    customColor: Color,
    onThemeSelected: (PosterColorTheme) -> Unit,
    onCustomColorSelected: (Color) -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.medium
    ) {
        Column(
            modifier = Modifier.padding(16.dp)
        ) {
            Text(
                text = stringResource(R.string.poster_theme_title),
                style = MaterialTheme.typography.titleMedium
            )

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = selectedTheme == PosterColorTheme.MUTED,
                    onClick = { onThemeSelected(PosterColorTheme.MUTED) },
                    label = { Text(stringResource(R.string.poster_theme_muted)) }
                )

                FilterChip(
                    selected = selectedTheme == PosterColorTheme.VIBRANT,
                    onClick = { onThemeSelected(PosterColorTheme.VIBRANT) },
                    label = { Text(stringResource(R.string.poster_theme_vibrant)) }
                )

                FilterChip(
                    selected = selectedTheme == PosterColorTheme.BLURRED_COVER,
                    onClick = { onThemeSelected(PosterColorTheme.BLURRED_COVER) },
                    label = { Text(stringResource(R.string.poster_theme_blurred)) }
                )

                FilterChip(
                    selected = selectedTheme == PosterColorTheme.GRADIENT,
                    onClick = { onThemeSelected(PosterColorTheme.GRADIENT) },
                    label = { Text(stringResource(R.string.poster_theme_gradient)) }
                )

                FilterChip(
                    selected = selectedTheme == PosterColorTheme.CUSTOM,
                    onClick = { onThemeSelected(PosterColorTheme.CUSTOM) },
                    label = { Text(stringResource(R.string.poster_theme_custom)) }
                )
            }

            if (selectedTheme == PosterColorTheme.CUSTOM) {
                Spacer(modifier = Modifier.height(12.dp))

                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(ColorExtractor.colorOptions, key = { it.value.toString() }) { color ->
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(color)
                                .border(
                                    width = if (customColor == color) 3.dp else 0.dp,
                                    color = MaterialTheme.colorScheme.primary,
                                    shape = CircleShape
                                )
                                .clickable { onCustomColorSelected(color) },
                            contentAlignment = Alignment.Center
                        ) {
                            if (customColor == color) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = null,
                                    tint = if (ColorExtractor.isDarkColor(color)) Color.White else Color.Black,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun FontSettingsSection(
    fontWeight: PosterFontWeight,
    fontSizeScale: Float,
    onFontWeightChange: (PosterFontWeight) -> Unit,
    onFontSizeChange: (Float) -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.medium
    ) {
        Column(
            modifier = Modifier.padding(16.dp)
        ) {
            Text(
                text = stringResource(R.string.poster_font_title),
                style = MaterialTheme.typography.titleMedium
            )

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = fontWeight == PosterFontWeight.REGULAR,
                    onClick = { onFontWeightChange(PosterFontWeight.REGULAR) },
                    label = { Text(stringResource(R.string.poster_font_regular)) }
                )

                FilterChip(
                    selected = fontWeight == PosterFontWeight.BOLD,
                    onClick = { onFontWeightChange(PosterFontWeight.BOLD) },
                    label = { Text(stringResource(R.string.poster_font_bold)) }
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = stringResource(R.string.poster_font_size_title),
                style = MaterialTheme.typography.labelMedium
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.poster_font_size_small),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.width(32.dp)
                )

                Slider(
                    value = fontSizeScale,
                    onValueChange = onFontSizeChange,
                    valueRange = 0.7f..1.3f,
                    modifier = Modifier.weight(1f)
                )

                Text(
                    text = stringResource(R.string.poster_font_size_large),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.width(32.dp),
                    textAlign = TextAlign.End
                )
            }
        }
    }
}

@Composable
internal fun LayoutOptionsSection(
    lyricsAlignment: LyricsAlignment,
    watermarkPosition: WatermarkPosition,
    lineSpacing: Float,
    showLyricsAlignment: Boolean = true,
    showWatermarkPosition: Boolean = true,
    onAlignmentChange: (LyricsAlignment) -> Unit,
    onWatermarkPositionChange: (WatermarkPosition) -> Unit,
    onLineSpacingChange: (Float) -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.medium
    ) {
        Column(
            modifier = Modifier.padding(16.dp)
        ) {
            Text(
                text = stringResource(R.string.poster_layout_title),
                style = MaterialTheme.typography.titleMedium
            )

            Spacer(modifier = Modifier.height(12.dp))

            if (showLyricsAlignment) {
                Text(
                    text = stringResource(R.string.poster_align_title),
                    style = MaterialTheme.typography.labelMedium
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(vertical = 8.dp)
                ) {
                    FilterChip(
                        selected = lyricsAlignment == LyricsAlignment.START,
                        onClick = { onAlignmentChange(LyricsAlignment.START) },
                        label = { Text(stringResource(R.string.poster_align_start)) }
                    )

                    FilterChip(
                        selected = lyricsAlignment == LyricsAlignment.CENTER,
                        onClick = { onAlignmentChange(LyricsAlignment.CENTER) },
                        label = { Text(stringResource(R.string.poster_align_center)) }
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))
            }

            if (showWatermarkPosition) {
                Text(
                    text = stringResource(R.string.poster_watermark_title),
                    style = MaterialTheme.typography.labelMedium
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(vertical = 8.dp)
                ) {
                    FilterChip(
                        selected = watermarkPosition == WatermarkPosition.START,
                        onClick = { onWatermarkPositionChange(WatermarkPosition.START) },
                        label = { Text(stringResource(R.string.poster_watermark_left)) }
                    )

                    FilterChip(
                        selected = watermarkPosition == WatermarkPosition.END,
                        onClick = { onWatermarkPositionChange(WatermarkPosition.END) },
                        label = { Text(stringResource(R.string.poster_watermark_right)) }
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))
            }

            Text(
                text = stringResource(R.string.poster_spacing_title),
                style = MaterialTheme.typography.labelMedium
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.poster_spacing_tight),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.width(48.dp)
                )

                Slider(
                    value = lineSpacing,
                    onValueChange = onLineSpacingChange,
                    valueRange = 1.2f..1.6f,
                    modifier = Modifier.weight(1f)
                )

                Text(
                    text = stringResource(R.string.poster_spacing_relaxed),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.width(48.dp),
                    textAlign = TextAlign.End
                )
            }
        }
    }
}

@Composable
internal fun WatermarkToggle(
    showWatermark: Boolean,
    onToggle: (Boolean) -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.medium
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.poster_show_watermark),
                style = MaterialTheme.typography.titleMedium
            )

            Switch(
                checked = showWatermark,
                onCheckedChange = onToggle
            )
        }
    }
}

/**
 * 导出设置：尺寸（1x/2x 高清）+ 格式（PNG/JPEG）。
 */
@Composable
internal fun ExportSettingsSection(
    exportScale: Float,
    exportFormat: LyricsPosterShare.PosterExportFormat,
    onScaleSelected: (Float) -> Unit,
    onFormatSelected: (LyricsPosterShare.PosterExportFormat) -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.medium
    ) {
        Column(
            modifier = Modifier.padding(16.dp)
        ) {
            Text(
                text = stringResource(R.string.poster_export_title),
                style = MaterialTheme.typography.titleMedium
            )

            Spacer(modifier = Modifier.height(12.dp))

            Text(
                text = stringResource(R.string.poster_export_size_title),
                style = MaterialTheme.typography.labelMedium
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(vertical = 8.dp)
            ) {
                FilterChip(
                    selected = exportScale == 1f,
                    onClick = { onScaleSelected(1f) },
                    label = { Text(stringResource(R.string.poster_export_size_original)) }
                )

                FilterChip(
                    selected = exportScale == 2f,
                    onClick = { onScaleSelected(2f) },
                    label = { Text(stringResource(R.string.poster_export_size_hd)) }
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = stringResource(R.string.poster_export_format_title),
                style = MaterialTheme.typography.labelMedium
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(vertical = 8.dp)
            ) {
                LyricsPosterShare.PosterExportFormat.entries.forEach { format ->
                    FilterChip(
                        selected = exportFormat == format,
                        onClick = { onFormatSelected(format) },
                        label = { Text(format.displayName) }
                    )
                }
            }
        }
    }
}
