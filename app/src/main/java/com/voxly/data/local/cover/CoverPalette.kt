package com.voxly.data.local.cover

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.core.graphics.ColorUtils
import androidx.palette.graphics.Palette
import kotlinx.serialization.Serializable
import java.io.File
import kotlin.math.abs

/** Theme-tuned accent colors derived from one cover image. */
@Serializable
data class CoverPalette(
    val primary: Int,
    val secondary: Int,
    val tertiary: Int,
)

/**
 * Both theme variants of a cover palette, computed together so a dark/light switch never needs
 * a recomputation (the scoring/tuning differs per theme, the decoded swatches do not).
 */
@Serializable
data class CoverPaletteVariants(
    val light: CoverPalette,
    val dark: CoverPalette,
) {
    fun forDarkTheme(isDarkTheme: Boolean): CoverPalette = if (isDarkTheme) dark else light
}

/**
 * Stable identity for palette cache entries. The list prewarm and the editor lookup must derive
 * the same key for the same displayed artwork:
 * - `file:` URIs: path + mtime + size (replacing a folder cover changes the stamp);
 * - FileProvider URIs: the path embeds the SHA-256 of the bytes (`cache/covers/<hash>.jpg`), so
 *   the URI itself versions the content;
 * - other content URIs (MediaStore album art): stable per album id, so fold in the global cover
 *   cache invalidation counter to drop stale entries when the artwork is invalidated;
 * - raw bytes (user-picked / edited / online cover): size + content hash.
 */
object CoverPaletteIdentity {
    fun forModel(model: Any?): String? = when (model) {
        is Uri -> forUri(model)
        is ByteArray -> forBytes(model)
        else -> null
    }

    fun forBytes(bytes: ByteArray): String = "bytes:${bytes.size}:${bytes.contentHashCode()}"

    private fun forUri(uri: Uri): String? = when (uri.scheme) {
        "file" -> {
            val path = uri.path ?: return null
            val file = File(path)
            "file:$path:${file.lastModified()}:${file.length()}"
        }
        "content" -> {
            val authority = uri.authority.orEmpty()
            if (authority.endsWith(".fileprovider")) "uri:$uri"
            else "uri:$uri@${CoverUriProvider.cacheInvalidationVersion.value}"
        }
        else -> "uri:$uri"
    }
}

/**
 * Pure palette extraction. Callers decide the dispatcher — the repository runs this on
 * [kotlinx.coroutines.Dispatchers.Default], never on Main.
 */
internal object CoverPaletteResolver {
    private const val MAX_TARGET_SIZE = 280

    /** Extracts both theme variants from an already decoded cover bitmap. */
    fun variantsFromBitmap(source: Bitmap): CoverPaletteVariants? = runCatching {
        val bitmap = if (source.config == Bitmap.Config.HARDWARE) {
            source.copy(Bitmap.Config.ARGB_8888, false) ?: return null
        } else {
            source
        }
        val palette = Palette.from(bitmap)
            .maximumColorCount(24)
            .resizeBitmapArea(40_000)
            .addFilter { color, _ ->
                val hsl = FloatArray(3)
                ColorUtils.colorToHSL(color, hsl)
                val saturation = hsl[1]
                val lightness = hsl[2]
                saturation >= 0.08f && lightness in 0.08f..0.93f
            }
            .generate()
        val candidates = extractCandidates(palette)
        if (candidates.isEmpty()) return null
        CoverPaletteVariants(
            light = pickPalette(candidates, isDarkTheme = false),
            dark = pickPalette(candidates, isDarkTheme = true),
        )
    }.getOrNull()

    /** Decodes embedded cover bytes (downsampled to palette resolution) for palette extraction. */
    fun decodeBitmap(bytes: ByteArray): Bitmap? = runCatching {
        val boundsOptions = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, boundsOptions)

        var sampleSize = 1
        while (
            boundsOptions.outWidth / sampleSize > MAX_TARGET_SIZE ||
            boundsOptions.outHeight / sampleSize > MAX_TARGET_SIZE
        ) {
            sampleSize *= 2
        }

        val decodeOptions = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOptions)
    }.getOrNull()

    private data class PaletteCandidate(
        val color: Int,
        val hue: Float,
        val saturation: Float,
        val lightness: Float,
        val population: Int,
    )

    private fun pickPalette(candidates: List<PaletteCandidate>, isDarkTheme: Boolean): CoverPalette {
        val primaryCandidate = candidates.maxByOrNull { scorePrimary(it, candidates, isDarkTheme) } ?: candidates.first()
        val secondaryCandidate = chooseSupportingCandidate(
            candidates = candidates,
            anchorHues = listOf(primaryCandidate.hue),
            minHueDistance = 24f,
        ) ?: primaryCandidate
        val tertiaryCandidate = chooseSupportingCandidate(
            candidates = candidates,
            anchorHues = listOf(primaryCandidate.hue, secondaryCandidate.hue),
            minHueDistance = 36f,
        ) ?: secondaryCandidate

        return CoverPalette(
            primary = tuneAccent(primaryCandidate.color, isDarkTheme, isPrimary = true),
            secondary = tuneAccent(secondaryCandidate.color, isDarkTheme, isPrimary = false),
            tertiary = tuneAccent(tertiaryCandidate.color, isDarkTheme, isPrimary = false),
        )
    }

    private fun extractCandidates(palette: Palette): List<PaletteCandidate> {
        val swatches = buildList {
            palette.vibrantSwatch?.let(::add)
            palette.lightVibrantSwatch?.let(::add)
            palette.darkVibrantSwatch?.let(::add)
            palette.mutedSwatch?.let(::add)
            palette.lightMutedSwatch?.let(::add)
            palette.darkMutedSwatch?.let(::add)
            palette.dominantSwatch?.let(::add)
        }.distinctBy { it.rgb }

        return swatches.map { swatch ->
            val hsl = FloatArray(3)
            ColorUtils.colorToHSL(swatch.rgb, hsl)
            PaletteCandidate(
                color = swatch.rgb,
                hue = hsl[0],
                saturation = hsl[1],
                lightness = hsl[2],
                population = swatch.population,
            )
        }
    }

    private fun scorePrimary(
        candidate: PaletteCandidate,
        all: List<PaletteCandidate>,
        isDarkTheme: Boolean,
    ): Float {
        val maxPopulation = all.maxOfOrNull { it.population }?.toFloat()?.coerceAtLeast(1f) ?: 1f
        val normalizedPopulation = candidate.population / maxPopulation
        val targetLightness = if (isDarkTheme) 0.68f else 0.42f
        val lightnessFitness = (1f - (abs(candidate.lightness - targetLightness) / 0.5f)).coerceIn(0f, 1f)
        return (normalizedPopulation * 0.45f) + (candidate.saturation * 0.35f) + (lightnessFitness * 0.20f)
    }

    private fun chooseSupportingCandidate(
        candidates: List<PaletteCandidate>,
        anchorHues: List<Float>,
        minHueDistance: Float,
    ): PaletteCandidate? {
        return candidates
            .filter { candidate ->
                anchorHues.all { anchor -> hueDistance(candidate.hue, anchor) >= minHueDistance }
            }
            .maxByOrNull { it.saturation * 0.6f + it.population * 0.4f }
    }

    private fun hueDistance(a: Float, b: Float): Float {
        val diff = abs(a - b)
        return if (diff > 180f) 360f - diff else diff
    }

    private fun tuneAccent(
        color: Int,
        isDarkTheme: Boolean,
        isPrimary: Boolean,
    ): Int {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(color, hsl)
        val targetLightness = when {
            isPrimary && isDarkTheme -> 0.70f
            isPrimary && !isDarkTheme -> 0.42f
            !isPrimary && isDarkTheme -> 0.66f
            else -> 0.46f
        }
        val minSaturation = if (isPrimary) 0.40f else 0.26f
        val maxSaturation = if (isPrimary) 0.86f else 0.72f

        hsl[1] = hsl[1].coerceIn(minSaturation, maxSaturation)
        hsl[2] = (hsl[2] * 0.45f + targetLightness * 0.55f).coerceIn(0.20f, 0.84f)
        return ColorUtils.HSLToColor(hsl)
    }
}
