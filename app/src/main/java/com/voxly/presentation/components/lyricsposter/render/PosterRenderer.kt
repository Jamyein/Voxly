package com.voxly.presentation.components.lyricsposter.render

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.ui.graphics.toArgb
import com.voxly.presentation.components.lyricsposter.PosterBackground
import com.voxly.presentation.components.lyricsposter.PosterColors
import com.voxly.presentation.components.lyricsposter.PosterConfig
import com.voxly.presentation.components.lyricsposter.PosterData
import com.voxly.presentation.components.lyricsposter.PosterStyle
import kotlin.math.max
import kotlin.math.min

/**
 * 海报的唯一绘制实现：预览（Compose Canvas）与导出（Bitmap Canvas）共用。
 * 所有尺寸以 1080px 宽为基准，按 w/1080 等比缩放；与高度相关的上限用 h 独立钳制，
 * 保证 1:1 下方块封面不挤掉歌词空间。
 */
object PosterRenderer {

    private const val WHITE = 0xFFFFFFFF.toInt()
    private const val TRANSPARENT = 0x00000000

    /** 字体族在系统字体中解析，中文回落到系统 CJK 字体，不引入字体文件。 */
    private enum class Font {
        SANS, SANS_BOLD, BLACK, LIGHT, MEDIUM, SERIF, SERIF_BOLD, MONO
    }

    private val typefaces by lazy {
        mapOf(
            Font.SANS to Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL),
            Font.SANS_BOLD to Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD),
            Font.BLACK to Typeface.create("sans-serif-black", Typeface.NORMAL),
            Font.LIGHT to Typeface.create("sans-serif-light", Typeface.NORMAL),
            Font.MEDIUM to Typeface.create("sans-serif-medium", Typeface.NORMAL),
            Font.SERIF to Typeface.create(Typeface.SERIF, Typeface.NORMAL),
            Font.SERIF_BOLD to Typeface.create(Typeface.SERIF, Typeface.BOLD),
            Font.MONO to Typeface.create(Typeface.MONOSPACE, Typeface.BOLD),
        )
    }

    /** 胶片颗粒：一次性生成的小噪声图，用 BitmapShader 平铺，绝不逐像素画。 */
    private val grain: Bitmap by lazy {
        val size = 64
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val rnd = java.util.Random(11)
        val pixels = IntArray(size * size)
        for (i in pixels.indices) {
            val a = rnd.nextInt(90)
            pixels[i] = (a shl 24) or 0x00FFFFFF
        }
        bmp.setPixels(pixels, 0, size, 0, 0, size, size)
        bmp
    }

    fun draw(
        canvas: Canvas,
        width: Int,
        height: Int,
        data: PosterData,
        config: PosterConfig,
        colors: PosterColors,
    ) {
        if (width <= 0 || height <= 0) return
        val s = width / 1080f
        canvas.save()
        drawBackground(canvas, width, height, data, config, colors)
        when (config.style) {
            PosterStyle.IMMERSIVE -> drawImmersive(canvas, width, height, s, data, config, colors)
            PosterStyle.EDITORIAL -> drawEditorial(canvas, width, height, s, data, config, colors)
            PosterStyle.FILM -> drawFilm(canvas, width, height, s, data, config, colors)
        }
        if (config.showWatermark) drawWatermark(canvas, width, height, s, colors)
        canvas.restore()
    }

    // ---------------------------------------------------------------- background

    private fun drawBackground(
        canvas: Canvas,
        w: Int,
        h: Int,
        data: PosterData,
        config: PosterConfig,
        colors: PosterColors,
    ) {
        when (config.background) {
            PosterBackground.SOLID -> canvas.drawColor(config.customBackgroundColor.toArgb())

            PosterBackground.COVER_GRADIENT -> {
                val linear = LinearGradient(
                    0f, 0f, w.toFloat(), h.toFloat(),
                    colors.background, colors.surface, Shader.TileMode.CLAMP,
                )
                canvas.drawPaint(Paint().apply { shader = linear })
                val glow = RadialGradient(
                    w * 0.5f, h * 0.12f, w * 0.75f,
                    colors.accent, TRANSPARENT, Shader.TileMode.CLAMP,
                )
                canvas.drawPaint(Paint().apply { shader = glow; alpha = 70 })
            }

            PosterBackground.COVER_BLUR -> {
                val blur = data.coverBlur
                if (blur != null) {
                    canvas.drawBitmap(
                        blur, null, RectF(0f, 0f, w.toFloat(), h.toFloat()),
                        Paint(Paint.FILTER_BITMAP_FLAG),
                    )
                } else {
                    canvas.drawColor(colors.background)
                }
                val scrim = if (colors.onBackground == WHITE) 0xA6000000.toInt() else 0x2EFFFFFF.toInt()
                canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), solid(scrim))
            }
        }
    }

    // ---------------------------------------------------------------- styles

    private fun drawImmersive(
        canvas: Canvas, w: Int, h: Int, s: Float,
        data: PosterData, config: PosterConfig, colors: PosterColors,
    ) {
        val pad = 64f * s
        val refW = 1080f * s

        if (config.decorations) {
            val glow = RadialGradient(
                refW * 0.82f, h * 0.1f, 460f * s,
                withAlpha(colors.accent, 110), TRANSPARENT, Shader.TileMode.CLAMP,
            )
            canvas.drawPaint(Paint().apply { shader = glow })
        }

        val chipH = 52f * s
        canvas.drawRoundRect(
            RectF(pad, pad, pad + 200f * s, pad + chipH),
            chipH / 2, chipH / 2, solid(colors.surface),
        )
        drawText(
            canvas, "NOW PLAYING", pad + 20f * s, pad + 34f * s,
            22f * s, colors.accent, font = Font.MONO, letterSpacing = 1.5f * s,
        )

        val coverSide = 176f * s
        data.cover?.let { cover ->
            drawCover(
                canvas, cover,
                RectF(refW - pad - coverSide, pad + 80f * s, refW - pad, pad + 80f * s + coverSide),
                24f * s,
            )
        }

        val titleY = min(h * 0.36f, pad + 360f * s)
        val contentW = (refW - 2 * pad).toInt()
        drawText(canvas, data.title, pad, titleY, 72f * s, colors.onBackground, font = Font.BLACK, width = contentW)
        val sub = listOf(data.artist, data.album).filter { it.isNotBlank() }.joinToString(" · ")
        if (sub.isNotBlank()) {
            drawText(canvas, sub, pad, titleY + 78f * s, 30f * s, colors.subtle, font = Font.MEDIUM, width = contentW)
        }

        val lyricY = titleY + 156f * s
        drawLyricBlock(
            canvas, data.lyrics, pad, lyricY, contentW,
            h - lyricY - 96f * s, 52f * s, 1.45f, colors.onBackground,
        )

        canvas.drawRect(pad, h - 74f * s, pad + 132f * s, h - 71f * s, solid(colors.accent))
    }

    private fun drawEditorial(
        canvas: Canvas, w: Int, h: Int, s: Float,
        data: PosterData, config: PosterConfig, colors: PosterColors,
    ) {
        val pad = 64f * s
        val refW = 1080f * s
        val contentW = (refW - 2 * pad).toInt()

        drawText(
            canvas, "MUSIC · ${data.album}", pad, pad + 26f * s,
            24f * s, colors.accent, font = Font.MONO, letterSpacing = 1.2f * s,
        )
        if (config.decorations) {
            drawText(
                canvas, "01", refW - pad - 112f * s, pad + 110f * s,
                96f * s, colors.subtle, font = Font.MONO, letterSpacing = 1.5f * s,
            )
        }

        val titleY = pad + 120f * s
        drawText(canvas, data.title, pad, titleY, 84f * s, colors.onBackground, font = Font.SERIF_BOLD, width = contentW)

        val coverTop = titleY + 56f * s
        val bandH = min(360f * s, h * 0.28f)
        data.cover?.let { cover ->
            drawCover(canvas, cover, RectF(pad, coverTop, refW - pad, coverTop + bandH), 6f * s)
        }

        val ruleY = coverTop + bandH + 40f * s
        canvas.drawRect(pad, ruleY, refW - pad, ruleY + 2f * s, solid(colors.accent))

        val lyricY = ruleY + 48f * s
        drawLyricBlock(
            canvas, data.lyrics, pad, lyricY, contentW,
            h - lyricY - 112f * s, 46f * s, 1.55f, colors.onBackground,
        )

        if (data.artist.isNotBlank()) {
            drawText(canvas, data.artist, pad, h - 68f * s, 28f * s, colors.onSurface, font = Font.MEDIUM, width = contentW)
        }
    }

    private fun drawFilm(
        canvas: Canvas, w: Int, h: Int, s: Float,
        data: PosterData, config: PosterConfig, colors: PosterColors,
    ) {
        val pad = 64f * s
        val refW = 1080f * s

        val coverSide = min(420f * s, h * 0.34f)
        val coverLeft = (refW - coverSide) / 2f
        val coverTop = pad + 72f * s
        val coverRect = RectF(coverLeft, coverTop, coverLeft + coverSide, coverTop + coverSide)

        if (config.decorations) {
            val leak = RadialGradient(
                refW * 0.9f, h * 0.06f, 360f * s,
                withAlpha(colors.accent, 120), TRANSPARENT, Shader.TileMode.CLAMP,
            )
            canvas.drawPaint(Paint().apply { shader = leak })

            // 片孔：沿封面上下边缘排布，左右各一列
            val holeW = 14f * s
            val holeH = 22f * s
            var y = coverTop + 16f * s
            while (y < coverTop + coverSide - holeH) {
                canvas.drawRoundRect(
                    RectF(pad * 0.35f, y, pad * 0.35f + holeW, y + holeH),
                    5f * s, 5f * s, solid(colors.subtle),
                )
                canvas.drawRoundRect(
                    RectF(refW - pad * 0.35f - holeW, y, refW - pad * 0.35f, y + holeH),
                    5f * s, 5f * s, solid(colors.subtle),
                )
                y += 56f * s
            }
        }

        data.cover?.let { drawCover(canvas, it, coverRect, 18f * s) }

        val titleY = coverTop + coverSide + 52f * s
        val contentW = (refW - 2 * pad).toInt()
        drawText(canvas, data.title, pad, titleY, 62f * s, colors.onBackground, font = Font.BLACK, width = contentW)
        if (data.artist.isNotBlank()) {
            drawText(canvas, data.artist, pad, titleY + 64f * s, 30f * s, colors.subtle, font = Font.MEDIUM, width = contentW)
        }

        val lyricY = titleY + 126f * s
        drawLyricBlock(
            canvas, data.lyrics, pad, lyricY, contentW,
            h - lyricY - 104f * s, 44f * s, 1.5f, colors.onBackground,
            align = Layout.Alignment.ALIGN_CENTER,
        )

        if (config.decorations) {
            val shader = BitmapShader(grain, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
            canvas.drawRect(
                0f, 0f, w.toFloat(), h.toFloat(),
                Paint(Paint.ANTI_ALIAS_FLAG).apply { this.shader = shader; alpha = 32 },
            )
        }
    }

    // ---------------------------------------------------------------- primitives

    /** 居中裁剪封面并圆角。 */
    private fun drawCover(canvas: Canvas, cover: Bitmap, rect: RectF, radius: Float) {
        val path = Path().apply { addRoundRect(rect, radius, radius, Path.Direction.CW) }
        canvas.save()
        canvas.clipPath(path)
        val scale = max(rect.width() / cover.width.toFloat(), rect.height() / cover.height.toFloat())
        val dx = rect.left + (rect.width() - cover.width * scale) / 2f
        val dy = rect.top + (rect.height() - cover.height * scale) / 2f
        val shader = BitmapShader(cover, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        shader.setLocalMatrix(Matrix().apply { setScale(scale, scale); postTranslate(dx, dy) })
        canvas.drawPaint(Paint(Paint.ANTI_ALIAS_FLAG).apply { this.shader = shader })
        canvas.restore()
    }

    /** 多行歌词：用 StaticLayout 正确处理 CJK 换行，字号按可用高度自适应，绝不出界。 */
    private fun drawLyricBlock(
        canvas: Canvas,
        lines: List<String>,
        x: Float,
        y: Float,
        maxWidth: Int,
        availableHeight: Float,
        preferredSize: Float,
        spacing: Float,
        color: Int,
        align: Layout.Alignment = Layout.Alignment.ALIGN_NORMAL,
    ) {
        if (lines.isEmpty() || maxWidth <= 0) return
        val text = lines.joinToString("\n")
        val rowCount = lines.size * spacing
        val fitted = if (rowCount > 0 && availableHeight > 0) {
            min(preferredSize, availableHeight / rowCount)
        } else preferredSize
        val size = fitted.coerceAtLeast(18f)
        val paint = textPaint(size, color, Font.LIGHT, letterSpacing = 0.3f)
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, maxWidth)
            .setAlignment(align)
            .setLineSpacing(0f, spacing)
            .setIncludePad(false)
            .build()
        canvas.save()
        canvas.translate(x, y)
        layout.draw(canvas)
        canvas.restore()
    }

    private fun drawText(
        canvas: Canvas,
        value: String,
        x: Float,
        baselineY: Float,
        size: Float,
        color: Int,
        font: Font = Font.SANS_BOLD,
        letterSpacing: Float = 0f,
        width: Int = 0,
    ) {
        if (value.isEmpty()) return
        val paint = textPaint(size, color, font, letterSpacing)
        val layout = StaticLayout.Builder.obtain(
            value, 0, value.length, paint,
            width.coerceAtLeast((paint.measureText(value) + 8).toInt()),
        )
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(0f, 1.05f)
            .setIncludePad(false)
            .build()
        canvas.save()
        canvas.translate(x, baselineY)
        layout.draw(canvas)
        canvas.restore()
    }

    private fun drawWatermark(canvas: Canvas, w: Int, h: Int, s: Float, colors: PosterColors) {
        val paint = textPaint(18f * s, colors.subtle, Font.MONO, letterSpacing = 1.2f * s)
        val label = "VOXLY · LYRICS POSTER"
        canvas.drawText(label, w - 24f * s - paint.measureText(label), h - 20f * s, paint)
    }

    private fun solid(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }

    private fun withAlpha(color: Int, alpha: Int): Int =
        (color and 0x00FFFFFF) or (alpha shl 24)

    private fun textPaint(size: Float, color: Int, font: Font, letterSpacing: Float = 0f): TextPaint =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size
            this.color = color
            typeface = typefaces.getValue(font)
            this.letterSpacing = letterSpacing
        }
}
