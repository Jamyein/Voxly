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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
 * 全屏沉浸式歌词海报模板（响应式）
 *
 * 设计：电影感叙事
 * - 背景契约：CUSTOM → 主色实色；BLURRED/GRADIENT → 透出外层模糊/渐变
 * - 径向光晕 + 上下暗角遮罩
 * - 顶部：封面小卡（形状跟随用户选择）+ 专辑名小标 + 曲名
 * - 歌词居中（自适应行数），引号装饰
 * - 底部：字幕式两行信息（曲名 / 艺术家 · 专辑）+ 水印
 */
@Composable
fun LyricsPosterCardImmersive(
    title: String,
    artist: String,
    album: String,
    albumArt: Bitmap?,
    lyrics: List<String>,
    config: PosterConfig,
    modifier: Modifier = Modifier
) {
    // 背景契约：CUSTOM（Screen 的 unifiedConfig 会把 柔和/鲜艳/自定义 统一为 CUSTOM + 主色）→ 实色背景；
    // BLURRED_COVER / GRADIENT → 透明，由外层 LyricsPosterCardWithBlurBackground 的模糊/渐变背景透出
    val backgroundColor: Color? = when (config.colorTheme) {
        PosterColorTheme.CUSTOM -> config.customBackgroundColor
        else -> null
    }

    val contentColor = if (config.enableAutoTextColor) {
        // 透明背景（模糊/渐变主题）下有暗角遮罩与光晕，按深色底处理用白色文字
        ColorExtractor.getContrastingTextColor(backgroundColor ?: Color(0xFF0D1B2A))
    } else {
        config.customContentColor ?: Color.White
    }
    val lyricWeight = if (config.fontWeight == PosterFontWeight.BOLD) FontWeight.Bold else FontWeight.Normal
    // 主题色派生：光晕/胶囊标签跟随"颜色主题"
    val themeColors = PosterThemeColors.from(backgroundColor)

    BoxWithConstraints(modifier = modifier) {
        val sizing = rememberPosterSizing()
        val density = LocalDensity.current

        val padding = sizing.d(40.dp)
        val topGap = sizing.d(20.dp)
        val bottomGap = sizing.d(20.dp)
        val lyricSpacing = sizing.d(18.dp)
        val lyricDivider = sizing.d(1.dp)
        val lyricLineHeight = (36f * sizing.scale * config.lineSpacingMultiplier).sp

        val lyricStyle = TextStyle(
            fontSize = sizing.s(26f),
            fontWeight = lyricWeight,
            color = contentColor,
            lineHeight = lyricLineHeight,
            textAlign = TextAlign.Center
        )

        Box(modifier = Modifier.fillMaxWidth()) {
            // 背景层：实色（其他主题）或透出外层背景（模糊/渐变主题）
            if (backgroundColor != null) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(backgroundColor)
                )
            }

            // 径向光晕层（主题色派生，跟随"颜色主题"）
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                themeColors.glow.copy(alpha = 0.4f),
                                themeColors.glow.copy(alpha = 0.25f),
                                Color.Transparent
                            ),
                            radius = with(density) { sizing.width.toPx() * 1.2f }
                        )
                    )
            )

            // 暗角遮罩层
            Box(
                modifier = Modifier.matchParentSize()
            ) {
                // 顶部渐变
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(sizing.d(120.dp))
                        .background(
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    Color.Black.copy(alpha = 0.4f),
                                    Color.Transparent
                                )
                            )
                        )
                )

                // 底部渐变
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(sizing.d(250.dp))
                        .align(Alignment.BottomCenter)
                        .background(
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    Color.Black.copy(alpha = 0.7f)
                                )
                            )
                        )
                )
            }

            // 内容层
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(padding),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // 顶部：封面小卡 + 专辑/曲名 + NOW PLAYING 标签
                Box(
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (albumArt != null) {
                            PosterCoverArt(
                                albumArt = albumArt.asImageBitmap(),
                                shape = config.coverShape,
                                size = sizing.d(56.dp),
                                shadowElevation = sizing.d(4.dp)
                            )
                            Spacer(modifier = Modifier.width(sizing.d(16.dp)))
                        }

                        Column(
                            horizontalAlignment = Alignment.Start,
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = sizing.d(86.dp))
                        ) {
                            PosterAlbumOverline(
                                album = album,
                                color = contentColor.copy(alpha = 0.5f),
                                sizing = sizing
                            )
                            Text(
                                text = title,
                                fontSize = sizing.s(18f),
                                fontWeight = FontWeight.Bold,
                                color = contentColor,
                                maxLines = 1
                            )
                        }
                    }

                    // NOW PLAYING 胶囊（主题色底）
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .clip(RoundedCornerShape(sizing.d(100.dp)))
                            .background(themeColors.accent.copy(alpha = 0.9f))
                            .padding(
                                horizontal = sizing.d(10.dp),
                                vertical = sizing.d(4.dp)
                            )
                    ) {
                        Text(
                            text = "NOW PLAYING",
                            fontSize = sizing.s(9f),
                            fontWeight = FontWeight.Bold,
                            color = ColorExtractor.getContrastingTextColor(themeColors.accent),
                            letterSpacing = sizing.s(1.5f)
                        )
                    }
                }

                // 顶部间隔（内容自适应高度时的呼吸感）
                Spacer(modifier = Modifier.height(topGap))

                // 歌词区域：绝对主角（完整显示所有选中行）
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    // 开场引号
                    Text(
                        text = "❝",
                        fontSize = sizing.s(80f),
                        fontWeight = FontWeight.Light,
                        color = contentColor.copy(alpha = 0.12f),
                        modifier = Modifier.padding(bottom = sizing.d(20.dp))
                    )

                    // 歌词（行间细分隔线）
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(lyricSpacing)
                    ) {
                        lyrics.forEachIndexed { index, line ->
                            if (index > 0) {
                                Box(
                                    modifier = Modifier
                                        .width(sizing.d(48.dp))
                                        .height(lyricDivider)
                                        .background(contentColor.copy(alpha = 0.08f))
                                )
                            }
                            Text(
                                text = line,
                                style = lyricStyle,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }

                    // 结束引号
                    Text(
                        text = "❞",
                        fontSize = sizing.s(80f),
                        fontWeight = FontWeight.Light,
                        color = contentColor.copy(alpha = 0.12f),
                        modifier = Modifier.padding(top = sizing.d(20.dp), bottom = sizing.d(20.dp))
                    )
                }

                // 底部间隔
                Spacer(modifier = Modifier.height(bottomGap))

                // 底部：字幕式信息（半透明信息胶囊）
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(sizing.d(8.dp))
                ) {
                    // 装饰线
                    Box(
                        modifier = Modifier
                            .width(sizing.d(60.dp))
                            .height(sizing.d(2.dp))
                            .background(contentColor.copy(alpha = 0.25f))
                    )

                    // 半透明信息胶囊
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(sizing.d(100.dp)))
                            .background(Color.Black.copy(alpha = 0.28f))
                            .padding(
                                horizontal = sizing.d(24.dp),
                                vertical = sizing.d(12.dp)
                            )
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(sizing.d(4.dp))
                        ) {
                            // 曲名
                            Text(
                                text = title,
                                fontSize = sizing.s(18f),
                                fontWeight = FontWeight.Bold,
                                color = contentColor.copy(alpha = 0.9f),
                                maxLines = 1
                            )

                            // 艺术家 · 专辑
                            Text(
                                text = listOf(artist, album)
                                    .filter { it.isNotBlank() }
                                    .joinToString(" · "),
                                fontSize = sizing.s(13f),
                                fontWeight = FontWeight.Medium,
                                color = contentColor.copy(alpha = 0.5f),
                                maxLines = 1
                            )
                        }
                    }

                    // 水印
                    if (config.showWatermark) {
                        Text(
                            text = "VOXLY · LYRICS POSTER",
                            fontSize = sizing.s(12f),
                            fontWeight = FontWeight.Medium,
                            color = contentColor.copy(alpha = 0.3f),
                            letterSpacing = sizing.s(1f)
                        )
                    }
                }
            }
        }
    }
}
