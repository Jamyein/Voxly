@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.voxly.presentation.components.lyricsposter

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.RoundedPolygon
import androidx.annotation.StringRes
import com.voxly.R
import com.voxly.presentation.theme.ExpressiveShapes

/**
 * 歌词海报风格
 */
enum class PosterStyle {
    CARD,           // 卡片风格（默认，向后兼容）
    IMMERSIVE,      // 全屏沉浸式
    TYPOGRAPHY,     // 极简文字主导
    COLLAGE,        // 网格拼贴
    NEON,           // 霓虹：深色底 + 渐变文字 + 辉光
    EDITORIAL       // 杂志：封面出血 + 大标题 + 规则线
}

/**
 * 歌词海报颜色主题
 */
enum class PosterColorTheme {
    MUTED,          // 柔和 - 使用 muted 颜色
    VIBRANT,        // 鲜艳 - 使用 vibrant 颜色
    BLURRED_COVER,  // 模糊封面 - 使用25.dp高斯模糊专辑封面作为背景
    GRADIENT,       // 渐变色 - 提取封面颜色随机组合成径向渐变
    CUSTOM          // 自定义 - 用户选择颜色
}

/**
 * 字体粗细选项
 */
enum class PosterFontWeight {
    REGULAR,    // 正常粗细
    BOLD        // 粗体
}

/**
 * 歌词对齐方式
 */
enum class LyricsAlignment {
    START,      // 左对齐
    CENTER      // 居中对齐
}

/**
 * 水印位置
 */
enum class WatermarkPosition {
    START,      // 左下角
    END         // 右下角
}

/**
 * 封面形状选项
 * 包含标准形状和 Material3 Expressive 形状
 */
enum class PosterShape {
    // 标准形状
    ROUNDED_16,      // 16dp 圆角
    ROUNDED_28,      // 28dp 圆角（MD3 Expressive）
    CIRCLE,          // 圆形
    SQUARE,          // 方形（无圆角）
    
    // Material3 Expressive 形状
    SUNNY,           // 12边形太阳
    COOKIE_9_SIDED,  // 9边形饼干
    SOFT_BURST,      // 柔和爆炸/星形
    OVAL,            // 椭圆形
    HEXAGON,         // 六边形
    DIAMOND,         // 菱形
    PILL,            // 药丸形
    HEART,           // 心形
    FLOWER,          // 花朵
    GEM;             // 宝石
    
    /**
     * 转换为 Compose Shape（含 Material3 Expressive 多边形形状）。
     *
     * 注意：Expressive 分支的 [RoundedPolygon.toShape] 是 @Composable（内部自行 remember），
     * 调用方直接调用即可，不要包进 remember {}（lesson #45）。
     */
    @Composable
    fun toShape(): Shape {
        return when (this) {
            ROUNDED_16 -> RoundedCornerShape(16.dp)
            ROUNDED_28 -> ExpressiveShapes.ExtraLarge
            CIRCLE -> CircleShape
            SQUARE -> RoundedCornerShape(0.dp)
            // Material3 Expressive 多边形形状
            else -> toRoundedPolygon()?.toShape() ?: RoundedCornerShape(16.dp)
        }
    }

    /**
     * 获取 Material3 Expressive RoundedPolygon（仅对 Expressive 形状有效）
     */
    private fun toRoundedPolygon(): RoundedPolygon? {
        return when (this) {
            SUNNY -> MaterialShapes.Sunny
            COOKIE_9_SIDED -> MaterialShapes.Cookie9Sided
            SOFT_BURST -> MaterialShapes.SoftBurst
            OVAL -> MaterialShapes.Oval
            HEXAGON -> MaterialShapes.Cookie6Sided
            DIAMOND -> MaterialShapes.Diamond
            PILL -> MaterialShapes.Pill
            HEART -> MaterialShapes.Heart
            FLOWER -> MaterialShapes.Flower
            GEM -> MaterialShapes.Gem
            else -> null
        }
    }
    
    /**
     * 获取显示名称的字符串资源 ID（支持应用内即时切语言——硬编码中文不随切换）。
     */
    @StringRes
    fun getDisplayNameRes(): Int {
        return when (this) {
            ROUNDED_16 -> R.string.poster_shape_rounded_16
            ROUNDED_28 -> R.string.poster_shape_rounded_28
            CIRCLE -> R.string.poster_shape_circle
            SQUARE -> R.string.poster_shape_square
            SUNNY -> R.string.poster_shape_sunny
            COOKIE_9_SIDED -> R.string.poster_shape_cookie
            SOFT_BURST -> R.string.poster_shape_starburst
            OVAL -> R.string.poster_shape_oval
            HEXAGON -> R.string.poster_shape_hexagon
            DIAMOND -> R.string.poster_shape_diamond
            PILL -> R.string.poster_shape_pill
            HEART -> R.string.poster_shape_heart
            FLOWER -> R.string.poster_shape_flower
            GEM -> R.string.poster_shape_gem
        }
    }
    
    companion object {
        /**
         * 获取所有标准形状
         */
        fun standardShapes(): List<PosterShape> = listOf(
            ROUNDED_16, ROUNDED_28, CIRCLE, SQUARE
        )
        
        /**
         * 获取所有 Expressive 形状
         */
        fun expressiveShapes(): List<PosterShape> = listOf(
            SUNNY, COOKIE_9_SIDED, SOFT_BURST, OVAL, HEXAGON,
            DIAMOND, PILL, HEART, FLOWER, GEM
        )
        
        /**
         * 获取所有可用形状
         */
        fun allShapes(): List<PosterShape> = values().toList()
    }
}

/**
 * 歌词海报配置数据类（重构版）
 * 包含完整的自定义选项
 */
data class PosterConfig(
    // 海报风格
    val style: PosterStyle = PosterStyle.CARD,
    
    // 封面形状
    val coverShape: PosterShape = PosterShape.ROUNDED_16,
    
    // 颜色主题
    val colorTheme: PosterColorTheme = PosterColorTheme.VIBRANT,
    val customBackgroundColor: Color? = null,
    val customContentColor: Color? = null,
    
    // 字体设置
    val fontWeight: PosterFontWeight = PosterFontWeight.BOLD,
    val fontSizeScale: Float = 1.0f,
    
    // 布局设置
    val lyricsAlignment: LyricsAlignment = LyricsAlignment.START,
    val watermarkPosition: WatermarkPosition = WatermarkPosition.START,
    val lineSpacingMultiplier: Float = 1.4f,
    
    // 功能开关
    val showWatermark: Boolean = true,
    val enableAutoTextColor: Boolean = true
) {
    init {
        // 验证参数范围
        require(fontSizeScale in 0.5f..1.5f) { "fontSizeScale 必须在 0.5f 到 1.5f 之间" }
        require(lineSpacingMultiplier in 1.2f..1.6f) { "lineSpacingMultiplier 必须在 1.2f 到 1.6f 之间" }
    }
}
