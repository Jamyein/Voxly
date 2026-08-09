@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.voxly.presentation.components.lyricsposter

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 极简文字主导歌词海报模板（响应式）
 *
 * 设计：文学杂志风
 * - 暖白背景（#FAF8F5）+ 深蓝灰色文字（#2C3E50）
 * - 专辑名小标 + 标题 + 红色下划线 + 艺术家
 * - 封面印章（形状跟随用户选择，加大至 84dp）
 * - 左侧竖线引用块，歌词斜体 + 大行高（自适应行数）
 * - 底部水印 + 圆点装饰
 */
@Composable
fun LyricsPosterCardTypography(
    title: String,
    artist: String,
    album: String,
    albumArt: Bitmap?,
    lyrics: List<String>,
    config: PosterConfig,
    modifier: Modifier = Modifier
) {
    val backgroundColor = Color(0xFFFAF8F5)
    val accentColor = Color(0xFFC0392B)
    val secondaryTextColor = Color(0xFF7F8C8D)
    val lyricColor = Color(0xFF34495E)
    val isLyricsCentered = config.lyricsAlignment == LyricsAlignment.CENTER
    val titleWeight = if (config.fontWeight == PosterFontWeight.BOLD) FontWeight.Bold else FontWeight.Normal
    val lyricWeight = if (config.fontWeight == PosterFontWeight.BOLD) FontWeight.Medium else FontWeight.Normal
    val stampShape = config.coverShape.toShape()

    BoxWithConstraints(modifier = modifier) {
        val sizing = rememberPosterSizing()

        val padding = sizing.d(40.dp)
        val stampSize = sizing.d(84.dp)
        val headerSpacer = sizing.d(24.dp)
        val bottomBlock = sizing.d(24.dp) + sizing.d(20.dp)
        val lyricSpacing = sizing.d(16.dp)
        val lyricLineHeight = (32f * sizing.scale * config.lineSpacingMultiplier).sp

        val lyricStyle = TextStyle(
            fontSize = sizing.s(18f),
            fontWeight = lyricWeight,
            color = lyricColor,
            fontStyle = FontStyle.Italic,
            lineHeight = lyricLineHeight,
            textAlign = if (isLyricsCentered) TextAlign.Center else TextAlign.Start
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(backgroundColor)
                .padding(padding)
        ) {
            // 纸张纹理：极淡横线（发丝级）
            Canvas(modifier = Modifier.matchParentSize()) {
                val step = size.height / 16f
                var y = step
                while (y < size.height) {
                    drawLine(
                        color = Color(0xFF1A1A2E).copy(alpha = 0.025f),
                        start = Offset(0f, y),
                        end = Offset(size.width, y),
                        strokeWidth = 1f
                    )
                    y += step
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth()
            ) {
                // 顶部：红色刊头条 + 专辑小标 + 标题 + 印章
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    // 红色刊头条（刊头结构锚点）
                    Box(
                        modifier = Modifier
                            .width(sizing.d(4.dp))
                            .height(sizing.d(88.dp))
                            .background(accentColor)
                    )

                    Spacer(modifier = Modifier.width(sizing.d(14.dp)))

                    Column(
                        modifier = Modifier.weight(1f)
                    ) {
                        PosterAlbumOverline(
                            album = album,
                            color = secondaryTextColor,
                            sizing = sizing
                        )

                        Spacer(modifier = Modifier.height(sizing.d(4.dp)))

                        // 标题
                        Text(
                            text = title,
                            fontSize = sizing.s(36f),
                            fontWeight = titleWeight,
                            color = Color(0xFF1A1A2E),
                            maxLines = 2,
                            lineHeight = sizing.s(44f),
                            letterSpacing = sizing.s(-0.5f)
                        )

                        // 红色下划线
                        Box(
                            modifier = Modifier
                                .padding(top = sizing.d(12.dp))
                                .width(sizing.d(80.dp))
                                .height(sizing.d(4.dp))
                                .clip(RoundedCornerShape(sizing.d(2.dp)))
                                .background(accentColor)
                        )

                        // 艺术家
                        Text(
                            text = artist,
                            fontSize = sizing.s(16f),
                            fontWeight = FontWeight.Medium,
                            color = secondaryTextColor,
                            maxLines = 1,
                            modifier = Modifier.padding(top = sizing.d(12.dp))
                        )
                    }

                    // 封面印章（旋转 -4° + 双线框 + 投影，贴纸感）
                    if (albumArt != null) {
                        Spacer(modifier = Modifier.width(sizing.d(16.dp)))
                        Box(
                            modifier = Modifier
                                .size(stampSize)
                                .graphicsLayer { rotationZ = -4f }
                                .shadow(sizing.d(6.dp), stampShape)
                                .clip(stampShape)
                                .border(
                                    width = sizing.d(3.dp),
                                    color = Color(0xFF1A1A2E).copy(alpha = 0.12f),
                                    shape = stampShape
                                )
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(sizing.d(3.dp))
                                    .clip(stampShape)
                                    .border(
                                        width = sizing.d(1.5.dp),
                                        color = Color.White,
                                        shape = stampShape
                                    )
                            ) {
                                Image(
                                    bitmap = albumArt.asImageBitmap(),
                                    contentDescription = null,
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Crop
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(headerSpacer))

                // 歌词区域（左侧双线引用块：粗红 + 细灰）
                Row(
                    modifier = Modifier.fillMaxWidth()
                ) {
                    // 红色主轨线
                    Box(
                        modifier = Modifier
                            .width(sizing.d(3.dp))
                            .fillMaxHeight()
                            .background(accentColor.copy(alpha = 0.8f))
                    )

                    Spacer(modifier = Modifier.width(sizing.d(4.dp)))

                    // 灰色细轨线
                    Box(
                        modifier = Modifier
                            .width(sizing.d(2.dp))
                            .fillMaxHeight()
                            .background(Color(0xFFECF0F1))
                    )

                    Spacer(modifier = Modifier.width(sizing.d(20.dp)))

                    // 歌词列表（完整显示所有选中行）
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = if (isLyricsCentered) Alignment.CenterHorizontally else Alignment.Start,
                        verticalArrangement = Arrangement.spacedBy(lyricSpacing)
                    ) {
                        lyrics.forEach { line ->
                            Text(
                                text = line,
                                style = lyricStyle,
                                modifier = Modifier.fillMaxWidth(),
                                softWrap = true
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(sizing.d(24.dp)))

                // 底部：品牌 + 圆点装饰
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // 水印
                    if (config.showWatermark) {
                        Text(
                            text = "Voxly · Lyrics Poster",
                            fontSize = sizing.s(13f),
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFFBDC3C7),
                            letterSpacing = sizing.s(0.5f)
                        )
                    }

                    // 期刊号 + 圆点装饰
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(sizing.d(6.dp)),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "VOL. 01",
                            fontSize = sizing.s(10f),
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFFBDC3C7),
                            letterSpacing = sizing.s(1.5f)
                        )

                        Spacer(modifier = Modifier.width(sizing.d(8.dp)))

                        repeat(3) { index ->
                            val dotColor = if (index == 1) accentColor else Color(0xFFE74C3C)
                            val alpha = if (index == 1) 0.7f else 0.4f
                            Box(
                                modifier = Modifier
                                    .size(sizing.d(if (index == 1) 7.dp else 6.dp))
                                    .clip(CircleShape)
                                    .background(dotColor.copy(alpha = alpha))
                            )
                        }
                    }
                }
            }
        }
    }
}
