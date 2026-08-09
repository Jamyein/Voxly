@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.voxly.presentation.components.lyricsposter

import android.graphics.Bitmap
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 霓虹歌词海报模板
 *
 * 设计：夜店/电子风
 * - 近黑底 + 青色径向微光
 * - 封面带霓虹辉光边框（ambient/spot 彩色阴影）
 * - 标题用青→紫渐变文字
 * - 歌词白色（自适应行数），底部水印
 *
 * 颜色主题设置对本模板无效（霓虹的深底 + 渐变色即其设计语言），UI 层已隐藏该选项。
 */
@Composable
fun LyricsPosterCardNeon(
    title: String,
    artist: String,
    album: String,
    albumArt: Bitmap?,
    lyrics: List<String>,
    config: PosterConfig,
    modifier: Modifier = Modifier
) {
    val bgDark = Color(0xFF0A0A12)
    val neonCyan = Color(0xFF22D3EE)
    val neonMagenta = Color(0xFFA855F7)
    val titleGradient = Brush.linearGradient(listOf(neonCyan, neonMagenta))
    val isTransparentBg =
        config.colorTheme == PosterColorTheme.BLURRED_COVER || config.colorTheme == PosterColorTheme.GRADIENT
    val lyricWeight = if (config.fontWeight == PosterFontWeight.BOLD) FontWeight.Bold else FontWeight.Normal
    val isLyricsCentered = config.lyricsAlignment == LyricsAlignment.CENTER
    val watermarkArrangement =
        if (config.watermarkPosition == WatermarkPosition.END) Arrangement.End else Arrangement.Start
    val coverShape = config.coverShape.toShape()

    BoxWithConstraints(modifier = modifier) {
        val sizing = rememberPosterSizing()
        val density = LocalDensity.current

        val padding = sizing.d(32.dp)
        val coverSize = sizing.d(110.dp)
        val headerSpacer = sizing.d(28.dp)
        val lyricSpacing = sizing.d(14.dp)
        val lyricLineHeight = (34f * sizing.scale * config.lineSpacingMultiplier).sp

        val lyricStyle = TextStyle(
            fontSize = sizing.s(22f),
            fontWeight = lyricWeight,
            color = Color.White.copy(alpha = 0.9f),
            lineHeight = lyricLineHeight,
            textAlign = if (isLyricsCentered) TextAlign.Center else TextAlign.Start
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(if (isTransparentBg) Color.Transparent else bgDark)
                .padding(padding)
        ) {
            // 青色径向微光（左上）
            if (!isTransparentBg) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    neonCyan.copy(alpha = 0.10f),
                                    Color.Transparent
                                ),
                                center = Offset(0.15f, 0.1f),
                                radius = with(density) { sizing.width.toPx() * 0.8f }
                            )
                        )
                )
            }

            Column {
                // 头部：封面（霓虹辉光边框）+ 标题/艺术家
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Start,
                    verticalAlignment = Alignment.Top
                ) {
                    if (albumArt != null) {
                        // 霓虹辉光边框
                        Box(
                            modifier = Modifier
                                .size(coverSize)
                                .shadow(sizing.d(18.dp), coverShape)
                                .clip(coverShape)
                        ) {
                            Image(
                                bitmap = albumArt.asImageBitmap(),
                                contentDescription = null,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                        }
                    } else {
                        // 无封面：霓虹渐变占位块
                        Box(
                            modifier = Modifier
                                .size(coverSize)
                                .shadow(sizing.d(18.dp), coverShape)
                                .clip(coverShape)
                                .background(titleGradient)
                        )
                    }

                    Spacer(modifier = Modifier.width(sizing.d(20.dp)))

                    Column(
                        verticalArrangement = Arrangement.Top,
                        modifier = Modifier.weight(1f)
                    ) {
                        PosterAlbumOverline(
                            album = album,
                            color = Color.White.copy(alpha = 0.45f),
                            sizing = sizing
                        )

                        Spacer(modifier = Modifier.height(sizing.d(6.dp)))

                        // 标题（霓虹色）
                        Text(
                            text = title,
                            fontSize = sizing.s(30f),
                            fontWeight = FontWeight.Bold,
                            color = neonCyan,
                            maxLines = 2,
                            lineHeight = sizing.s(36f)
                        )

                        Spacer(modifier = Modifier.height(sizing.d(8.dp)))

                        Text(
                            text = artist,
                            fontSize = sizing.s(14f),
                            fontWeight = FontWeight.Medium,
                            color = Color.White.copy(alpha = 0.55f),
                            maxLines = 1
                        )
                    }
                }

                Spacer(modifier = Modifier.height(headerSpacer))

                // 歌词区域（完整显示所有选中行）
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = if (isLyricsCentered) Alignment.CenterHorizontally else Alignment.Start,
                    verticalArrangement = Arrangement.spacedBy(lyricSpacing)
                ) {
                    lyrics.forEach { line ->
                        Text(
                            text = line,
                            style = lyricStyle,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                Spacer(modifier = Modifier.height(sizing.d(24.dp)))

                // 底部：霓虹渐变线 + 水印
                if (config.showWatermark) {
                    Spacer(modifier = Modifier.height(sizing.d(24.dp)))

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = watermarkArrangement,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Box(
                            modifier = Modifier
                                .width(sizing.d(40.dp))
                                .height(sizing.d(2.dp))
                                .background(titleGradient)
                        )

                        Spacer(modifier = Modifier.width(sizing.d(12.dp)))

                        Text(
                            text = "VOXLY · LYRICS POSTER",
                            fontSize = sizing.s(13f),
                            fontWeight = FontWeight.Medium,
                            color = Color.White.copy(alpha = 0.4f),
                            letterSpacing = sizing.s(1f)
                        )
                    }
                }
            }
        }
    }
}
