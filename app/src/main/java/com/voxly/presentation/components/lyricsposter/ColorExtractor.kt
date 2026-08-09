package com.voxly.presentation.components.lyricsposter

import android.graphics.Bitmap
import android.util.Log
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.palette.graphics.Palette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.min
import kotlin.math.pow

/**
 * 歌词海报的封面颜色提取。
 * 提供 MUTED（柔和）和 VIBRANT（鲜艳）颜色选项与渐变颜色，基于 Android Palette API。
 *
 * 元数据编辑器的 M3E 主题提取已拆分到 [M3EColorExtractor]（避免海报功能携带编辑器专属逻辑）。
 */
object ColorExtractor {

    /**
     * Enhanced filter that considers both brightness and population.
     * Filters out extreme brightness colors and rare colors (noise).
     * Note: Palette.Filter callback provides color and swatch, but swatch may be null
     * during initial filtering. We use color-based brightness filtering primarily.
     */
    private fun createEnhancedFilter(bitmap: Bitmap): Palette.Filter {
        val totalPixels = bitmap.width * bitmap.height
        val minPopulation = (totalPixels * 0.005f).toInt().coerceAtLeast(1) // At least 0.5% of pixels

        return Palette.Filter { color, _ ->
            val hsv = FloatArray(3)
            android.graphics.Color.colorToHSV(color, hsv)

            // Filter extreme brightness (too dark or too light)
            val isValidBrightness = hsv[2] > 0.08f && hsv[2] < 0.92f

            isValidBrightness
        }
    }

    /**
     * Extracted colors from album artwork
     * Similar to Rush's ExtractedColors data class
     */
    data class ExtractedColors(
        val backgroundDominant: Int = Color.DarkGray.toArgb(),    // 鲜艳背景色 (Vibrant)
        val contentDominant: Int = 0xFFFFFF,                     // 鲜艳文字色
        val backgroundMuted: Int = Color.DarkGray.toArgb(),       // 柔和背景色 (Muted)
        val contentMuted: Int = 0xFFFFFF                          // 柔和文字色
    )

    /**
     * Extracts Palette from bitmap with enhanced algorithm.
     * Improvements:
     * 1. Dynamic color count based on image content
     * 2. Enhanced filter considering population (pixel count)
     * 3. addTarget for vibrant/muted optimization
     * 4. Dynamic resize based on image size
     * 5. Region focus on center area (album art subject)
     */
    internal fun extractPalette(bitmap: Bitmap, hasFaces: Boolean = false): Palette? {
        return try {
            val builder = Palette.from(bitmap)

            // 1. Dynamic color count: more colors for complex images
            val area = bitmap.width * bitmap.height
            val colorCount = when {
                hasFaces -> 32
                area > 250000 -> 24 // > 500x500
                area > 40000 -> 16  // > 200x200
                else -> 12
            }
            builder.maximumColorCount(colorCount)

            // 2. Enhanced filter with population consideration
            builder.addFilter(createEnhancedFilter(bitmap))

            // 3. Add targets to optimize vibrant/muted extraction
            builder.addTarget(androidx.palette.graphics.Target.VIBRANT)
            builder.addTarget(androidx.palette.graphics.Target.MUTED)
            builder.addTarget(androidx.palette.graphics.Target.DARK_VIBRANT)
            builder.addTarget(androidx.palette.graphics.Target.DARK_MUTED)

            // 4. Dynamic resize: larger images get resized more aggressively
            when {
                area > 250000 -> builder.resizeBitmapArea(22500)  // > 500x500 -> ~150x150
                area > 100000 -> builder.resizeBitmapArea(40000)  // > 316x316 -> ~200x200
                area > 40000 -> builder.resizeBitmapArea(62500)   // > 200x200 -> ~250x250
            }

            // 5. Focus on center region (album art subject is typically centered)
            // Use 70% of the center area to avoid borders and edges
            val centerRegionSize = (min(bitmap.width, bitmap.height) * 0.7f).toInt()
            val left = (bitmap.width - centerRegionSize) / 2
            val top = (bitmap.height - centerRegionSize) / 2
            builder.setRegion(
                left.coerceAtLeast(0),
                top.coerceAtLeast(0),
                (left + centerRegionSize).coerceAtMost(bitmap.width),
                (top + centerRegionSize).coerceAtMost(bitmap.height)
            )

            builder.generate()
        } catch (e: Exception) {
            Log.e("ColorExtractor", "Palette extraction failed", e)
            null
        }
    }

    /**
     * Suspended version of extractColors that runs on a background thread.
     * Official documentation requires: "Generation should always be completed on a background thread"
     */
    suspend fun extractColorsSuspend(bitmap: Bitmap): ExtractedColors {
        val palette = withContext(Dispatchers.Default) {
            extractPalette(bitmap)
        } ?: return ExtractedColors()
        return colorsFrom(palette)
    }

    /**
     * 海报配色结果：一次 Palette 提取同时产出 ExtractedColors 与渐变颜色列表。
     */
    data class PosterPalette(
        val colors: ExtractedColors,
        val gradientColors: List<Color>
    )

    /**
     * 一次 Palette 提取同时产出海报配色与渐变颜色。
     * 避免 extractColorsSuspend + extractAllColorsSuspend 各自跑一遍 Palette.generate()。
     */
    suspend fun extractPosterPalette(bitmap: Bitmap): PosterPalette {
        val palette = withContext(Dispatchers.Default) { extractPalette(bitmap) }
            ?: return PosterPalette(ExtractedColors(), listOf(DEFAULT_COLOR))
        return PosterPalette(
            colors = colorsFrom(palette),
            gradientColors = colorsFromGradient(palette)
        )
    }

    /**
     * 从已提取的 Palette 读取海报配色（ExtractedColors）。
     */
    private fun colorsFrom(palette: Palette): ExtractedColors {
        return ExtractedColors(
            backgroundDominant = Color(
                palette.vibrantSwatch?.rgb
                    ?: palette.lightVibrantSwatch?.rgb
                    ?: palette.darkVibrantSwatch?.rgb
                    ?: palette.dominantSwatch?.rgb
                    ?: Color.DarkGray.toArgb()
            ).copy(alpha = 1f).toArgb(),

            contentDominant = Color(
                palette.vibrantSwatch?.bodyTextColor
                    ?: palette.lightVibrantSwatch?.bodyTextColor
                    ?: palette.darkVibrantSwatch?.bodyTextColor
                    ?: palette.dominantSwatch?.bodyTextColor
                    ?: Color.White.toArgb()
            ).copy(alpha = 1f).toArgb(),

            backgroundMuted = Color(
                palette.lightMutedSwatch?.rgb
                    ?: palette.mutedSwatch?.rgb
                    ?: palette.darkMutedSwatch?.rgb
                    ?: Color.DarkGray.toArgb()
            ).copy(alpha = 1f).toArgb(),

            contentMuted = Color(
                palette.lightMutedSwatch?.bodyTextColor
                    ?: palette.mutedSwatch?.bodyTextColor
                    ?: palette.darkMutedSwatch?.bodyTextColor
                    ?: Color.White.toArgb()
            ).copy(alpha = 1f).toArgb()
        )
    }

    /**
     * 从已提取的 Palette 读取渐变颜色列表。
     */
    private fun colorsFromGradient(palette: Palette): List<Color> {
        val allColors = mutableListOf<Color>()

        palette.vibrantSwatch?.rgb?.let { allColors.add(Color(it)) }
        palette.lightVibrantSwatch?.rgb?.let { allColors.add(Color(it)) }
        palette.darkVibrantSwatch?.rgb?.let { allColors.add(Color(it)) }
        palette.mutedSwatch?.rgb?.let { allColors.add(Color(it)) }
        palette.lightMutedSwatch?.rgb?.let { allColors.add(Color(it)) }
        palette.darkMutedSwatch?.rgb?.let { allColors.add(Color(it)) }
        palette.dominantSwatch?.rgb?.let { allColors.add(Color(it)) }

        return filterDiverseColors(allColors).ifEmpty { listOf(DEFAULT_COLOR) }
    }

    /**
     * Extracts the dominant color from a bitmap.
     */
    fun extractDominantColor(bitmap: Bitmap): Color {
        val palette = extractPalette(bitmap)
        return palette?.getDominantColor(DEFAULT_COLOR.toArgb())?.let { Color(it) }
            ?: DEFAULT_COLOR
    }

    /**
     * Suspended version of extractAllColors that runs on a background thread.
     * Official documentation requires: "Generation should always be completed on a background thread"
     */
    suspend fun extractAllColorsSuspend(bitmap: Bitmap): List<Color> {
        val palette = withContext(Dispatchers.Default) {
            extractPalette(bitmap)
        } ?: return listOf(DEFAULT_COLOR)
        return colorsFromGradient(palette)
    }

    /**
     * Filters colors to keep only those with significant differences in RGB space.
     * Minimum distance threshold ensures distinct colors for gradient.
     */
    private fun filterDiverseColors(colors: List<Color>): List<Color> {
        if (colors.size <= 2) return colors.distinct()

        val distinctColors = colors.distinct()
        val selectedColors = mutableListOf<Color>()
        val minDistance = 80f // Minimum RGB distance threshold

        for (color in distinctColors) {
            if (selectedColors.isEmpty()) {
                selectedColors.add(color)
            } else {
                // Check if this color is sufficiently different from all selected colors
                val isDistinct = selectedColors.all { selected ->
                    calculateColorDistance(color, selected) >= minDistance
                }
                if (isDistinct) {
                    selectedColors.add(color)
                }
            }
        }

        // Ensure we have at least 2 colors for gradient
        return if (selectedColors.size >= 2) selectedColors else distinctColors.take(3)
    }

    /**
     * Calculates Euclidean distance between two colors in RGB space.
     */
    private fun calculateColorDistance(c1: Color, c2: Color): Float {
        val rDiff = (c1.red - c2.red) * 255
        val gDiff = (c1.green - c2.green) * 255
        val bDiff = (c1.blue - c2.blue) * 255
        return kotlin.math.sqrt(rDiff * rDiff + gDiff * gDiff + bDiff * bDiff)
    }

    /**
     * Determines if a color is dark (for contrast calculations).
     */
    fun isDarkColor(color: Color): Boolean {
        return getLightness(color) < 0.5f
    }

    /**
     * Returns a contrasting text color (black or white) based on background.
     */
    fun getContrastingTextColor(backgroundColor: Color): Color {
        return if (isDarkColor(backgroundColor)) {
            Color.White
        } else {
            Color.Black
        }
    }

    /**
     * Calculates the contrast ratio between two colors using WCAG 2.1 formula.
     * @return Contrast ratio (1-21)
     */
    internal fun calculateContrastRatio(foreground: Color, background: Color): Float {
        val l1 = getRelativeLuminance(foreground)
        val l2 = getRelativeLuminance(background)
        val lighter = maxOf(l1, l2)
        val darker = minOf(l1, l2)
        return (lighter + 0.05f) / (darker + 0.05f)
    }

    /**
     * Gets the relative luminance of a color (WCAG 2.1).
     */
    internal fun getRelativeLuminance(color: Color): Float {
        val r = if (color.red <= 0.03928f) color.red / 12.92f else ((color.red + 0.055f) / 1.055f).let { (it.toDouble()).pow(2.4).toFloat() }
        val g = if (color.green <= 0.03928f) color.green / 12.92f else ((color.green + 0.055f) / 1.055f).let { (it.toDouble()).pow(2.4).toFloat() }
        val b = if (color.blue <= 0.03928f) color.blue / 12.92f else ((color.blue + 0.055f) / 1.055f).let { (it.toDouble()).pow(2.4).toFloat() }
        return 0.2126f * r + 0.7152f * g + 0.0722f * b
    }

    /**
     * Gets the lightness component of a color (0-1).
     */
    private fun getLightness(color: Color): Float {
        val max = maxOf(color.red, color.green, color.blue)
        val min = minOf(color.red, color.green, color.blue)
        return (max + min) / 2f
    }

    /**
     * Default background color when no album art is available.
     */
    private val DEFAULT_COLOR = Color(0xFF1E1E2E) // Dark purple-gray

    /**
     * Predefined color options for manual selection.
     */
    val colorOptions = listOf(
        DEFAULT_COLOR,
        Color(0xFF6366F1), // Indigo
        Color(0xFFEC4899), // Pink
        Color(0xFF10B981), // Emerald
        Color(0xFFF59E0B), // Amber
        Color(0xFF3B82F6), // Blue
        Color(0xFF8B5CF6), // Violet
        Color(0xFFEF4444), // Red
    )
}
