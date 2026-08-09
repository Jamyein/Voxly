package com.voxly.presentation.components.lyricsposter

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.palette.graphics.Palette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 元数据编辑器的 M3E（Material3 Expressive）主题配色提取。
 *
 * 与歌词海报的 [ColorExtractor] 分开：海报只需要 ExtractColors/渐变颜色，
 * 编辑器需要完整的 M3E color scheme 映射（Primary/Surface 层级等）。
 * 共享的底层 Palette 提取（[ColorExtractor.extractPalette]）与对比度工具
 * （[ColorExtractor.calculateContrastRatio]）复用 ColorExtractor 的实现。
 */
object M3EColorExtractor {

    /**
     * M3E color scheme extracted from album artwork.
     * Maps Palette swatches to Material 3 Expressive color slots.
     *
     * M3E 色彩规范：
     * - Primary: 高饱和度强调色，用于主要操作点
     * - onPrimary: primary 背景上的文字色，需 WCAG AA 4.5:1 对比度
     * - primaryContainer: primary 的浅色变体，用于次要强调
     * - Secondary: 辅助强调色，应独立于 primary
     * - Tertiary: 第三强调色，用于补充 primary 和 secondary
     * - Surface: 表面色，用于卡片等组件背景
     * - surfaceContainer: 层级容器色（低→最高，5 级）
     * - Background: 页面背景色
     * - Outline: 边框色
     */
    data class M3EColors(
        val primary: Int = 0,
        val onPrimary: Int = 0,
        val primaryContainer: Int = 0,
        val onPrimaryContainer: Int = 0,

        val secondary: Int = 0,
        val onSecondary: Int = 0,
        val secondaryContainer: Int = 0,
        val onSecondaryContainer: Int = 0,

        val tertiary: Int = 0,
        val onTertiary: Int = 0,

        val surface: Int = 0,
        val onSurface: Int = 0,
        val surfaceContainerLowest: Int = 0,
        val surfaceContainerLow: Int = 0,
        val surfaceContainer: Int = 0,
        val surfaceContainerHigh: Int = 0,
        val surfaceContainerHighest: Int = 0,

        val background: Int = 0,
        val onBackground: Int = 0,

        val outline: Int = 0,
        val outlineVariant: Int = 0,

        val isValid: Boolean = false
    )

    /**
     * Extracts M3E-compliant color scheme from album artwork.
     * Maps to Material 3 Expressive color slots for immersive editing experience.
     *
     * M3E 色彩映射规范：
     * - Primary: vibrantSwatch → 高饱和度强调色，用于主要操作点
     * - onPrimary: 根据 primary 亮度选择白/深色，需 WCAG AA 4.5:1
     * - primaryContainer: primary 的浅色变体 (alpha=0.15)
     * - Secondary: darkMutedSwatch → 独立于 primary 的辅助色
     * - Tertiary: dominantSwatch → 第三强调色
     * - Surface: background 色用于主要表面
     * - surfaceContainer 层级: 从 background 计算的 5 级深浅变化
     * - Background: lightMutedSwatch → 页面背景色
     * - Outline: primary 的半透明版本
     */
    suspend fun extractM3EColors(bitmap: Bitmap): M3EColors {
        Log.d("M3EColorExtractor", "Starting M3E color extraction from bitmap: ${bitmap.width}x${bitmap.height}")

        val palette = withContext(Dispatchers.Default) {
            ColorExtractor.extractPalette(bitmap)
        } ?: run {
            Log.w("M3EColorExtractor", "Palette extraction returned null")
            return M3EColors()
        }

        Log.d("M3EColorExtractor", "Palette swatches: " +
            "vibrant=${palette.vibrantSwatch?.rgb?.toString(16)}, " +
            "lightVibrant=${palette.lightVibrantSwatch?.rgb?.toString(16)}, " +
            "darkVibrant=${palette.darkVibrantSwatch?.rgb?.toString(16)}, " +
            "muted=${palette.mutedSwatch?.rgb?.toString(16)}, " +
            "lightMuted=${palette.lightMutedSwatch?.rgb?.toString(16)}, " +
            "darkMuted=${palette.darkMutedSwatch?.rgb?.toString(16)}, " +
            "dominant=${palette.dominantSwatch?.rgb?.toString(16)}")

        val defaultSurface = 0xFFF5F5F5.toInt()
        val defaultOnSurface = 0xFF1C1B1F.toInt()

        // 1. Primary: 使用增强的 vibrant swatch
        val rawPrimary = palette.vibrantSwatch?.rgb
            ?: palette.lightVibrantSwatch?.rgb
            ?: palette.darkVibrantSwatch?.rgb
            ?: palette.dominantSwatch?.rgb
            ?: 0
        val enhancedPrimary = if (rawPrimary != 0) {
            enhanceColor(rawPrimary, minSaturation = 0.7f, minBrightness = 0.4f)
        } else {
            0
        }

        // 2. onPrimary: 根据 primary 的亮度智能选择白/深色
        val onPrimary = if (enhancedPrimary != 0) {
            smartOnColor(enhancedPrimary)
        } else {
            defaultOnSurface
        }

        // 3. primaryContainer: primary 的浅色变体
        val primaryContainer = if (enhancedPrimary != 0) {
            Color(enhancedPrimary).copy(alpha = 0.15f).toArgb()
        } else {
            0
        }
        val onPrimaryContainer = 0xFF1C1B1F.toInt() // 深色，在浅色容器上提供高对比度

        // 4. Secondary: 使用 darkMuted (独立于 primary)
        val rawSecondary = palette.darkMutedSwatch?.rgb
            ?: palette.mutedSwatch?.rgb
            ?: palette.lightMutedSwatch?.rgb
            ?: palette.dominantSwatch?.rgb
            ?: defaultSurface
        val enhancedSecondary = if (rawSecondary != 0) {
            enhanceColor(rawSecondary, minSaturation = 0.3f, minBrightness = 0.5f)
        } else {
            rawSecondary
        }
        val onSecondary = smartOnColor(enhancedSecondary)
        val secondaryContainer = Color(enhancedSecondary).copy(alpha = 0.15f).toArgb()
        val onSecondaryContainer = 0xFF1C1B1F.toInt() // 深色，在浅色容器上提供高对比度

        // 5. Tertiary: 使用 dominant swatch，降低饱和度增强以保持平衡
        // 独立回退链：避免与 primary 相同
        val rawTertiary = palette.dominantSwatch?.rgb ?: 0
        val enhancedTertiary = if (rawTertiary != 0) {
            enhanceColor(rawTertiary, minSaturation = 0.5f, minBrightness = 0.4f, saturationBoost = 1.1f)
        } else {
            // 独立回退：使用 secondary 的变体而非 primary
            enhanceColor(rawSecondary, minSaturation = 0.4f, minBrightness = 0.45f, saturationBoost = 1.15f)
        }
        val onTertiary = smartOnColor(enhancedTertiary)

        // 6. Background: Apple Music style - use dominant color with darkening
        // Extract dominant color and apply subtle darkening for immersive background
        val rawDominant = palette.dominantSwatch?.rgb
            ?: palette.vibrantSwatch?.rgb
            ?: palette.mutedSwatch?.rgb
            ?: defaultSurface

        // Apply Apple Music style darkening: reduce brightness by ~40% to create immersive background
        val dominantHsv = FloatArray(3)
        android.graphics.Color.colorToHSV(rawDominant, dominantHsv)
        // Reduce value (brightness) to 40-60% range for immersive dark background
        dominantHsv[2] = (dominantHsv[2] * 0.45f).coerceIn(0.15f, 0.45f)
        // Slightly reduce saturation for elegance
        dominantHsv[1] = (dominantHsv[1] * 0.85f).coerceIn(0.3f, 0.8f)
        val adjustedBackground = android.graphics.Color.HSVToColor(dominantHsv)

        val onBackground = smartOnColor(adjustedBackground)

        // 7. Surface 层级: 使用 smartBlendColor 计算 5 级深浅
        // M3E 语义: Lowest = 最低层级(最暗/最深) → Highest = 最高层级(最亮/最浅)
        // 目标亮度值确保相邻层级差异 ≥ 12%，提供清晰的视觉层级
        val surfaceBase = adjustedBackground
        val surfaceContainerLowest = smartBlendColor(surfaceBase, 0.12f)   // 最深 ~12% 亮度
        val surfaceContainerLow = smartBlendColor(surfaceBase, 0.24f)      // ~24% 亮度
        val surfaceContainer = smartBlendColor(surfaceBase, 0.38f)         // ~38% 亮度
        val surfaceContainerHigh = smartBlendColor(surfaceBase, 0.52f)     // ~52% 亮度
        val surfaceContainerHighest = smartBlendColor(surfaceBase, 0.68f)  // 最浅 ~68% 亮度

        // 8. Surface 和 onSurface
        val surface = Color(adjustedBackground).copy(alpha = 1.0f).toArgb()
        val onSurface = onBackground

        // 9. Outline: 基于 primary 的半透明边框
        val outline = if (enhancedPrimary != 0) {
            Color(enhancedPrimary).copy(alpha = 0.30f).toArgb()
        } else {
            0xFF1C1B1F.toInt()
        }
        val outlineVariant = if (surfaceContainer != 0) {
            Color(surfaceContainer).copy(alpha = 0.20f).toArgb()
        } else {
            0xFF1C1B1F.toInt()
        }

        val result = M3EColors(
            primary = enhancedPrimary,
            onPrimary = onPrimary,
            primaryContainer = primaryContainer,
            onPrimaryContainer = onPrimaryContainer,

            secondary = enhancedSecondary,
            onSecondary = onSecondary,
            secondaryContainer = secondaryContainer,
            onSecondaryContainer = onSecondaryContainer,

            tertiary = enhancedTertiary,
            onTertiary = onTertiary,

            surface = surface,
            onSurface = onSurface,
            surfaceContainerLowest = surfaceContainerLowest,
            surfaceContainerLow = surfaceContainerLow,
            surfaceContainer = surfaceContainer,
            surfaceContainerHigh = surfaceContainerHigh,
            surfaceContainerHighest = surfaceContainerHighest,

            background = adjustedBackground,
            onBackground = onBackground,

            outline = outline,
            outlineVariant = outlineVariant,

            isValid = true
        )

        Log.d("M3EColorExtractor", "Final M3EColors: primary=${result.primary.toString(16)}, " +
            "onPrimary=${result.onPrimary.toString(16)}, secondary=${result.secondary.toString(16)}")
        return result
    }

    /**
     * Extracts M3E color scheme from album artwork bytes.
     * Uses BitmapFactory with ARGB_8888 config to ensure software bitmap for Palette pixel access.
     * This is the reliable approach that doesn't depend on Coil's suspend execute API.
     *
     * @param bytes Raw album art bytes
     * @param size Target size for sampling (smaller = faster extraction)
     */
    suspend fun extractM3EColorsFromBytes(
        bytes: ByteArray,
        size: Int = 200
    ): M3EColors {
        Log.d("M3EColorExtractor", "Decoding byte array, size=${bytes.size}")

        val options = BitmapFactory.Options().apply {
            inJustDecodeBounds = true
        }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        Log.d("M3EColorExtractor", "Image dimensions: ${options.outWidth}x${options.outHeight}")

        var sampleSize = 1
        while (options.outWidth / sampleSize > size || options.outHeight / sampleSize > size) {
            sampleSize *= 2
        }
        Log.d("M3EColorExtractor", "Using sampleSize=$sampleSize")

        val decodeOptions = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }

        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOptions)
        if (bitmap == null) {
            Log.e("M3EColorExtractor", "Failed to decode bitmap from bytes")
            return M3EColors()
        }

        Log.d("M3EColorExtractor", "Bitmap decoded: ${bitmap.width}x${bitmap.height}, config=${bitmap.config}")
        return withContext(Dispatchers.Default) {
            extractM3EColors(bitmap)
        }
    }

    /**
     * Lightens a color by mixing it with white.
     * @param factor 0.0 = original, 1.0 = pure white
     */
    private fun lightenColor(colorInt: Int, factor: Float): Int {
        val color = Color(colorInt)
        val white = Color(0xFFFFFFFF.toInt())
        return Color(
            red = color.red + (white.red - color.red) * factor,
            green = color.green + (white.green - color.green) * factor,
            blue = color.blue + (white.blue - color.blue) * factor,
            alpha = color.alpha
        ).toArgb()
    }

    /**
     * Calculates luminance of a color using perceptual weights.
     * Returns value between 0 (black) and 1 (white).
     */
    private fun calculateLuminance(colorInt: Int): Float {
        val color = Color(colorInt)
        return color.red * 0.299f + color.green * 0.587f + color.blue * 0.114f
    }

    /**
     * Enhances a color by boosting saturation and ensuring minimum brightness.
     * Returns a more vibrant and readable color.
     * @param saturationBoost Saturation multiplier (default 1.3f)
     */
    private fun enhanceColor(
        colorInt: Int,
        minSaturation: Float,
        minBrightness: Float,
        saturationBoost: Float = 1.3f
    ): Int {
        val hsv = FloatArray(3)
        android.graphics.Color.colorToHSV(colorInt, hsv)

        // Boost saturation
        hsv[1] = (hsv[1] * saturationBoost).coerceIn(minSaturation, 1.0f)

        // Ensure minimum brightness
        hsv[2] = hsv[2].coerceAtLeast(minBrightness)

        return android.graphics.Color.HSVToColor(hsv)
    }

    /**
     * Smart blend: maps any color to target luminance while preserving hue.
     * Uses HSL space for perceptually accurate blending.
     * @param colorInt Source color
     * @param targetLuminance Target luminance (0-1, where 0=black, 1=white)
     * @return Blended color with same hue but adjusted luminance
     */
    private fun smartBlendColor(colorInt: Int, targetLuminance: Float): Int {
        val color = Color(colorInt)
        val hsv = FloatArray(3)
        android.graphics.Color.colorToHSV(colorInt, hsv)

        // Calculate current luminance using perceptual weights
        val currentLuminance = color.red * 0.299f + color.green * 0.587f + color.blue * 0.114f

        return if (currentLuminance < targetLuminance) {
            // Need to lighten: blend with white
            val blendFactor = if (targetLuminance >= 1.0f) 1.0f
                else (targetLuminance - currentLuminance) / (1.0f - currentLuminance)
            val white = Color(0xFFFFFFFF.toInt())
            Color(
                red = color.red + (white.red - color.red) * blendFactor,
                green = color.green + (white.green - color.green) * blendFactor,
                blue = color.blue + (white.blue - color.blue) * blendFactor,
                alpha = color.alpha
            ).toArgb()
        } else {
            // Need to darken: blend with black
            val blendFactor = if (currentLuminance <= 0.0f) 1.0f
                else (currentLuminance - targetLuminance) / currentLuminance
            Color(
                red = color.red * (1 - blendFactor),
                green = color.green * (1 - blendFactor),
                blue = color.blue * (1 - blendFactor),
                alpha = color.alpha
            ).toArgb()
        }
    }

    /**
     * Smart on-color selection based on background luminance.
     * Returns white for dark backgrounds, dark color for light backgrounds.
     * Ensures WCAG AA 4.5:1 contrast ratio for primary/secondary/tertiary colors.
     *
     * Enhanced to ensure sufficient contrast against album art backgrounds:
     * - For dark backgrounds: always returns white or very light gray
     * - For light backgrounds: always returns dark gray or black
     * - Never returns colors similar to the background
     */
    private fun smartOnColor(backgroundColor: Int): Int {
        val bgColor = Color(backgroundColor)
        val luminance = bgColor.red * 0.299f + bgColor.green * 0.587f + bgColor.blue * 0.114f

        return if (luminance > 0.5f) {
            // Light background: use dark text with high contrast
            val darkGray = Color(0xFF1C1B1F.toInt())
            val black = Color(0xFF000000.toInt())

            // Prefer dark gray over pure black for better aesthetics
            if (ColorExtractor.calculateContrastRatio(darkGray, bgColor) >= 4.5f) {
                0xFF1C1B1F.toInt()
            } else if (ColorExtractor.calculateContrastRatio(black, bgColor) >= 4.5f) {
                0xFF000000.toInt()
            } else {
                // Fallback: force black if nothing meets WCAG
                0xFF000000.toInt()
            }
        } else {
            // Dark background: use white or very light gray
            val white = Color(0xFFFFFFFF.toInt())
            val lightGray = Color(0xFFF5F5F5.toInt())

            // Always prefer white for dark backgrounds to ensure maximum contrast
            if (ColorExtractor.calculateContrastRatio(white, bgColor) >= 4.5f) {
                0xFFFFFFFF.toInt()
            } else if (ColorExtractor.calculateContrastRatio(lightGray, bgColor) >= 4.5f) {
                0xFFF5F5F5.toInt()
            } else {
                // Fallback: force white
                0xFFFFFFFF.toInt()
            }
        }
    }

    /**
     * Ensures text color has sufficient contrast against background.
     * Returns white or black based on which provides better contrast.
     */
    private fun ensureContrast(backgroundColor: Int, defaultTextColor: Int, minRatio: Float): Int {
        val bgColor = Color(backgroundColor)
        val white = Color(0xFFFFFFFF.toInt())
        val black = Color(0xFF000000.toInt())

        val whiteContrast = ColorExtractor.calculateContrastRatio(white, bgColor)
        val blackContrast = ColorExtractor.calculateContrastRatio(black, bgColor)

        return if (whiteContrast >= minRatio || whiteContrast >= blackContrast) {
            0xFFFFFFFF.toInt()
        } else if (blackContrast >= minRatio) {
            0xFF000000.toInt()
        } else {
            // If neither meets minimum, return the better one
            if (whiteContrast > blackContrast) 0xFFFFFFFF.toInt() else 0xFF000000.toInt()
        }
    }
}
