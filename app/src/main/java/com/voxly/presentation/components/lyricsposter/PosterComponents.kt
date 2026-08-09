@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.voxly.presentation.components.lyricsposter

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 从海报背景色派生的装饰色（光晕/强调/弱强调）。
 *
 * 让光晕、渐变、描边跟随"颜色主题"设置（同色相、亮度/饱和度调整），
 * 而非各模板硬编码固定色。背景为透明（模糊/渐变主题）时用深紫默认值。
 */
@Immutable
class PosterThemeColors(
    val glow: Color,       // 背景光晕色（提亮、降饱和，alpha 由调用方控制）
    val accent: Color,     // 强调色（描边/标签/圆点：同色相、高饱和、中高亮度）
    val accentSoft: Color  // 弱强调（accent 的低 alpha 变体，分隔线/细线）
) {
    companion object {
        fun from(background: Color?): PosterThemeColors {
            val base = background ?: Color(0xFF4C1D95)
            val hsv = FloatArray(3)
            android.graphics.Color.colorToHSV(base.toArgb(), hsv)

            // 光晕：同色相、降饱和、提高亮度
            val glowHsv = hsv.copyOf()
            glowHsv[1] = (hsv[1] * 0.35f).coerceAtMost(0.4f)
            glowHsv[2] = (hsv[2] * 1.4f + 0.15f).coerceIn(0.3f, 0.8f)
            val glow = Color(android.graphics.Color.HSVToColor(glowHsv))

            // 强调：同色相、高饱和、中高亮度
            val accentHsv = hsv.copyOf()
            accentHsv[1] = 0.85f
            accentHsv[2] = (hsv[2] * 1.25f + 0.2f).coerceIn(0.45f, 0.9f)
            val accent = Color(android.graphics.Color.HSVToColor(accentHsv))

            return PosterThemeColors(
                glow = glow,
                accent = accent,
                accentSoft = accent.copy(alpha = 0.35f)
            )
        }
    }
}

/**
 * 海报响应式尺寸。
 *
 * 画布固定 3:4（宽 : 高），以 360dp 基准宽度归一化：`scale = width / 360`。
 * 所有字号/间距/封面尺寸 ×scale 线性缩放 → 同一模板在任何屏宽下比例一致：
 * 窄屏不溢出、平板不稀疏（画布高度 = width × 4/3，与 dp 成本同比例）。
 */
@Immutable
class PosterSizing(
    val width: Dp,
    val height: Dp,
    val scale: Float
) {
    /** 缩放 dp */
    fun d(v: Dp): Dp = v * scale

    /** 缩放 sp（字号） */
    fun s(v: Float): TextUnit = (v * scale).sp

    /** 缩放 TextUnit（保留原单位类型） */
    fun s(v: TextUnit): TextUnit = TextUnit(v.value * scale, v.type)
}

/**
 * 在模板根部的 BoxWithConstraints 内调用，获取画布实际尺寸与缩放。
 * 内容自适应高度时 maxHeight 可能为无限（LazyColumn item），此时退回参考高度 width×4/3。
 */
@Composable
fun BoxWithConstraintsScope.rememberPosterSizing(): PosterSizing {
    return remember(maxWidth, maxHeight) {
        PosterSizing(
            width = maxWidth,
            height = if (maxHeight.value.isFinite()) maxHeight else maxWidth * 4f / 3f,
            scale = (maxWidth.value / 360f).coerceAtLeast(0.8f)
        )
    }
}

/**
 * 形状感知的封面组件（含无封面时的占位渐变）。
 * 阴影与裁剪都跟随用户选择的 PosterShape（含 Expressive 多边形）。
 * [borderBrush]/[borderWidth] 提供可选渐变描边（主题色贯通用）。
 */
@Composable
fun PosterCoverArt(
    albumArt: ImageBitmap?,
    shape: PosterShape,
    size: Dp,
    shadowElevation: Dp = 8.dp,
    borderBrush: Brush? = null,
    borderWidth: Dp = 1.5.dp,
    modifier: Modifier = Modifier
) {
    val coverShape = shape.toShape()
    val contentModifier = modifier
        .size(size)
        .shadow(shadowElevation, coverShape)
        .clip(coverShape)
        .then(
            if (borderBrush != null) Modifier.border(borderWidth, borderBrush, coverShape) else Modifier
        )

    if (albumArt != null) {
        Image(
            bitmap = albumArt,
            contentDescription = null,
            modifier = contentModifier,
            contentScale = ContentScale.Crop
        )
    } else {
        Box(
            modifier = contentModifier.background(
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color(0xFF667EEA),
                        Color(0xFF764BA2)
                    )
                )
            )
        )
    }
}

/**
 * 专辑名小标（overline 式：大写感 + 字距 + 弱化色）。
 * 用于卡片/杂志等模板的顶部或标题上方。
 */
@Composable
fun PosterAlbumOverline(
    album: String?,
    color: Color,
    sizing: PosterSizing,
    modifier: Modifier = Modifier,
    letterSpacingScale: Float = 2f
) {
    if (album.isNullOrBlank()) return
    androidx.compose.material3.Text(
        text = album,
        style = androidx.compose.ui.text.TextStyle(
            fontSize = sizing.s(11f),
            fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
            letterSpacing = sizing.s(letterSpacingScale),
            color = color
        ),
        maxLines = 1,
        modifier = modifier
    )
}
