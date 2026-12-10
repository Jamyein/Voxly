package com.voxly.presentation.components.lyricsposter

import android.graphics.Bitmap
import androidx.compose.ui.graphics.Color

/** 三种海报风格（对应三种完全不同的版式）。 */
enum class PosterStyle { IMMERSIVE, EDITORIAL, FILM }

/** 画幅；w/h 同时是导出时的固定像素尺寸（基准宽度 1080）。 */
enum class PosterAspectRatio(val w: Int, val h: Int) {
    SQUARE(1080, 1080),
    PORTRAIT_4_5(1080, 1350),
    PORTRAIT_3_4(1080, 1440);

    val ratio: Float get() = w.toFloat() / h
}

/** 背景来源。自定义背景 = SOLID 时使用 [PosterConfig.customBackgroundColor]。 */
enum class PosterBackground { COVER_BLUR, COVER_GRADIENT, SOLID }

/**
 * 海报全部可配置项。
 * 相比旧版删掉了形状/字重/字号/对齐/行距/水印位置——它们要么没有视觉差异，
 * 要么在新版式里由风格固定，留着只会造成"设了没效果"。
 */
data class PosterConfig(
    val style: PosterStyle = PosterStyle.IMMERSIVE,
    val aspectRatio: PosterAspectRatio = PosterAspectRatio.PORTRAIT_4_5,
    val background: PosterBackground = PosterBackground.COVER_BLUR,
    val customBackgroundColor: Color = Color(0xFF121218),
    val colorSchemeIndex: Int = 0,
    val decorations: Boolean = true,
    val showWatermark: Boolean = true,
)

/** 渲染输入。preview 与 export 共用同一份数据。 */
data class PosterData(
    val title: String,
    val artist: String,
    val album: String,
    val cover: Bitmap? = null,
    /** 极小的封面缩略图（约 48px），拉伸绘制即得到廉价背景模糊，避免每帧真实模糊。 */
    val coverBlur: Bitmap? = null,
    val lyrics: List<String> = emptyList(),
)

/** 由封面色板生成的成套配色；所有字段都是 ARGB Int，便于 Canvas 直接使用。 */
data class PosterColors(
    val background: Int,
    val surface: Int,
    val accent: Int,
    val onBackground: Int,
    val onSurface: Int,
    /** 半透明的前景色（暗底为半透明白，亮底为半透明黑）。 */
    val subtle: Int,
)

object PosterScheme {
    private const val WHITE = 0xFFFFFFFF.toInt()
    private const val INK = 0xFF202026.toInt()

    /** 纯函数、结果确定：同一封面永远得到同一组方案，便于单测与 UI 稳定。 */
    fun schemes(extracted: ColorExtractor.PosterPalette?): List<PosterColors> {
        val c = extracted?.colors
        val dominant = c?.backgroundDominant?.takeIf { it != 0 } ?: 0xFF3A6EA5.toInt()
        val muted = c?.backgroundMuted?.takeIf { it != 0 } ?: 0xFF5C6B73.toInt()
        val accentSeed = c?.contentDominant?.takeIf { it != 0 } ?: 0xFFF2B134.toInt()
        val accent = blend(accentSeed, WHITE, 0.25f)
        return listOf(
            PosterColors(
                background = blend(dominant, 0xFF000000.toInt(), 0.55f),
                surface = blend(dominant, 0xFF000000.toInt(), 0.28f),
                accent = accent,
                onBackground = WHITE,
                onSurface = WHITE,
                subtle = 0x66FFFFFF.toInt(),
            ),
            PosterColors(
                background = blend(muted, 0xFF000000.toInt(), 0.52f),
                surface = blend(muted, 0xFF000000.toInt(), 0.26f),
                accent = blend(muted, WHITE, 0.55f),
                onBackground = WHITE,
                onSurface = WHITE,
                subtle = 0x5CFFFFFF.toInt(),
            ),
            PosterColors(
                background = 0xFF0E0E14.toInt(),
                surface = 0xFF1E1E28.toInt(),
                accent = blend(dominant, WHITE, 0.45f),
                onBackground = WHITE,
                onSurface = 0xFFE8E8F0.toInt(),
                subtle = 0x4DFFFFFF.toInt(),
            ),
            PosterColors(
                background = 0xFFF7F4ED.toInt(),
                surface = 0xFFFFFFFF.toInt(),
                accent = blend(dominant, 0xFF8E2B1F.toInt(), 0.55f),
                onBackground = INK,
                onSurface = 0xFF3A3A42.toInt(),
                subtle = 0x2E000000.toInt(),
            ),
        )
    }

    /** 纯位运算，不依赖 android.graphics.Color —— JVM 单测可直接跑。 */
    private fun blend(from: Int, toward: Int, amount: Float): Int {
        val a = lerp(from shr 24 and 0xFF, toward shr 24 and 0xFF, amount)
        val r = lerp(from shr 16 and 0xFF, toward shr 16 and 0xFF, amount)
        val g = lerp(from shr 8 and 0xFF, toward shr 8 and 0xFF, amount)
        val b = lerp(from and 0xFF, toward and 0xFF, amount)
        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun lerp(a: Int, b: Int, t: Float): Int =
        (a + (b - a) * t).toInt().coerceIn(0, 255)
}

/** 旧设置 → 新配置的纯映射，供 DataStore 迁移与单测使用。 */
object PosterConfigMigration {
    fun style(legacyName: String?): PosterStyle = when (legacyName) {
        "IMMERSIVE", "NEON" -> PosterStyle.IMMERSIVE
        "EDITORIAL", "TYPOGRAPHY" -> PosterStyle.EDITORIAL
        else -> PosterStyle.FILM
    }

    fun background(legacyTheme: String?): PosterBackground = when (legacyTheme) {
        "GRADIENT" -> PosterBackground.COVER_GRADIENT
        else -> PosterBackground.COVER_BLUR
    }
}
