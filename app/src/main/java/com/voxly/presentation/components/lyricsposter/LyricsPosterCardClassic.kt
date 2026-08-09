@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.voxly.presentation.components.lyricsposter

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 经典卡片风格歌词海报
 *
 * 设计：精致专辑卡（响应式）
 * - 背景：主题色（或模糊/渐变主题下透出外层）+ 主色径向光晕增加深度
 * - 头部：封面（形状跟随用户选择）+ 专辑名小标 + 标题 + 艺术家
 * - 歌词：自适应行数（含 softWrap 视觉行），字号/间距随画布宽度缩放
 * - 底部：装饰线 + 水印（保持简洁文字）
 */
@Composable
fun LyricsPosterCardClassic(
    title: String,
    artist: String,
    album: String,
    albumArt: Bitmap?,
    lyrics: List<String>,
    config: PosterConfig,
    modifier: Modifier = Modifier
) {
    val backgroundColor: Color? = when (config.colorTheme) {
        PosterColorTheme.CUSTOM -> config.customBackgroundColor ?: Color(0xFF1A1A2E)
        // BLURRED_COVER / GRADIENT：背景由外层 LyricsPosterCardWithBlurBackground 绘制，这里透出
        else -> null
    }

    val contentColor = if (config.enableAutoTextColor) {
        calculateContrastColor(backgroundColor ?: Color(0xFF1A1A2E))
    } else {
        config.customContentColor ?: Color.White
    }

    val titleWeight = if (config.fontWeight == PosterFontWeight.BOLD) FontWeight.Bold else FontWeight.Normal
    val lyricWeight = if (config.fontWeight == PosterFontWeight.BOLD) FontWeight.SemiBold else FontWeight.Normal
    val isLyricsCentered = config.lyricsAlignment == LyricsAlignment.CENTER
    val watermarkArrangement =
        if (config.watermarkPosition == WatermarkPosition.END) Arrangement.End else Arrangement.Start
    // 主题色派生：光晕/描边/强调色跟随"颜色主题"设置
    val themeColors = PosterThemeColors.from(backgroundColor)

    BoxWithConstraints(modifier = modifier) {
        val sizing = rememberPosterSizing()
        val density = LocalDensity.current

        val padding = sizing.d(32.dp)
        val coverSize = sizing.d(130.dp)
        val headerSpacer = sizing.d(32.dp)
        val lyricSpacing = sizing.d(10.dp)
        val lyricDivider = sizing.d(1.dp)
        val lyricLineHeight = (32f * sizing.scale * config.lineSpacingMultiplier).sp
        val bottomSpacer = sizing.d(24.dp)

        val lyricStyle = TextStyle(
            fontSize = sizing.s(20f),
            fontWeight = lyricWeight,
            color = contentColor.copy(alpha = 0.85f),
            lineHeight = lyricLineHeight,
            textAlign = if (isLyricsCentered) TextAlign.Center else TextAlign.Start
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(backgroundColor ?: Color.Transparent)
                .padding(padding)
        ) {
            // 对角同色系微渐变：深→浅增加体积感
            if (backgroundColor != null) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(
                            brush = Brush.linearGradient(
                                colors = listOf(
                                    Color.White.copy(alpha = 0.06f),
                                    Color.Transparent,
                                    Color.Black.copy(alpha = 0.08f)
                                )
                            )
                        )
                )
            }

            // 主题色径向光晕（跟随"颜色主题"）
            if (backgroundColor != null) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    themeColors.glow.copy(alpha = 0.32f),
                                    Color.Transparent
                                ),
                                center = Offset(0.85f, 0.08f),
                                radius = with(density) { sizing.width.toPx() * 0.85f }
                            )
                        )
                )
            }

            Column {
                // 头部：封面 + 专辑/标题/艺术家
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Start,
                    verticalAlignment = Alignment.Top
                ) {
                    PosterCoverArt(
                        albumArt = albumArt?.asImageBitmap(),
                        shape = config.coverShape,
                        size = coverSize,
                        borderBrush = Brush.linearGradient(
                            listOf(themeColors.accent, themeColors.accentSoft)
                        ),
                        borderWidth = sizing.d(1.5.dp),
                        modifier = Modifier
                    )

                    Spacer(modifier = Modifier.width(sizing.d(24.dp)))

                    Column(
                        verticalArrangement = Arrangement.Top,
                        modifier = Modifier.weight(1f)
                    ) {
                        PosterAlbumOverline(
                            album = album,
                            color = contentColor.copy(alpha = 0.5f),
                            sizing = sizing
                        )

                        Spacer(modifier = Modifier.height(sizing.d(4.dp)))

                        Text(
                            text = title,
                            fontSize = sizing.s(30f),
                            fontWeight = titleWeight,
                            color = contentColor,
                            maxLines = 2,
                            lineHeight = sizing.s(36f),
                            letterSpacing = sizing.s(-0.5f)
                        )

                        Spacer(modifier = Modifier.height(sizing.d(6.dp)))

                        // 艺术家：主色圆点节奏点 + 文字
                        Row(
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(sizing.d(6.dp))
                                    .clip(CircleShape)
                                    .background(themeColors.accent.copy(alpha = 0.7f))
                            )
                            Spacer(modifier = Modifier.width(sizing.d(6.dp)))
                            Text(
                                text = artist,
                                fontSize = sizing.s(14f),
                                fontWeight = FontWeight.Medium,
                                color = contentColor.copy(alpha = 0.5f),
                                maxLines = 1
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(headerSpacer))

                // 歌词区域（完整显示所有选中行，行间细分隔线增强节奏）
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = if (isLyricsCentered) Alignment.CenterHorizontally else Alignment.Start,
                    verticalArrangement = Arrangement.spacedBy(lyricSpacing)
                ) {
                    lyrics.forEachIndexed { index, line ->
                        if (index > 0) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(lyricDivider)
                                    .background(contentColor.copy(alpha = 0.06f))
                            )
                        }
                        Text(
                            text = line,
                            style = lyricStyle,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                Spacer(modifier = Modifier.height(bottomSpacer))

                // 水印（底部）：主题色强调线 + 文字
                if (config.showWatermark) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = watermarkArrangement,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Box(
                            modifier = Modifier
                                .width(sizing.d(40.dp))
                                .height(sizing.d(2.dp))
                                .background(themeColors.accent.copy(alpha = 0.5f))
                        )

                        Spacer(modifier = Modifier.width(sizing.d(12.dp)))

                        Text(
                            text = "Voxly · Lyrics Poster",
                            fontSize = sizing.s(14f),
                            fontWeight = FontWeight.Medium,
                            color = contentColor.copy(alpha = 0.35f)
                        )
                    }

                    Spacer(modifier = Modifier.height(sizing.d(12.dp)))

                    // 底部主色渐变细线收尾
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(sizing.d(2.dp))
                            .background(
                                Brush.horizontalGradient(
                                    listOf(
                                        themeColors.accent.copy(alpha = 0.5f),
                                        themeColors.accent.copy(alpha = 0f)
                                    )
                                )
                            )
                    )
                }
            }
        }
    }
}

private fun calculateContrastColor(backgroundColor: Color): Color {
    val luminance = 0.299 * backgroundColor.red +
        0.587 * backgroundColor.green +
        0.114 * backgroundColor.blue
    return if (luminance > 0.5f) Color.Black else Color.White
}
