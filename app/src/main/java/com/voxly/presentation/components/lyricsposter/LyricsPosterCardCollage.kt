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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 网格拼贴歌词海报模板（响应式）
 *
 * 设计：波普艺术拼贴
 * - 蓝紫渐变背景（CUSTOM 主题）或透出外层（模糊/渐变主题）
 * - 几何色块装饰用**相对坐标**（按画布宽高比例），任意屏宽不错位
 * - 封面 120dp 旋转 -5° + 白色描边（贴纸感），形状跟随用户选择
 * - 歌词分 3 个文本块（自适应行数，块间字号阶梯）
 * - 底部：装饰线 + 曲名/艺术家 · 专辑 + 水印
 */
@Composable
fun LyricsPosterCardCollage(
    title: String,
    artist: String,
    album: String,
    albumArt: Bitmap?,
    lyrics: List<String>,
    config: PosterConfig,
    modifier: Modifier = Modifier
) {
    // 主题色贯通：CUSTOM（unifiedConfig 统一）→ 背景渐变/文字/装饰跟随"颜色主题"
    val baseColor = config.customBackgroundColor ?: Color(0xFF1E3C72)
    // 背景契约：BLURRED_COVER / GRADIENT → 透明，由外层 LyricsPosterCardWithBlurBackground 的模糊/渐变背景透出
    val isTransparentBg =
        config.colorTheme == PosterColorTheme.BLURRED_COVER || config.colorTheme == PosterColorTheme.GRADIENT
    // 文字对比色（浅底深字 / 深底白字），与主题色联动
    val contentColor = ColorExtractor.getContrastingTextColor(baseColor)
    val themeColors = PosterThemeColors.from(baseColor)
    val bgGradient = if (isTransparentBg) null else Brush.verticalGradient(
        listOf(
            lerp(baseColor, Color.Black, 0.35f),
            baseColor,
            lerp(baseColor, Color.White, 0.3f)
        )
    )
    val titleWeight = if (config.fontWeight == PosterFontWeight.BOLD) FontWeight.Bold else FontWeight.Normal
    val bodyWeight = if (config.fontWeight == PosterFontWeight.BOLD) FontWeight.SemiBold else FontWeight.Normal
    val captionWeight = if (config.fontWeight == PosterFontWeight.BOLD) FontWeight.Medium else FontWeight.Normal
    val coverShape = config.coverShape.toShape()

    BoxWithConstraints(modifier = modifier) {
        val sizing = rememberPosterSizing()

        val padding = sizing.d(32.dp)
        val coverSize = sizing.d(120.dp)
        val block1Spacer = sizing.d(24.dp)
        val block3Spacer = sizing.d(16.dp)

        // 各块行高：块1(0-1行) 大字、块2(2-4行) 中字、块3(5+行) 小字
        val lineHeight1 = (40f * sizing.scale * config.lineSpacingMultiplier).sp
        val lineHeight2 = (28f * sizing.scale * config.lineSpacingMultiplier).sp
        val lineHeight3 = (26f * sizing.scale * config.lineSpacingMultiplier).sp

        // 完整显示所有选中行，按块规则分配：前2行块1、第3-5行块2、其余块3
        val block1Lyrics = lyrics.take(2)
        val block2Lyrics = lyrics.drop(2).take(3)
        val block3Lyrics = lyrics.drop(5)

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (isTransparentBg) Modifier
                    else Modifier.background(bgGradient!!)
                )
                .padding(padding)
        ) {
            // 背景几何装饰（相对坐标，随画布缩放）
            Box(modifier = Modifier.matchParentSize()) {
                // 波普点阵纹理
                Canvas(modifier = Modifier.matchParentSize()) {
                    val spacing = size.width / 16f
                    var y = spacing
                    while (y < size.height) {
                        var x = spacing
                        while (x < size.width) {
                            drawCircle(
                                color = contentColor.copy(alpha = 0.05f),
                                radius = spacing * 0.22f,
                                center = Offset(x, y)
                            )
                            x += spacing
                        }
                        y += spacing
                    }
                }

                // 右上角大圆
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = sizing.width * 0.25f, y = sizing.d(-60.dp))
                        .size(sizing.d(200.dp))
                        .background(
                            color = contentColor.copy(alpha = 0.06f),
                            shape = CircleShape
                        )
                )

                // 左下角主色渐变圆
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .offset(x = sizing.d(-50.dp), y = sizing.d(-40.dp))
                        .size(sizing.d(150.dp))
                        .background(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    themeColors.accent.copy(alpha = 0.18f),
                                    Color.Transparent
                                )
                            ),
                            shape = CircleShape
                        )
                )

                // 中间小圆
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .offset(x = sizing.width * 0.55f, y = sizing.height * 0.42f)
                        .size(sizing.d(80.dp))
                        .background(
                            color = contentColor.copy(alpha = 0.12f),
                            shape = CircleShape
                        )
                )
            }

            // 内容层
            Column(
                modifier = Modifier.fillMaxWidth()
            ) {
                // 区块1：前 2 行歌词（最大字号，半透明 chip 承载）
                if (block1Lyrics.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(sizing.d(16.dp)))
                            .background(contentColor.copy(alpha = 0.10f))
                            .padding(
                                horizontal = sizing.d(14.dp),
                                vertical = sizing.d(10.dp)
                            )
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            block1Lyrics.forEach { line ->
                                Text(
                                    text = line,
                                    fontSize = sizing.s(28f),
                                    fontWeight = titleWeight,
                                    color = contentColor,
                                    lineHeight = lineHeight1,
                                    modifier = Modifier.padding(bottom = sizing.d(8.dp))
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(block1Spacer))

                // 区块2：封面 + 第 3-5 行歌词并排
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(sizing.d(20.dp)),
                    verticalAlignment = Alignment.Top
                ) {
                    // 封面（旋转 -5°，白描边贴纸感 + 胶带贴，形状跟随用户选择）
                    if (albumArt != null) {
                        Box(
                            modifier = Modifier
                                .size(coverSize)
                                .graphicsLayer { rotationZ = -5f }
                                .shadow(sizing.d(8.dp), coverShape)
                                .clip(coverShape)
                                .border(
                                    width = sizing.d(3.dp),
                                    color = contentColor.copy(alpha = 0.9f),
                                    shape = coverShape
                                )
                        ) {
                            Image(
                                bitmap = albumArt.asImageBitmap(),
                                contentDescription = null,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )

                            // 胶带贴（半透明，旋转 8°）
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .offset(y = sizing.d(-7.dp))
                                    .size(sizing.d(70.dp), sizing.d(18.dp))
                                    .graphicsLayer { rotationZ = 8f }
                                    .background(Color(0xFFF5E6C8).copy(alpha = 0.55f))
                            )
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .size(coverSize)
                                .graphicsLayer { rotationZ = -5f }
                                .shadow(sizing.d(8.dp), coverShape)
                                .clip(coverShape)
                                .border(
                                    width = sizing.d(3.dp),
                                    color = contentColor.copy(alpha = 0.9f),
                                    shape = coverShape
                                )
                                .background(
                                    brush = Brush.linearGradient(
                                        colors = listOf(
                                            Color(0xFF667EEA),
                                            Color(0xFF764BA2)
                                        )
                                    )
                                )
                        )
                    }

                    Spacer(modifier = Modifier.width(sizing.d(4.dp)))

                    // 右侧歌词
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(sizing.d(12.dp))
                    ) {
                        block2Lyrics.forEach { line ->
                            Text(
                                text = line,
                                fontSize = sizing.s(20f),
                                fontWeight = bodyWeight,
                                color = contentColor.copy(alpha = 0.9f),
                                lineHeight = lineHeight2,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(block3Spacer))

                // 区块3：剩余歌词
                if (block3Lyrics.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = block3Lyrics.first(),
                            fontSize = sizing.s(18f),
                            fontWeight = captionWeight,
                            color = contentColor.copy(alpha = 0.7f),
                            lineHeight = lineHeight3,
                            modifier = Modifier.fillMaxWidth(0.6f)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(block3Spacer))

                // 底部：歌曲信息
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(sizing.d(12.dp))
                ) {
                    // 装饰线（主题色强调）
                    Box(
                        modifier = Modifier
                            .width(sizing.d(60.dp))
                            .height(sizing.d(2.dp))
                            .background(themeColors.accent.copy(alpha = 0.5f))
                    )

                    Text(
                        text = title,
                        fontSize = sizing.s(15f),
                        fontWeight = FontWeight.SemiBold,
                        color = contentColor.copy(alpha = 0.85f),
                        maxLines = 1
                    )

                    Text(
                        text = listOf(artist, album)
                            .filter { it.isNotBlank() }
                            .joinToString(" · "),
                        fontSize = sizing.s(12f),
                        fontWeight = FontWeight.Medium,
                        color = contentColor.copy(alpha = 0.55f),
                        maxLines = 1
                    )

                    if (config.showWatermark) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(sizing.d(4.dp))
                                    .clip(CircleShape)
                                    .background(themeColors.accent.copy(alpha = 0.7f))
                            )
                            Spacer(modifier = Modifier.width(sizing.d(8.dp)))
                            Text(
                                text = "VOXLY · LYRICS POSTER",
                                fontSize = sizing.s(11f),
                                fontWeight = FontWeight.Medium,
                                color = contentColor.copy(alpha = 0.35f),
                                letterSpacing = sizing.s(1f)
                            )
                        }
                    }
                }
            }
        }
    }
}
