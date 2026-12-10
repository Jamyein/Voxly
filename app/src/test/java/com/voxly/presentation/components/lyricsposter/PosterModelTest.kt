package com.voxly.presentation.components.lyricsposter

import org.junit.Assert.assertEquals
import org.junit.Test

/** 海报配置的纯逻辑单测：不依赖 android.graphics / Compose 运行时。 */
class PosterModelTest {

    @Test
    fun legacyStyleMapsToNewStyles() {
        assertEquals(PosterStyle.IMMERSIVE, PosterConfigMigration.style("IMMERSIVE"))
        assertEquals(PosterStyle.IMMERSIVE, PosterConfigMigration.style("NEON"))
        assertEquals(PosterStyle.EDITORIAL, PosterConfigMigration.style("EDITORIAL"))
        assertEquals(PosterStyle.EDITORIAL, PosterConfigMigration.style("TYPOGRAPHY"))
        assertEquals(PosterStyle.FILM, PosterConfigMigration.style("CARD"))
        assertEquals(PosterStyle.FILM, PosterConfigMigration.style(null))
    }

    @Test
    fun legacyThemeMapsToBackground() {
        assertEquals(PosterBackground.COVER_GRADIENT, PosterConfigMigration.background("GRADIENT"))
        assertEquals(PosterBackground.COVER_BLUR, PosterConfigMigration.background("BLURRED_COVER"))
        assertEquals(PosterBackground.COVER_BLUR, PosterConfigMigration.background("VIBRANT"))
        assertEquals(PosterBackground.COVER_BLUR, PosterConfigMigration.background(null))
    }

    @Test
    fun schemesAreDeterministicAndComplete() {
        val extracted = ColorExtractor.PosterPalette(
            colors = ColorExtractor.ExtractedColors(
                backgroundDominant = 0xFF3A6EA5.toInt(),
                contentDominant = 0xFFF2B134.toInt(),
                backgroundMuted = 0xFF5C6B73.toInt(),
                contentMuted = 0xFFFFFFFF.toInt(),
            ),
            gradientColors = emptyList(),
        )
        val first = PosterScheme.schemes(extracted)
        assertEquals(first, PosterScheme.schemes(extracted))
        assertEquals(first.toSet().size, first.size)
        val fallback = PosterScheme.schemes(null)
        assertEquals(4, fallback.size)
        assertEquals(fallback, PosterScheme.schemes(null))
    }

    @Test
    fun aspectRatiosMapToFixedExportPixels() {
        assertEquals(1080, PosterAspectRatio.SQUARE.w)
        assertEquals(1080, PosterAspectRatio.SQUARE.h)
        assertEquals(1080, PosterAspectRatio.PORTRAIT_4_5.w)
        assertEquals(1350, PosterAspectRatio.PORTRAIT_4_5.h)
        assertEquals(1080, PosterAspectRatio.PORTRAIT_3_4.w)
        assertEquals(1440, PosterAspectRatio.PORTRAIT_3_4.h)
        PosterAspectRatio.entries.forEach { r ->
            assertEquals(r.w.toFloat() / r.h, r.ratio, 0f)
        }
    }
}
