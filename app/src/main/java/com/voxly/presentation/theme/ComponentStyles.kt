@file:OptIn(ExperimentalFoundationStyleApi::class)

package com.voxly.presentation.theme

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.style.ExperimentalFoundationStyleApi
import androidx.compose.foundation.style.MutableStyleState
import androidx.compose.foundation.style.Style
import androidx.compose.foundation.style.StyleScope
import androidx.compose.foundation.style.StyleStateKey
import androidx.compose.foundation.style.animate
import androidx.compose.foundation.style.border
import androidx.compose.foundation.style.contentPadding
import androidx.compose.foundation.style.disabled
import androidx.compose.foundation.style.hovered
import androidx.compose.foundation.style.pressed
import androidx.compose.foundation.style.scale
import androidx.compose.foundation.style.selected
import androidx.compose.foundation.style.state
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Typography
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp

// ==================== Style-state model ====================

/**
 * The three theme appearances a user can choose from. `System` resolves to Light/Dark
 * at render time based on the device setting.
 */
enum class AppThemeMode { System, Light, Dark }

/**
 * Custom [StyleStateKey] carrying the theme appearance a styleable component should render as.
 *
 * Lets Style definitions react to the user's theme selection with built-in `animate {}`
 * transitions at layout/draw time instead of composition-time conditional Modifiers.
 */
val ThemeModeKey = StyleStateKey(AppThemeMode.System)

/** Read/write the resolved theme mode on a [MutableStyleState]. */
var MutableStyleState.themeMode: AppThemeMode
    get() = this[ThemeModeKey]
    set(value) {
        this[ThemeModeKey] = value
    }

/** Activates [block] only while the component's [ThemeModeKey] state equals [mode]. */
fun StyleScope.themeMode(mode: AppThemeMode, block: () -> Unit) {
    state(ThemeModeKey, block) { key, state -> state[key] == mode }
}

// ==================== Drag state (source reorder) ====================

/**
 * Whether a source card is being dragged (long-press reorder in SourceSettingsScreen).
 * Lets the drag visuals (scale lift, drop shadow, zIndex) be owned by Style definitions
 * instead of composition-time conditionals + `animate*AsState`.
 */
val DraggedKey = StyleStateKey(false)

/** Read/write the drag state on a [MutableStyleState]. */
var MutableStyleState.dragged: Boolean
    get() = this[DraggedKey]
    set(value) {
        this[DraggedKey] = value
    }

/** Activates [block] only while the component's [DraggedKey] state is true. */
fun StyleScope.dragged(block: () -> Unit) {
    state(DraggedKey, block) { key, state -> state[key] }
}

// ==================== StyleScope → theme token bridges ====================

/**
 * The active Material 3 [ColorScheme], readable from any Style definition.
 *
 * Style lambdas run inside their own observation scope (layout/draw phase), so reading the
 * scheme here reacts to theme changes with minimal invalidation instead of recomposition.
 */
val StyleScope.materialColorScheme: ColorScheme
    get() = MaterialTheme.LocalMaterialTheme.currentValue.colorScheme

/** Active M3 typography, readable from Style definitions. */
val StyleScope.materialTypography: Typography
    get() = MaterialTheme.LocalMaterialTheme.currentValue.typography

/**
 * Active M3 [MotionScheme], readable from Style definitions so `animate {}` blocks can reuse
 * the app's motion tokens instead of constant spring specs. Theme.kt swaps this to
 * `InstantMotionScheme` under reduced motion, so Styles animations collapse to a single frame
 * automatically (same policy as the hardcoded animations in Motion.kt).
 */
val StyleScope.voxlyMotion: MotionScheme
    get() = MaterialTheme.LocalMaterialTheme.currentValue.motionScheme

/**
 * Voxly's custom gradient palette (CompositionLocal-backed), readable from Style definitions.
 * NOTE: as of this change the GradientColors tokens have NO production consumer (they are
 * provided in Theme.kt but no component renders them) — the bridge + [gradientBackground]
 * exist so future Style definitions can use them without reading the CompositionLocal at
 * composition time.
 */
val StyleScope.voxlyGradientColors: GradientColors
    get() = LocalGradientColors.currentValue

/**
 * Sets the background to a linear gradient built from the named [GradientColor] role's token
 * colors (e.g. `gradientBackground(GradientColor.PRIMARY)`). Callers needing a specific
 * direction can construct their own `Brush` from [voxlyGradientColors] instead.
 */
fun StyleScope.gradientBackground(role: GradientColor) {
    background(Brush.linearGradient(voxlyGradientColors.forColor(role)))
}

/** Voxly's custom app-level background theme (CompositionLocal-backed). */
val StyleScope.voxlyBackgroundTheme: BackgroundTheme
    get() = LocalBackgroundTheme.currentValue

/** Voxly's custom icon-tint theme (CompositionLocal-backed). */
val StyleScope.voxlyTintTheme: TintTheme
    get() = LocalTintTheme.currentValue

// ==================== Component styles ====================

/**
 * Voxly component styles — the Styles API bridge between theme tokens and components.
 *
 * Styles own the visual/interactive properties (background, shape, borders, scale, content
 * padding) that were previously hardcoded per composable. Predefined interaction states
 * (`selected`, `pressed`, `hovered`, `disabled`) and the custom [ThemeModeKey] state switch
 * visuals with built-in `animate {}` at layout/draw time, skipping recomposition.
 */
object VoxlyStyles {
    /**
     * Theme-selector card. Morphs its background between the light/dark schemes based on
     * the resolved [ThemeModeKey] state, so selecting a theme animates the preview.
     */
    val themeSelectorCard: Style = Style {
        shape(ExpressiveShapes.Large)
        contentPadding(16.dp)
        themeMode(AppThemeMode.Light) {
            animate(spec = spring(dampingRatio = Spring.DampingRatioNoBouncy)) {
                background(ExpressiveLightColorScheme.surfaceContainer)
            }
        }
        themeMode(AppThemeMode.Dark) {
            animate(spec = spring(dampingRatio = Spring.DampingRatioNoBouncy)) {
                background(ExpressiveDarkColorScheme.surfaceContainer)
            }
        }
    }

    /**
     * Single theme-mode tile. Selection/press/hover feedback is fully Style-driven:
     * `selected` lifts the tile with a primary border + container, `pressed` squashes it.
     */
    val themeTile: Style = Style {
        shape(ExpressiveShapes.Medium)
        background(materialColorScheme.surfaceContainerHighest)
        contentPadding(10.dp)
        pressed {
            animate(spec = spring(dampingRatio = Spring.DampingRatioMediumBouncy)) {
                scale(0.97f)
            }
        }
        hovered {
            animate {
                background(materialColorScheme.surfaceContainerHigh)
            }
        }
        selected {
            animate(spec = spring(dampingRatio = Spring.DampingRatioMediumBouncy)) {
                background(materialColorScheme.primaryContainer)
                border(2.dp, materialColorScheme.primary)
                scale(1.03f)
            }
        }
    }

    /**
     * Shared default for M3-based settings rows. M3 components draw their own surface
     * (not Style-able), so the default adds the interaction states M3 rows can't express
     * (disabled fade) and is the caller override point via each row's `style` parameter.
     */
    val settingsRowStyle: Style = Style {
        disabled {
            alpha(0.5f)
        }
    }

    /**
     * Press feedback for interactive tiles/rows: scales down while pressed with the scheme's
     * fast-spatial spring. Replaces the `Modifier.scaleOnPress` composed modifier (Motion.kt) —
     * the pressed state drives the scale at layout/draw phase (no recomposition). Under reduced
     * motion the motion scheme collapses to instant specs, so the scale snaps instead of
     * animating (consistent with the app's reduced-motion policy).
     */
    val pressFeedbackStyle: Style = Style {
        pressed {
            animate(spec = voxlyMotion.fastSpatialSpec()) {
                scale(0.96f)
            }
        }
    }

    /**
     * Source-reorder card (SourceSettingsScreen). The dragged card scales up 1.02, lifts
     * with a painted drop shadow and sits above siblings (zIndex) — all driven by the
     * custom [DraggedKey] state at layout/draw phase (no recomposition, no animate*AsState).
     * The drag OFFSET stays a modifier (continuous gesture data). The 8.dp M3 elevation →
     * dropShadow(radius 8, offset 4, alpha .25) mapping is an approximation (painted vs
     * platform elevation shadow) — tune the Shadow params or revert to the M3 elevation
     * param if the lift reads differently. A fully-disabled source fades via the built-in
     * `disabled` state (isEnabled = !allDisabled at the call site).
     */
    val sourceCardStyle: Style = Style {
        dragged {
            animate(spec = voxlyMotion.defaultSpatialSpec()) {
                scale(1.02f)
            }
            animate(spec = voxlyMotion.slowSpatialSpec()) {
                dropShadow(
                    Shadow(
                        offset = DpOffset(0.dp, 4.dp),
                        radius = 8.dp,
                        color = Color.Black.copy(alpha = 0.25f)
                    )
                )
            }
            zIndex(1f)
        }
        disabled {
            alpha(0.55f)
        }
    }

    /**
     * Settings-section header title. Moves the title's typography/color tokens into a Style
     * so callers can restyle every section title through the `style` parameter.
     */
    val settingsSectionTitleStyle: Style = Style {
        textStyle(materialTypography.titleSmall)
        contentColor(materialColorScheme.onSurfaceVariant)
    }

    /**
     * Secondary/supporting text look (list-row artist · album lines, file info): bodySmall +
     * onSurfaceVariant. Child Text composables inherit these via the
     * isInheritedTextStyleEnabled flag unless they pass explicit style/color (direct args win).
     * The explicit-override pattern: one child (e.g. the labelSmall/outline file-info line)
     * keeps its own style/color and only the common supporting text drops its triplets.
     */
    val supportingTextStyle: Style = Style {
        textStyle(materialTypography.bodySmall)
        contentColor(materialColorScheme.onSurfaceVariant)
    }

    /**
     * Floating bottom-bar capsule container (FloatingToolbarNavigationBar).
     * Surface → styleable: background + shape + clip are owned by the Style layer. **No
     * border**: the very light **ambient-only** elevation (a platform `Modifier.shadow` on the
     * caller — elevation shadows are behavior, not pure visuals) carries the edge. `tonalElevation`
     * is dropped — surfaceContainerHigh already encodes the elevated-container role.
     */
    val floatingToolbarBarStyle: Style = Style {
        shape(ExpressiveShapes.Circle)
        clip()
        // Translucent surface + the draw-phase top highlight in the bar read as light glass;
        // a real backdrop blur would cost a blur pass per frame, so we skip it here.
        background(materialColorScheme.surfaceContainerHigh.copy(alpha = 0.72f))
    }

    /**
     * Single floating nav item (FloatingNavBarItem). The selection capsule is drawn once by
     * the bar's overlay, so this Style only provides `pressed` squash feedback (shallower than
     * [pressFeedbackStyle]) with the scheme's fast-spatial spring. The item's animated width
     * stays a modifier (it depends on the label width measured by the bar).
     */
    val floatingNavBarItemStyle: Style = Style {
        shape(ExpressiveShapes.ExtraLarge)
        contentPadding(horizontal = 16.dp, vertical = 4.dp)
        pressed {
            animate(spec = voxlyMotion.fastSpatialSpec()) {
                scale(0.98f)
            }
        }
    }

    /**
     * Source/metadata tag pill (SourceTag). The child label Text inherits `labelSmall` +
     * `onTertiaryContainer` from this Style — requires the runtime flag
     * [androidx.compose.foundation.ComposeFoundationFlags.isInheritedTextStyleEnabled]
     * (set in MP3TagApplication.onCreate).
     */
    val sourceTagStyle: Style = Style {
        shape(ExpressiveShapes.ExtraLarge)
        background(materialColorScheme.tertiaryContainer)
        contentColor(materialColorScheme.onTertiaryContainer)
        textStyle(materialTypography.labelSmall)
        contentPadding(horizontal = 8.dp, vertical = 2.dp)
    }

    /**
     * Album-detail track row (TrackListItem). Replaces the M3 `Card(shape = 0, surface)`
     * hack — background/shape/content padding are now owned by the Style layer; the row
     * stays clickable via an explicit `clickable` modifier (behavior stays a modifier).
     */
    val trackListItemStyle: Style = Style {
        shape(ExpressiveShapes.None)
        background(materialColorScheme.surface)
        contentPadding(horizontal = 16.dp, vertical = 12.dp)
    }
}
