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
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
 * 杂志编辑风歌词海报模板
 *
 * 设计：期刊封面
 * - 纸白背景（#F7F5F0）+ 深墨色文字（#1A1A2E）+ 红色强调（#C0392B）
 * - 顶部封面**出血**横幅（占画布高 34%，无封面时为渐变块），底部渐变融入纸白
 * - 大标题 + 专辑名小标 + 艺术家 · 专辑
 * - 上下发丝线分隔歌词区（自适应行数）
 * - 底部水印（保持简洁文字）
 *
 * 颜色主题设置对本模板无效（纸白/墨色即其设计语言），UI 层已隐藏该选项。
 */
@Composable
fun LyricsPosterCardEditorial(
    title: String,
    artist: String,
    album: String,
    albumArt: Bitmap?,
    lyrics: List<String>,
    config: PosterConfig,
    modifier: Modifier = Modifier
) {
    val paperColor = Color(0xFFF7F5F0)
    val inkColor = Color(0xFF1A1A2E)
    val accentColor = Color(0xFFC0392B)
    val mutedColor = Color(0xFF7F8C8D)
    val titleWeight = if (config.fontWeight == PosterFontWeight.BOLD) FontWeight.Bold else FontWeight.Normal
    val lyricWeight = if (config.fontWeight == PosterFontWeight.BOLD) FontWeight.Medium else FontWeight.Normal
    val isLyricsCentered = config.lyricsAlignment == LyricsAlignment.CENTER

    BoxWithConstraints(modifier = modifier) {
        val sizing = rememberPosterSizing()

        // 封面出血横幅：高度按宽度比例（内容自适应高度时不再依赖画布高）
        val bandHeight = sizing.width * 0.62f
        val padding = sizing.d(28.dp)
        val lyricSpacing = sizing.d(10.dp)
        val lyricLineHeight = (26f * sizing.scale * config.lineSpacingMultiplier).sp

        val lyricStyle = TextStyle(
            fontSize = sizing.s(16f),
            fontWeight = lyricWeight,
            color = inkColor.copy(alpha = 0.85f),
            lineHeight = lyricLineHeight,
            textAlign = if (isLyricsCentered) TextAlign.Center else TextAlign.Start
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(paperColor)
        ) {
            Column(
                modifier = Modifier.fillMaxSize()
            ) {
                // 顶部：封面出血横幅（占画布 34%）
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(bandHeight)
                ) {
                    if (albumArt != null) {
                        Image(
                            bitmap = albumArt.asImageBitmap(),
                            contentDescription = null,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        listOf(
                                            Color(0xFF1E3C72),
                                            Color(0xFF7E8BA3)
                                        )
                                    )
                                )
                        )
                    }

                    // 底部渐变融入纸白
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(sizing.d(72.dp))
                            .align(Alignment.BottomCenter)
                            .background(
                                Brush.verticalGradient(
                                    listOf(
                                        Color.Transparent,
                                        paperColor
                                    )
                                )
                            )
                    )
                }

                // 正文区
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(padding)
                ) {
                    // 专辑小标（红色强调）
                    PosterAlbumOverline(
                        album = album,
                        color = accentColor,
                        sizing = sizing,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(modifier = Modifier.height(sizing.d(6.dp)))

                    // 大标题
                    Text(
                        text = title,
                        fontSize = sizing.s(34f),
                        fontWeight = titleWeight,
                        color = inkColor,
                        maxLines = 2,
                        lineHeight = sizing.s(41f)
                    )

                    Spacer(modifier = Modifier.height(sizing.d(8.dp)))

                    // 艺术家
                    Text(
                        text = artist,
                        fontSize = sizing.s(15f),
                        fontWeight = FontWeight.Medium,
                        color = mutedColor,
                        maxLines = 1
                    )

                    Spacer(modifier = Modifier.height(sizing.d(16.dp)))

                    // 上发丝线
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(sizing.d(1.dp))
                            .background(inkColor.copy(alpha = 0.15f))
                    )

                    Spacer(modifier = Modifier.height(sizing.d(16.dp)))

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

                    Spacer(modifier = Modifier.height(sizing.d(16.dp)))

                    // 下发丝线
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(sizing.d(1.dp))
                            .background(inkColor.copy(alpha = 0.15f))
                    )

                    Spacer(modifier = Modifier.height(sizing.d(12.dp)))

                    // 底部：水印
                    if (config.showWatermark) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Start
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(sizing.d(24.dp))
                                    .height(sizing.d(1.dp))
                                    .background(accentColor.copy(alpha = 0.6f))
                            )

                            Spacer(modifier = Modifier.width(sizing.d(10.dp)))

                            Text(
                                text = "Voxly · Lyrics Poster",
                                fontSize = sizing.s(12f),
                                fontWeight = FontWeight.SemiBold,
                                color = mutedColor,
                                letterSpacing = sizing.s(0.5f)
                            )
                        }
                    }
                }
            }
        }
    }
}
