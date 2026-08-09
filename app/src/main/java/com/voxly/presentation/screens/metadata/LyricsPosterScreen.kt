package com.voxly.presentation.screens.metadata

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.voxly.R
import com.voxly.domain.model.Lyrics.Companion.parseToLines
import com.voxly.presentation.components.TopBarTheme
import com.voxly.presentation.components.VoxlyScaffold
import com.voxly.presentation.components.VoxlyTopAppBar
import com.voxly.presentation.components.navBarsBottomInset
import com.voxly.presentation.components.lyricsposter.ColorExtractor
import com.voxly.presentation.components.lyricsposter.ColorThemeSelector
import com.voxly.presentation.components.lyricsposter.ExportSettingsSection
import com.voxly.presentation.components.lyricsposter.FontSettingsSection
import com.voxly.presentation.components.lyricsposter.LayoutOptionsSection
import com.voxly.presentation.components.lyricsposter.LyricsPosterCardWithBlurBackground
import com.voxly.presentation.components.lyricsposter.LyricsPosterShare
import com.voxly.presentation.components.lyricsposter.PosterCaptureBox
import com.voxly.presentation.components.lyricsposter.PosterColorTheme
import com.voxly.presentation.components.lyricsposter.PosterStyle
import com.voxly.presentation.components.lyricsposter.ShapeSelector
import com.voxly.presentation.components.lyricsposter.StyleSelector
import com.voxly.presentation.components.lyricsposter.WatermarkToggle
import com.voxly.presentation.components.lyricsposter.rememberPosterCapture
import com.voxly.presentation.viewmodel.LyricsPosterViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 歌词海报生成器 Screen
 *
 * 使用 Compose UI 绘制海报，通过 GraphicsLayer 捕获生成图片
 * 预览和分享使用完全相同的 Compose UI 代码，确保像素级一致
 *
 * 核心设计：
 * 1. 使用 rememberPosterCapture() 创建 GraphicsLayer 捕获器（支持 1x/2x 高清导出）
 * 2. 使用 PosterCaptureBox 包裹海报 Compose UI
 * 3. 预览时显示 Compose UI（实时响应配置变化）
 * 4. 分享时调用 captureAsync() 生成 Bitmap
 *
 * 编辑配置（样式/形状/颜色/字重等）由 LyricsPosterViewModel 持有并持久化，
 * 本屏只做收集与交互（旋转不丢、跨会话记忆）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LyricsPosterScreen(
    filePath: String,
    title: String,
    artist: String,
    album: String,
    lyricsText: String,
    selectedLyricsIndices: List<Int>,
    onNavigateBack: () -> Unit,
    onEditLyrics: () -> Unit,
    viewModel: LyricsPosterViewModel
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // GraphicsLayer 海报捕获器 - 用于预览和导出
    val posterCapture = rememberPosterCapture()

    val albumArtBytes by viewModel.albumArtBytes.collectAsStateWithLifecycle()
    val posterConfig by viewModel.posterConfig.collectAsStateWithLifecycle()
    val selectedTheme by viewModel.selectedTheme.collectAsStateWithLifecycle()
    val customColor by viewModel.customColor.collectAsStateWithLifecycle()

    // Decode album art with size constraint to avoid OOM on large covers.
    // 解码是阻塞 I/O，不能在组合期同步执行（lesson #16）——用 produceState + IO 调度。
    val albumArtBitmap by produceState<Bitmap?>(initialValue = null, albumArtBytes) {
        value = albumArtBytes?.let { bytes ->
            withContext(Dispatchers.Default) { decodeAlbumArt(bytes, maxDimension = 1024) }
        }
    }

    // Parse selected lyrics
    val allLyricsLines = remember(lyricsText) {
        parseToLines(lyricsText)
    }

    val selectedLyrics = remember(selectedLyricsIndices, allLyricsLines) {
        selectedLyricsIndices.mapNotNull { index ->
            allLyricsLines.getOrNull(index)
        }
    }

    var isGenerating by remember { mutableStateOf(false) }
    var isSaving by remember { mutableStateOf(false) }

    // 导出设置（临时 UI 状态，不持久化）
    var exportFormat by remember {
        mutableStateOf(LyricsPosterShare.PosterExportFormat.PNG)
    }
    // 导出分辨率：响应式状态，经参数传入 PosterCaptureBox（draw 内无 snapshot 状态读取）
    var exportScale by remember { mutableStateOf(1f) }

    // Extract colors from album art - using LaunchedEffect for background execution.
    // 配色只依赖封面图本身（与主题无关）：key 在 albumArtBitmap 上一次性提取并缓存，
    // 切主题只切换取色，不重复跑 Palette。
    var posterPalette by remember { mutableStateOf<ColorExtractor.PosterPalette?>(null) }

    LaunchedEffect(albumArtBitmap) {
        val bmp = albumArtBitmap
        posterPalette = if (bmp != null) {
            ColorExtractor.extractPosterPalette(bmp)
        } else {
            null
        }
    }
    val extractedColors = posterPalette?.colors

    // Get background color based on selected theme
    val targetBackgroundColor = remember(selectedTheme, customColor, extractedColors) {
        when (selectedTheme) {
            PosterColorTheme.MUTED -> extractedColors?.backgroundMuted?.let { Color(it) }
                ?: ColorExtractor.colorOptions.first()
            PosterColorTheme.VIBRANT -> extractedColors?.backgroundDominant?.let { Color(it) }
                ?: ColorExtractor.colorOptions.first()
            PosterColorTheme.BLURRED_COVER, PosterColorTheme.GRADIENT ->
                extractedColors?.backgroundDominant?.let { Color(it) }
                ?: Color.DarkGray // 模糊封面和渐变色主题使用提取的主色调作为参考
            PosterColorTheme.CUSTOM -> customColor
        }
    }

    // Animate background color
    val backgroundColor by animateColorAsState(
        targetValue = targetBackgroundColor,
        animationSpec = MaterialTheme.motionScheme.slowEffectsSpec(),
        label = "background_color"
    )

    // Get content color for contrast
    val targetContentColor = remember(selectedTheme, extractedColors) {
        when (selectedTheme) {
            PosterColorTheme.MUTED -> extractedColors?.contentMuted?.let { Color(it) }
                ?: Color.White
            PosterColorTheme.VIBRANT -> extractedColors?.contentDominant?.let { Color(it) }
                ?: Color.White
            PosterColorTheme.BLURRED_COVER, PosterColorTheme.GRADIENT -> Color.White // 模糊封面和渐变色主题固定使用白色文字
            PosterColorTheme.CUSTOM -> ColorExtractor.getContrastingTextColor(customColor)
        }
    }

    // Animate content color
    val contentColor by animateColorAsState(
        targetValue = targetContentColor,
        animationSpec = MaterialTheme.motionScheme.slowEffectsSpec(),
        label = "content_color"
    )

    // Unified config for both preview and share
    // 特殊背景主题（模糊封面、渐变色）需要保留原主题类型
    val unifiedConfig = if (selectedTheme == PosterColorTheme.BLURRED_COVER || selectedTheme == PosterColorTheme.GRADIENT) {
        posterConfig.copy(
            colorTheme = selectedTheme,
            customBackgroundColor = backgroundColor,
            customContentColor = contentColor
        )
    } else {
        posterConfig.copy(
            colorTheme = PosterColorTheme.CUSTOM,
            customBackgroundColor = backgroundColor,
            customContentColor = contentColor
        )
    }

    val exportQuality = if (exportFormat == LyricsPosterShare.PosterExportFormat.JPEG) 90 else 100

    VoxlyScaffold(
        topBar = {
            VoxlyTopAppBar(
                theme = TopBarTheme.Library,
                title = { Text(stringResource(R.string.lyrics_poster_preview)) },
                onBack = onNavigateBack,
                actions = {
                    // Edit lyrics - 返回上一屏重新选择歌词行（返回栈中 LyricsSelector 仍在）
                    IconButton(onClick = onEditLyrics) {
                        Icon(
                            Icons.Default.Edit,
                            contentDescription = "编辑歌词"
                        )
                    }

                    // Save button - 保存到本地相册
                    IconButton(
                        onClick = {
                            if (!isSaving && !isGenerating && selectedLyrics.isNotEmpty() && posterCapture.isReady()) {
                                isSaving = true
                                posterCapture.captureAsync(exportScale) { bitmap ->
                                    bitmap?.let {
                                        LyricsPosterShare.savePosterToGallery(
                                            context, it, title,
                                            format = exportFormat,
                                            quality = exportQuality
                                        ) { uri ->
                                            if (uri != null) {
                                                Toast.makeText(context, "已保存到相册", Toast.LENGTH_SHORT).show()
                                            } else {
                                                Toast.makeText(context, "保存失败", Toast.LENGTH_SHORT).show()
                                            }
                                            isSaving = false
                                        }
                                    } ?: run {
                                        isSaving = false
                                    }
                                }
                            }
                        },
                        enabled = selectedLyrics.isNotEmpty() && !isGenerating && !isSaving && posterCapture.isReady()
                    ) {
                        if (isSaving) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(24.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                Icons.Default.Download,
                                contentDescription = "保存到本地"
                            )
                        }
                    }

                    // Share button in top bar - 使用 GraphicsLayer 捕获 Compose UI
                    IconButton(
                        onClick = {
                            if (!isGenerating && !isSaving && selectedLyrics.isNotEmpty() && posterCapture.isReady()) {
                                isGenerating = true
                                posterCapture.captureAsync(exportScale) { bitmap ->
                                    bitmap?.let {
                                        LyricsPosterShare.sharePoster(
                                            context, it, title,
                                            format = exportFormat,
                                            quality = exportQuality
                                        )
                                    }
                                    isGenerating = false
                                }
                            }
                        },
                        enabled = selectedLyrics.isNotEmpty() && !isGenerating && !isSaving && posterCapture.isReady()
                    ) {
                        if (isGenerating) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(24.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                Icons.Default.Share,
                                contentDescription = stringResource(R.string.share_poster)
                            )
                        }
                    }
                }
            )
        }
    ) { paddingValues ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = paddingValues.calculateTopPadding())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            contentPadding = PaddingValues(bottom = 32.dp + navBarsBottomInset())
        ) {
            // Preview with Compose UI + GraphicsLayer capture
            // 使用 PosterCaptureBox 包裹海报，确保预览和导出像素级一致
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.extraLarge)
                ) {
                    PosterCaptureBox(
                        capture = posterCapture,
                        exportScale = exportScale,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        LyricsPosterCardWithBlurBackground(
                            title = title,
                            artist = artist,
                            album = album,
                            albumArt = albumArtBitmap,
                            lyrics = selectedLyrics,
                            config = unifiedConfig,
                            gradientColors = posterPalette?.gradientColors,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            // Style selector
            item {
                StyleSelector(
                    selectedStyle = posterConfig.style,
                    onStyleSelected = viewModel::setStyle
                )
            }

            // 当前模板支持的设置项（不支持的选项不渲染，避免"设了没效果"）
            // - IMMERSIVE 无封面 → 隐藏封面形状
            // - TYPOGRAPHY / NEON / EDITORIAL 固定设计 → 隐藏颜色主题
            // - IMMERSIVE / COLLAGE 布局固定 → 隐藏歌词对齐
            // - 水印左右仅 CARD / NEON 支持
            val showShapeSelector = posterConfig.style != PosterStyle.IMMERSIVE
            val showColorThemeSelector = posterConfig.style != PosterStyle.TYPOGRAPHY &&
                posterConfig.style != PosterStyle.NEON &&
                posterConfig.style != PosterStyle.EDITORIAL
            val showLyricsAlignment =
                posterConfig.style == PosterStyle.CARD ||
                    posterConfig.style == PosterStyle.TYPOGRAPHY ||
                    posterConfig.style == PosterStyle.NEON ||
                    posterConfig.style == PosterStyle.EDITORIAL
            val showWatermarkPosition =
                posterConfig.style == PosterStyle.CARD || posterConfig.style == PosterStyle.NEON

            // Shape selector
            if (showShapeSelector) {
                item {
                    ShapeSelector(
                        selectedShape = posterConfig.coverShape,
                        onShapeSelected = viewModel::setCoverShape
                    )
                }
            }

            // Color theme selector
            if (showColorThemeSelector) {
                item {
                    ColorThemeSelector(
                        selectedTheme = selectedTheme,
                        customColor = customColor,
                        onThemeSelected = viewModel::setColorTheme,
                        onCustomColorSelected = viewModel::setCustomColor
                    )
                }
            }

            // Font settings
            item {
                FontSettingsSection(
                    fontWeight = posterConfig.fontWeight,
                    fontSizeScale = posterConfig.fontSizeScale,
                    onFontWeightChange = viewModel::setFontWeight,
                    onFontSizeChange = viewModel::setFontSizeScale
                )
            }

            // Layout options
            item {
                LayoutOptionsSection(
                    lyricsAlignment = posterConfig.lyricsAlignment,
                    watermarkPosition = posterConfig.watermarkPosition,
                    lineSpacing = posterConfig.lineSpacingMultiplier,
                    showLyricsAlignment = showLyricsAlignment,
                    showWatermarkPosition = showWatermarkPosition,
                    onAlignmentChange = viewModel::setLyricsAlignment,
                    onWatermarkPositionChange = viewModel::setWatermarkPosition,
                    onLineSpacingChange = viewModel::setLineSpacing
                )
            }

            // Watermark toggle
            item {
                WatermarkToggle(
                    showWatermark = posterConfig.showWatermark,
                    onToggle = viewModel::setShowWatermark
                )
            }

            // Export settings
            item {
                ExportSettingsSection(
                    exportScale = exportScale,
                    exportFormat = exportFormat,
                    onScaleSelected = { scale ->
                        exportScale = scale
                    },
                    onFormatSelected = { format ->
                        exportFormat = format
                    }
                )
            }
        }
    }
}

/**
 * 带尺寸约束的专辑封面解码（避免 OOM）。
 * 阻塞 I/O，调用方必须在后台线程执行。
 */
private fun decodeAlbumArt(bytes: ByteArray, maxDimension: Int): Bitmap? {
    return try {
        val options = BitmapFactory.Options().apply {
            inJustDecodeBounds = true
        }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)

        var inSampleSize = 1
        while (
            options.outWidth / inSampleSize > maxDimension ||
            options.outHeight / inSampleSize > maxDimension
        ) {
            inSampleSize *= 2
        }

        BitmapFactory.decodeByteArray(
            bytes, 0, bytes.size,
            BitmapFactory.Options().apply { this.inSampleSize = inSampleSize }
        )
    } catch (e: Exception) {
        null
    }
}
