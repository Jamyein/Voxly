@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.voxly.presentation.theme

import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.ArcMode
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp

/**
 * Material Design 3 Expressive motion — one vocabulary, one source of truth.
 *
 * Every transition derives from the active [MotionScheme] tokens: spatial specs own movement
 * (slide/scale/bounds), effects specs own opacity. Routes are classified into [PageTransitionType]
 * by the token they consume; [ExpressiveAnimations.pageTransitions] assembles forward, pop and
 * predictive-back transforms from those tokens. Predictive back is the one deliberate exception:
 * the M3 back-preview curve and 35% fade-through threshold are fixed by the gesture spec.
 *
 * Reduced motion: when the system animation scale is 0 (Settings → "Remove animations"),
 * [LocalReducedMotion] flips true and the theme swaps in [InstantMotionScheme], collapsing every
 * scheme-based animation plus the hardcoded predictive-back previews to one frame.
 */

/** True when the system animation scale is 0. Provided by [MP3TagTheme] from the OS setting. */
val LocalReducedMotion = staticCompositionLocalOf { false }

/**
 * Motion scheme whose every spec is instant (`tween(0)`). Used under reduced motion: swapping the
 * active scheme makes every spring-based animation in the app (page transitions, shared-element
 * bounds, press feedback, connected-button weights, expand/collapse) collapse to one frame — the
 * M3 "swap the default motion scheme per element" (Level 3) pattern, applied at the root.
 */
val InstantMotionScheme: MotionScheme = object : MotionScheme {
    override fun <T> defaultSpatialSpec(): FiniteAnimationSpec<T> = tween(0)
    override fun <T> fastSpatialSpec(): FiniteAnimationSpec<T> = tween(0)
    override fun <T> slowSpatialSpec(): FiniteAnimationSpec<T> = tween(0)
    override fun <T> defaultEffectsSpec(): FiniteAnimationSpec<T> = tween(0)
    override fun <T> fastEffectsSpec(): FiniteAnimationSpec<T> = tween(0)
    override fun <T> slowEffectsSpec(): FiniteAnimationSpec<T> = tween(0)
}

/** Gesture curve matching the SystemUI back preview — fixed by the M3 predictive-back spec. */
private val PredictiveBackInterpolator = CubicBezierEasing(0.1f, 0.1f, 0f, 1f)

private const val PredictiveBackDurationMs = 400

/** M3 full-screen back preview fades through at 35% of gesture progress — neither page shows. */
private const val PredictiveFadeThresholdMs = (PredictiveBackDurationMs * 0.35f).toInt()

/** Exit fades out completely at the 35% threshold; enter stays invisible until that point. */
private val PredictiveExitFade = keyframes<Float> {
    durationMillis = PredictiveBackDurationMs
    1f at 0
    1f at PredictiveFadeThresholdMs - 1
    0f at PredictiveFadeThresholdMs
}

private val PredictiveEnterFade = keyframes<Float> {
    durationMillis = PredictiveBackDurationMs
    0f at 0
    0f at PredictiveFadeThresholdMs
    1f at PredictiveBackDurationMs
}

/** Shared-element pages keep the gesture curve but no fade-through threshold or page scale. */
private val PredictiveSharedFade = tween<Float>(
    durationMillis = PredictiveBackDurationMs,
    easing = PredictiveBackInterpolator,
)

private val PredictiveBackScale = tween<Float>(
    durationMillis = PredictiveBackDurationMs,
    easing = PredictiveBackInterpolator,
)

/** Exit 100%→90%, enter 110%→100% — the M3 full-screen back preview scale. */
private val FullScreenBackPreview = (
    scaleIn(initialScale = 1.1f, animationSpec = PredictiveBackScale) +
        fadeIn(animationSpec = PredictiveEnterFade)
    ) togetherWith (
    scaleOut(targetScale = 0.9f, animationSpec = PredictiveBackScale) +
        fadeOut(animationSpec = PredictiveExitFade)
    )

/** Shared-element bounds own the travel: fade only, never a second whole-page scale. */
private val SharedElementBackPreview = (
    fadeIn(animationSpec = PredictiveSharedFade)
    ) togetherWith (
    fadeOut(animationSpec = PredictiveSharedFade)
    )

private val NoBackPreview = EnterTransition.None togetherWith ExitTransition.None

/**
 * Spatial token accessor for cover bounds, shape morphs, navigation bars and adaptive panes.
 * Reads the active scheme so those elements stay on the same vocabulary as page transitions and
 * collapse under [InstantMotionScheme] when reduced motion is on.
 */
@Composable
internal fun <T> rememberPageSpatialSpec(): FiniteAnimationSpec<T> {
    val scheme = MaterialTheme.motionScheme
    return remember(scheme) { scheme.defaultSpatialSpec<T>() }
}

/**
 * Stiffness of the Expressive scheme's default / fast spatial springs. Kept for pacing parity
 * when those springs are rebuilt as critically damped below.
 */
private const val AnchoredSettleStiffness = 380f
private const val AnchoredMorphStiffness = 800f

/**
 * Critically-damped counterpart of the Expressive spatial tokens for anchored indicators — the
 * floating nav indicator sliding between slots and the shape morph it plays while held.
 *
 * The scheme's spatial tokens are deliberately under-damped (default 0.8, fast 0.6). That suits
 * free hero movement, but an indicator anchored to a slot must land exactly on it: any overshoot
 * reads as a left-right wobble that carries no meaning. Rebuilding the spring at the same
 * stiffness with [Spring.DampingRatioNoBouncy] keeps the tempo and removes the rebound. Reduced
 * motion (or an explicit [InstantMotionScheme]) collapses both to a single frame, the same policy
 * as every other token.
 */
@Composable
internal fun <T> rememberAnchoredSettleSpec(): FiniteAnimationSpec<T> =
    rememberAnchoredSpatialSpec(AnchoredSettleStiffness)

/** Fast-tier counterpart of [rememberAnchoredSettleSpec], for the held-indicator shape morph. */
@Composable
internal fun <T> rememberAnchoredMorphSpec(): FiniteAnimationSpec<T> =
    rememberAnchoredSpatialSpec(AnchoredMorphStiffness)

@Composable
private fun <T> rememberAnchoredSpatialSpec(stiffness: Float): FiniteAnimationSpec<T> {
    val scheme = MaterialTheme.motionScheme
    val reducedMotion = LocalReducedMotion.current
    return remember(scheme, reducedMotion, stiffness) {
        if (reducedMotion || scheme === InstantMotionScheme) {
            tween<T>(durationMillis = 0)
        } else {
            spring<T>(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = stiffness,
            )
        }
    }
}

/**
 * Page-transition taxonomy: the [MotionScheme] token pair each route consumes. Spatial tokens
 * own movement, effects tokens own opacity; the four tiers keep the same mapping everywhere.
 */
enum class PageTransitionType {
    /** Directionless peer navigation — bottom tabs (Files / Albums / Artists / Settings). */
    FadeEffects,

    /** Lateral push navigation — settings drill-down, directory content, scan pages. */
    DefaultSpatial,

    /**
     * Full-screen shared-element pages that must NOT slide (the shared-element bounds animation
     * owns the travel). Fast spatial/effects tier: the metadata editor, a work screen.
     */
    FastSpatial,

    /** Hero shared-element pages: slow spatial/effects tier (album/artist detail). */
    SlowSpatial,
}

/**
 * Complete transition set for one [PageTransitionType]: forward enter/exit, pop enter/exit,
 * and the predictive-back transform. The predictive preview is edge-independent — the M3
 * full-screen back gesture owns a scale + fade-through, not a left/right slide.
 */
data class PageTransitions(
    val enter: EnterTransition,
    val exit: ExitTransition,
    val popEnter: EnterTransition,
    val popExit: ExitTransition,
    val predictive: (swipeEdge: Int) -> ContentTransform,
)

/**
 * Prebuilt transitions for Navigation3, [AnimatedVisibility], the adaptive panes, and in-screen
 * overlays. Page specs come from the active [MotionScheme]; predictive-back previews are fixed by
 * the gesture spec and collapse to nothing under [LocalReducedMotion].
 */
object ExpressiveAnimations {

    // =====================================================================================
    // Page vocabulary — assembled per route by [pageTransitions]
    // =====================================================================================

    /**
     * Builds the full transition set for a [PageTransitionType]. All specs are prebuilt here
     * because the NavDisplay transition/metadata lambdas are not composable. Non-shared-element
     * routes use the M3 full-screen back preview; shared-element routes stay fade-only so the
     * bounds overlay keeps ownership of the travel.
     */
    @Composable
    fun pageTransitions(type: PageTransitionType): PageTransitions {
        val scheme = MaterialTheme.motionScheme
        val reducedMotion = LocalReducedMotion.current
        val parallaxDistancePx = with(LocalDensity.current) { 28.dp.roundToPx() }
        return remember(scheme, reducedMotion, type, parallaxDistancePx) {
            val predictive = if (reducedMotion) {
                { _: Int -> NoBackPreview }
            } else if (type == PageTransitionType.FastSpatial || type == PageTransitionType.SlowSpatial) {
                { _: Int -> SharedElementBackPreview }
            } else {
                { _: Int -> FullScreenBackPreview }
            }
            when (type) {
                PageTransitionType.FadeEffects -> {
                    val effects = scheme.defaultEffectsSpec<Float>()
                    val enter = fadeIn(animationSpec = effects)
                    val exit = fadeOut(animationSpec = effects)
                    PageTransitions(enter, exit, enter, exit, predictive)
                }

                PageTransitionType.DefaultSpatial -> {
                    val spatial = scheme.defaultSpatialSpec<IntOffset>()
                    val effects = scheme.defaultEffectsSpec<Float>()
                    PageTransitions(
                        enter = slideFadeEnter(parallaxDistancePx, spatial, effects),
                        exit = slideFadeExit(-parallaxDistancePx, spatial, effects),
                        popEnter = slideFadeEnter(-parallaxDistancePx, spatial, effects),
                        popExit = slideFadeExit(parallaxDistancePx, spatial, effects),
                        predictive = predictive,
                    )
                }

                // Shared-element pages: fade only so forward/back button transitions match the
                // predictive fade preview and page scale never stacks with shared bounds motion.
                PageTransitionType.FastSpatial -> {
                    val effects = scheme.fastEffectsSpec<Float>()
                    val enter = fadeIn(animationSpec = effects)
                    val exit = fadeOut(animationSpec = effects)
                    PageTransitions(enter, exit, enter, exit, predictive)
                }

                PageTransitionType.SlowSpatial -> {
                    val effects = scheme.slowEffectsSpec<Float>()
                    val enter = fadeIn(animationSpec = effects)
                    val exit = fadeOut(animationSpec = effects)
                    PageTransitions(enter, exit, enter, exit, predictive)
                }
            }
        }
    }

    private fun slideFadeEnter(
        offsetPx: Int,
        spatial: FiniteAnimationSpec<IntOffset>,
        effects: FiniteAnimationSpec<Float>,
    ): EnterTransition = slideInHorizontally(
        animationSpec = spatial,
        initialOffsetX = { offsetPx },
    ) + fadeIn(animationSpec = effects)

    private fun slideFadeExit(
        offsetPx: Int,
        spatial: FiniteAnimationSpec<IntOffset>,
        effects: FiniteAnimationSpec<Float>,
    ): ExitTransition = slideOutHorizontally(
        animationSpec = spatial,
        targetOffsetX = { offsetPx },
    ) + fadeOut(animationSpec = effects)

    // =====================================================================================
    // In-screen transitions
    // =====================================================================================

    // ===== Fade — dialogs, sheets, FABs, search result items =====

    @Composable
    fun fadeEnter(): EnterTransition {
        if (LocalReducedMotion.current) return EnterTransition.None
        val scheme = MaterialTheme.motionScheme
        return remember(scheme) {
            fadeIn(animationSpec = scheme.fastEffectsSpec()) +
                scaleIn(initialScale = 0.95f, animationSpec = scheme.fastSpatialSpec())
        }
    }

    @Composable
    fun fadeExit(): ExitTransition {
        if (LocalReducedMotion.current) return ExitTransition.None
        val scheme = MaterialTheme.motionScheme
        return remember(scheme) {
            fadeOut(animationSpec = scheme.fastEffectsSpec()) +
                scaleOut(targetScale = 0.95f, animationSpec = scheme.fastSpatialSpec())
        }
    }

    // ===== List item enter — lazy-list rows appearing =====

    @Composable
    fun listItemEnter(): EnterTransition {
        if (LocalReducedMotion.current) return EnterTransition.None
        val scheme = MaterialTheme.motionScheme
        return remember(scheme) {
            slideInVertically(
                initialOffsetY = { it },
                animationSpec = scheme.fastSpatialSpec(),
            ) + fadeIn(animationSpec = scheme.fastEffectsSpec())
        }
    }

    // ===== Expandable sections — expand/collapse content reveal =====
    // Centralized from three duplicated inline implementations (ReplayGainSection,
    // EditHistorySheet, MetadataEditorComponents). Default spatial spring for the height,
    // default effects spring for the fade — sections follow the MotionScheme and collapse
    // to a single frame under reduced motion.

    @Composable
    fun sectionExpandEnter(): EnterTransition {
        if (LocalReducedMotion.current) return EnterTransition.None
        val scheme = MaterialTheme.motionScheme
        return remember(scheme) {
            expandVertically(animationSpec = scheme.defaultSpatialSpec()) +
                fadeIn(animationSpec = scheme.defaultEffectsSpec())
        }
    }

    @Composable
    fun sectionExpandExit(): ExitTransition {
        if (LocalReducedMotion.current) return ExitTransition.None
        val scheme = MaterialTheme.motionScheme
        return remember(scheme) {
            shrinkVertically(animationSpec = scheme.defaultSpatialSpec()) +
                fadeOut(animationSpec = scheme.defaultEffectsSpec())
        }
    }

    // ===== Top-bar title — hero-detail titles fading in/out as the page scrolls =====
    // Pure opacity (no scale — a scaled headline reads as a jump), default effects spring.

    @Composable
    fun topBarTitleEnter(): EnterTransition {
        if (LocalReducedMotion.current) return EnterTransition.None
        val scheme = MaterialTheme.motionScheme
        return remember(scheme) { fadeIn(animationSpec = scheme.defaultEffectsSpec()) }
    }

    @Composable
    fun topBarTitleExit(): ExitTransition {
        if (LocalReducedMotion.current) return ExitTransition.None
        val scheme = MaterialTheme.motionScheme
        return remember(scheme) { fadeOut(animationSpec = scheme.defaultEffectsSpec()) }
    }

    // ===== Log viewer content switch — list ⇄ detail =====
    // A mini shared-axis within the page (1/6 slide), scheme-derived like every other motion.

    @Composable
    fun logDetailEnter(): EnterTransition {
        if (LocalReducedMotion.current) return EnterTransition.None
        val scheme = MaterialTheme.motionScheme
        return remember(scheme) {
            slideInHorizontally(
                animationSpec = scheme.fastSpatialSpec(),
                initialOffsetX = { it / 6 },
            ) + fadeIn(animationSpec = scheme.fastEffectsSpec())
        }
    }

    @Composable
    fun logDetailExit(): ExitTransition {
        if (LocalReducedMotion.current) return ExitTransition.None
        val scheme = MaterialTheme.motionScheme
        return remember(scheme) {
            slideOutHorizontally(
                animationSpec = scheme.fastSpatialSpec(),
                targetOffsetX = { -it / 6 },
            ) + fadeOut(animationSpec = scheme.fastEffectsSpec())
        }
    }

    @Composable
    fun logListEnter(): EnterTransition {
        if (LocalReducedMotion.current) return EnterTransition.None
        val scheme = MaterialTheme.motionScheme
        return remember(scheme) {
            slideInHorizontally(
                animationSpec = scheme.fastSpatialSpec(),
                initialOffsetX = { -it / 6 },
            ) + fadeIn(animationSpec = scheme.fastEffectsSpec())
        }
    }

    @Composable
    fun logListExit(): ExitTransition {
        if (LocalReducedMotion.current) return ExitTransition.None
        val scheme = MaterialTheme.motionScheme
        return remember(scheme) {
            slideOutHorizontally(
                animationSpec = scheme.fastSpatialSpec(),
                targetOffsetX = { it / 6 },
            ) + fadeOut(animationSpec = scheme.fastEffectsSpec())
        }
    }

    // ===== Bottom bar slot — floating pill show/hide =====
    // The pill is an overlay: the host Scaffold measures its body at full window size and the
    // content ignores the bottom slot's innerPadding, so the slot's height never re-lays out the
    // page. That frees the transition to be a pure render-phase transform — the pill floats up
    // from the bottom edge on show and sinks back down out of view on hide (full-height travel),
    // with a short effects fade so a hide/show interrupted mid-flight blends instead of popping.
    // Spatial travel uses the default spatial token (same vertical-slide pairing as the selection
    // toolbar); reduced motion collapses both transitions to one frame.

    @Composable
    fun bottomBarEnter(): EnterTransition {
        if (LocalReducedMotion.current) return EnterTransition.None
        val scheme = MaterialTheme.motionScheme
        return remember(scheme) {
            slideInVertically(
                animationSpec = scheme.defaultSpatialSpec<IntOffset>(),
                initialOffsetY = { it },
            ) + fadeIn(animationSpec = scheme.fastEffectsSpec<Float>())
        }
    }

    @Composable
    fun bottomBarExit(): ExitTransition {
        if (LocalReducedMotion.current) return ExitTransition.None
        val scheme = MaterialTheme.motionScheme
        return remember(scheme) {
            slideOutVertically(
                animationSpec = scheme.defaultSpatialSpec<IntOffset>(),
                targetOffsetY = { it },
            ) + fadeOut(animationSpec = scheme.fastEffectsSpec<Float>())
        }
    }
}

/**
 * Bounds animation spec for adaptive panes. Uses the scheme's default spatial token so pane
 * motion shares the route/cover vocabulary and collapses under reduced motion.
 */
@Composable
fun rememberPaneBoundsAnimationSpec(): FiniteAnimationSpec<IntRect> =
    rememberPageSpatialSpec()

/**
 * Bounds transform for shared-element container transforms. Uses the scheme's default spatial
 * token so the cover, its shape morph and the destination page settle on the same frame.
 */
@Composable
fun rememberSharedElementBoundsTransform(): BoundsTransform {
    val spec = rememberPageSpatialSpec<Rect>()
    return remember(spec) { BoundsTransform { _, _ -> spec } }
}

/**
 * Rotation for an expand/collapse chevron (0 to 180 degrees), driven by the scheme's
 * default effects spring. Centralizes three duplicated inline animations; under reduced
 * motion the InstantMotionScheme spec (tween(0)) snaps it instantly.
 */
@Composable
fun rememberChevronRotation(expanded: Boolean, label: String = "chevronRotation"): Float {
    val spec = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    val rotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = spec,
        label = label,
    )
    return rotation
}
