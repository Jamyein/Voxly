package com.voxly.presentation.screens.metadata

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils
import com.voxly.data.local.cover.CoverPalette

/**
 * Applies the editor's dynamic cover-derived color scheme.
 *
 * The palette itself is resolved/cached by `CoverPaletteRepository` (off the main thread, shared
 * with list prewarm). This composable only maps ints to a Material color scheme; a `null` palette
 * keeps the base theme. When a palette changes, the scheme is rebuilt once — callers must not
 * swap it while a shared-element transition is running (see `MetadataEditorScreen`).
 */
@Composable
internal fun MetadataEditorDynamicTheme(
    dynamicPalette: CoverPalette?,
    content: @Composable () -> Unit
) {
    val base = MaterialTheme.colorScheme
    val dynamicColorScheme = remember(base, dynamicPalette) {
        if (dynamicPalette == null) {
            base
        } else {
            val primary = dynamicPalette.primary
            val secondary = dynamicPalette.secondary
            val tertiary = dynamicPalette.tertiary

            val primaryContainer = ColorUtils.blendARGB(primary, base.surface.toArgb(), 0.76f)
            val secondaryContainer = ColorUtils.blendARGB(secondary, base.surface.toArgb(), 0.78f)
            // M3 treats background and surface as the same neutral role. Keep them one value:
            // tinting them at different strengths made the top bar and the content Surface
            // visibly diverge under the dynamic cover palette.
            val surfaceTint = ColorUtils.blendARGB(base.surface.toArgb(), primary, 0.07f)

            base.copy(
                primary = Color(primary),
                onPrimary = Color(bestContentColor(primary)),
                primaryContainer = Color(primaryContainer),
                onPrimaryContainer = Color(bestContentColor(primaryContainer)),
                secondary = Color(secondary),
                onSecondary = Color(bestContentColor(secondary)),
                secondaryContainer = Color(secondaryContainer),
                onSecondaryContainer = Color(bestContentColor(secondaryContainer)),
                tertiary = Color(tertiary),
                onTertiary = Color(bestContentColor(tertiary)),
                surface = Color(surfaceTint),
                surfaceContainerLowest = Color(ColorUtils.blendARGB(base.surfaceContainerLowest.toArgb(), primary, 0.04f)),
                surfaceContainerLow = Color(ColorUtils.blendARGB(base.surfaceContainerLow.toArgb(), primary, 0.05f)),
                surfaceContainer = Color(ColorUtils.blendARGB(base.surfaceContainer.toArgb(), primary, 0.06f)),
                surfaceContainerHigh = Color(ColorUtils.blendARGB(base.surfaceContainerHigh.toArgb(), primary, 0.07f)),
                surfaceContainerHighest = Color(ColorUtils.blendARGB(base.surfaceContainerHighest.toArgb(), primary, 0.08f)),
                background = Color(surfaceTint),
                outline = Color(ColorUtils.blendARGB(base.outline.toArgb(), secondary, 0.28f)),
                outlineVariant = Color(ColorUtils.blendARGB(base.outlineVariant.toArgb(), secondary, 0.22f))
            )
        }
    }

    MaterialTheme(
        colorScheme = dynamicColorScheme,
        typography = MaterialTheme.typography,
        shapes = MaterialTheme.shapes,
        content = content
    )
}

private fun bestContentColor(backgroundColor: Int): Int {
    val whiteContrast = ColorUtils.calculateContrast(0xFFFFFFFF.toInt(), backgroundColor)
    val darkContrast = ColorUtils.calculateContrast(0xFF1B1B1F.toInt(), backgroundColor)
    return if (whiteContrast >= darkContrast) 0xFFFFFFFF.toInt() else 0xFF1B1B1F.toInt()
}
