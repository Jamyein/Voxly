package com.voxly.presentation.screens.metadata

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.voxly.R
import com.voxly.domain.model.Lyrics.Companion.parseToLines
import com.voxly.presentation.components.TopBarTheme
import com.voxly.presentation.components.VoxlyScaffold
import com.voxly.presentation.components.VoxlyTopAppBar
import com.voxly.presentation.components.lyricsposter.ColorExtractor
import com.voxly.presentation.components.lyricsposter.LyricsPosterShare
import com.voxly.presentation.components.lyricsposter.PosterAspectRatio
import com.voxly.presentation.components.lyricsposter.PosterBackground
import com.voxly.presentation.components.lyricsposter.PosterData
import com.voxly.presentation.components.lyricsposter.PosterScheme
import com.voxly.presentation.components.lyricsposter.PosterStyle
import com.voxly.presentation.components.lyricsposter.render.PosterRenderer
import com.voxly.presentation.components.navBarsBottomInset
import com.voxly.presentation.viewmodel.LyricsPosterViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val SOLID_COLORS = listOf(
    0xFF121218, 0xFF1E2A44, 0xFF3E2723, 0xFFF5F1E8, 0xFF2E3B2E, 0xFF4A2C5A,
).map { it.toInt() }

/**
 * 歌词海报编辑器。
 *
 * 预览和导出共用 [PosterRenderer.draw]：预览画进 Compose Canvas，导出画进固定像素 Bitmap。
 * 不再有 GraphicsLayer 捕获 / 轮询 / 预览与导出像素不一致的问题。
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
    viewModel: LyricsPosterViewModel,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val config by viewModel.posterConfig.collectAsStateWithLifecycle()
    val albumArtBytes by viewModel.albumArtBytes.collectAsStateWithLifecycle()

    // 解码是阻塞 I/O，放后台（lesson #16）。
    val albumArtBitmap by produceState<Bitmap?>(initialValue = null, albumArtBytes) {
        value = albumArtBytes?.let { bytes ->
            withContext(Dispatchers.Default) { decodeAlbumArt(bytes, maxDimension = 1024) }
        }
    }
    // 极小缩略图：渲染器拉伸绘制即得模糊背景，避免每帧真实模糊。
    val coverBlur by produceState<Bitmap?>(initialValue = null, albumArtBitmap) {
        value = albumArtBitmap?.let { bmp ->
            withContext(Dispatchers.Default) { Bitmap.createScaledBitmap(bmp, 48, 48, true) }
        }
    }

    val allLyricsLines = remember(lyricsText) { parseToLines(lyricsText) }
    val selectedLyrics = remember(selectedLyricsIndices, allLyricsLines) {
        selectedLyricsIndices.mapNotNull { allLyricsLines.getOrNull(it) }
    }

    var posterPalette by remember { mutableStateOf<ColorExtractor.PosterPalette?>(null) }
    LaunchedEffect(albumArtBitmap) {
        posterPalette = albumArtBitmap?.let { ColorExtractor.extractPosterPalette(it) }
    }
    val schemes = remember(posterPalette) { PosterScheme.schemes(posterPalette) }
    val colors = schemes[config.colorSchemeIndex.coerceIn(0, schemes.lastIndex)]

    val data = remember(title, artist, album, albumArtBitmap, coverBlur, selectedLyrics) {
        PosterData(title, artist, album, albumArtBitmap, coverBlur, selectedLyrics)
    }

    var isBusy by remember { mutableStateOf(false) }
    var exportFormat by remember { mutableStateOf(LyricsPosterShare.PosterExportFormat.PNG) }

    fun export(then: suspend (Bitmap) -> Unit) {
        scope.launch {
            isBusy = true
            try {
                val bitmap = withContext(Dispatchers.Default) {
                    val ratio = config.aspectRatio
                    val out = Bitmap.createBitmap(ratio.w, ratio.h, Bitmap.Config.ARGB_8888)
                    PosterRenderer.draw(android.graphics.Canvas(out), ratio.w, ratio.h, data, config, colors)
                    out
                }
                then(bitmap)
            } finally {
                isBusy = false
            }
        }
    }

    VoxlyScaffold(
        topBar = {
            VoxlyTopAppBar(
                theme = TopBarTheme.Library,
                title = { Text(stringResource(R.string.lyrics_poster_preview)) },
                onBack = onNavigateBack,
                actions = {
                    IconButton(onClick = onEditLyrics) {
                        Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.poster_v2_edit_lyrics))
                    }
                    IconButton(
                        enabled = selectedLyrics.isNotEmpty() && !isBusy,
                        onClick = {
                            export { bitmap ->
                                val uri = LyricsPosterShare.savePosterToGallery(
                                    context, bitmap, title, exportFormat,
                                    if (exportFormat == LyricsPosterShare.PosterExportFormat.JPEG) 90 else 100,
                                )
                                Toast.makeText(
                                    context,
                                    if (uri != null) R.string.poster_v2_saved else R.string.poster_v2_save_failed,
                                    Toast.LENGTH_SHORT,
                                ).show()
                            }
                        },
                    ) {
                        if (isBusy) {
                            CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Default.Download, contentDescription = stringResource(R.string.poster_v2_saved))
                        }
                    }
                    IconButton(
                        enabled = selectedLyrics.isNotEmpty() && !isBusy,
                        onClick = {
                            export { bitmap ->
                                LyricsPosterShare.sharePoster(
                                    context, bitmap, title, exportFormat,
                                    if (exportFormat == LyricsPosterShare.PosterExportFormat.JPEG) 90 else 100,
                                )
                            }
                        },
                    ) {
                        Icon(Icons.Default.Share, contentDescription = stringResource(R.string.share_poster))
                    }
                },
            )
        },
    ) { paddingValues ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = paddingValues.calculateTopPadding())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(bottom = 32.dp + navBarsBottomInset()),
        ) {
            item {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(config.aspectRatio.ratio)
                        .clip(RoundedCornerShape(20.dp)),
                ) {
                    PosterRenderer.draw(
                        drawContext.canvas.nativeCanvas, size.width.toInt(), size.height.toInt(),
                        data, config, colors,
                    )
                }
            }

            item {
                SettingGroup(stringResource(R.string.poster_v2_style)) {
                    OptionChips(
                        stringResource(R.string.poster_v2_style),
                        PosterStyle.entries,
                        config.style,
                        {
                            when (it) {
                                PosterStyle.IMMERSIVE -> stringResource(R.string.poster_v2_style_immersive)
                                PosterStyle.EDITORIAL -> stringResource(R.string.poster_v2_style_editorial)
                                PosterStyle.FILM -> stringResource(R.string.poster_v2_style_film)
                            }
                        },
                        viewModel::setStyle,
                    )
                }
            }

            item {
                SettingGroup(stringResource(R.string.poster_v2_ratio)) {
                    OptionChips(
                        stringResource(R.string.poster_v2_ratio),
                        PosterAspectRatio.entries,
                        config.aspectRatio,
                        {
                            when (it) {
                                PosterAspectRatio.SQUARE -> stringResource(R.string.poster_v2_ratio_square)
                                PosterAspectRatio.PORTRAIT_4_5 -> stringResource(R.string.poster_v2_ratio_4_5)
                                PosterAspectRatio.PORTRAIT_3_4 -> stringResource(R.string.poster_v2_ratio_3_4)
                            }
                        },
                        viewModel::setAspectRatio,
                    )
                }
            }

            item {
                SettingGroup(stringResource(R.string.poster_v2_background)) {
                    OptionChips(
                        stringResource(R.string.poster_v2_background),
                        PosterBackground.entries,
                        config.background,
                        {
                            when (it) {
                                PosterBackground.COVER_BLUR -> stringResource(R.string.poster_v2_bg_blur)
                                PosterBackground.COVER_GRADIENT -> stringResource(R.string.poster_v2_bg_gradient)
                                PosterBackground.SOLID -> stringResource(R.string.poster_v2_bg_solid)
                            }
                        },
                        viewModel::setBackground,
                    )
                    if (config.background == PosterBackground.SOLID) {
                        Spacer(Modifier.height(12.dp))
                        Text(
                            stringResource(R.string.poster_v2_solid_color),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            SOLID_COLORS.forEach { argb ->
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .background(Color(argb))
                                        .then(
                                            if (config.customBackgroundColor.toArgb() == argb) {
                                                Modifier.border(2.dp, MaterialTheme.colorScheme.primary, CircleShape)
                                            } else Modifier,
                                        )
                                        .clickable { viewModel.setCustomBackgroundColor(Color(argb)) },
                                )
                            }
                        }
                    }
                }
            }

            item {
                SettingGroup(stringResource(R.string.color_scheme)) {
                    Text(
                        stringResource(R.string.poster_v2_scheme_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        schemes.forEachIndexed { index, scheme ->
                            val selected = index == config.colorSchemeIndex
                            Box(
                                modifier = Modifier
                                    .size(width = 62.dp, height = 62.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color(scheme.background))
                                    .then(
                                        if (selected) {
                                            Modifier.border(3.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(14.dp))
                                        } else Modifier,
                                    )
                                    .clickable { viewModel.setColorScheme(index) },
                            ) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .fillMaxWidth()
                                        .height(10.dp)
                                        .background(Color(scheme.accent)),
                                )
                            }
                        }
                    }
                }
            }

            item {
                SettingGroup(stringResource(R.string.poster_v2_more), initiallyExpanded = false) {
                    ToggleRow(
                        stringResource(R.string.poster_v2_decorations),
                        config.decorations,
                        viewModel::setDecorations,
                    )
                    Spacer(Modifier.height(8.dp))
                    ToggleRow(
                        stringResource(R.string.poster_show_watermark),
                        config.showWatermark,
                        viewModel::setShowWatermark,
                    )
                    Spacer(Modifier.height(14.dp))
                    OptionChips(
                        stringResource(R.string.poster_export_format_title),
                        LyricsPosterShare.PosterExportFormat.entries,
                        exportFormat,
                        { it.displayName },
                        { exportFormat = it },
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingGroup(
    title: String,
    initiallyExpanded: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    var expanded by rememberSaveable(title) { mutableStateOf(initiallyExpanded) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
            .padding(14.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Icon(
                if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                contentDescription = null,
            )
        }
        if (expanded) {
            Spacer(Modifier.height(14.dp))
            content()
        }
    }
}

@Composable
private fun <T> OptionChips(
    label: String,
    options: List<T>,
    selected: T,
    labelOf: @Composable (T) -> String,
    onSelect: (T) -> Unit,
) {
    Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { option ->
            val active = option == selected
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
                    .clickable { onSelect(option) }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            ) {
                Text(
                    labelOf(option),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onChange(!checked) },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = null)
    }
}

/** 带尺寸约束的专辑封面解码（避免 OOM）；阻塞 I/O，调用方在后台线程执行。 */
private fun decodeAlbumArt(bytes: ByteArray, maxDimension: Int): Bitmap? = try {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    var sample = 1
    while (bounds.outWidth / sample > maxDimension || bounds.outHeight / sample > maxDimension) {
        sample *= 2
    }
    BitmapFactory.decodeByteArray(
        bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample },
    )
} catch (e: Exception) {
    null
}
