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
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.navigationevent.NavigationEvent

/**
 * Material Design 3 Expressive motion — one vocabulary, one source of truth.
 *
 * Everything here derives from the single [MotionScheme] applied in [MP3TagTheme] via
 * `MaterialTheme.motionScheme` (default: `MotionScheme.expressive()`). Swap the scheme in
 * Theme.kt and every animation in the app follows — per the M3 Expressive motion-model
 * (Level 1: "use a default motion scheme").
 *
 * **Page-transition taxonomy**: every route in the nav host is classified into a
 * [PageTransitionType] by its navigation semantics (tabs = directionless, lateral pushes,
 * shared-element pages, hero pages). Each type's full transition set — forward enter/exit,
 * pop enter/exit, and the predictive-back transform — is assembled by
 * [ExpressiveAnimations.pageTransitions]. The predictive variant is direction-aware for
 * lateral routes (it mirrors the back-swipe edge) and directionless otherwise, so the back
 * gesture never fights the forward transition's language.
 *
 * Speed mapping follows the M3 motion-physics spec:
 * - **slow** — full-screen page transitions (spatial + effects)
 * - **fast** — small components, list items, dialogs (spatial + effects)
 * - **emphasized** — the app's hero moments (album/artist detail): slower travel than the
 *   slow tier (stiffness 140 vs 200) with a deeper, critically damped fade. The MotionScheme
 *   only exposes default/fast/slow, so this is the M3 Level-2/3 custom-scheme pattern
 *   applied to showcase pages only.
 * - **tween** — gestures (predictive back) are time-based, not springs
 *
 * Reduced motion: when the system animation scale is 0 (Settings → "Remove animations"),
 * [LocalReducedMotion] flips true. All spring-scheme specs collapse via [InstantMotionScheme]
 * (swapped at the theme root), the hardcoded specs below return [EnterTransition.None] /
 * [ExitTransition.None] / instant bounds, and the adaptive large-screen panes follow too
 * (their bounds spec is the scheme's `defaultSpatialSpec`, see [rememberPaneBoundsAnimationSpec]).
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

/** Predictive-back gesture curve per M3 spec. */
private val PredictiveBackInterpolator = CubicBezierEasing(0.1f, 0.1f, 0f, 1f)

private val PredictiveBackTween = tween<Float>(
    durationMillis = 400,
    easing = PredictiveBackInterpolator,
)

private val PredictiveBackTweenSlide = tween<IntOffset>(
    durationMillis = 400,
    easing = PredictiveBackInterpolator,
)

/**
 * Page-level fade spring: critically damped so alpha never overshoots (a bouncy spring would make
 * fade-out rebound and flicker), same stiffness as the slow spatial spring (200) so the fade and
 * the scale/slide converge together — one coherent motion instead of a fast fade followed by a
 * lingering slide.
 */
private val PageFadeSpring = spring<Float>(
    dampingRatio = 1f,
    stiffness = 200f,
)

/**
 * Emphasized tier — app-level springs for the hero pages (album/artist detail). The
 * [MotionScheme] only exposes default/fast/slow, so "emphasized" is a custom-scheme tier
 * (M3 Level 2/3) for showcase moments: spatial travel is slower than the slow tier
 * (stiffness 140 vs 200) and the fade is deeper but still critically damped (no alpha
 * overshoot), so the zoom reads as deliberate rather than bouncy.
 */
private val EmphasizedSpatialSpring = spring<Float>(
    dampingRatio = 0.8f,
    stiffness = 140f,
)

private val EmphasizedEffectsSpring = spring<Float>(
    dampingRatio = 1f,
    stiffness = 140f,
)

/**
 * Page-transition taxonomy. Each route in the nav host is classified by its navigation
 * semantics; every transition in a class derives from the same specs so the app speaks one
 * motion language.
 */
enum class PageTransitionType {
    /** Directionless peer navigation — bottom tabs (Files / Albums / Artists / Settings). */
    FadePage,

    /** Lateral push navigation — settings drill-down, directory content, scan pages. */
    SharedAxisX,

    /**
     * Full-screen shared-element pages that must NOT slide (the shared-element bounds
     * animation owns the travel — a slide would fight it). Restrained tier: the metadata
     * editor, a work screen.
     */
    ContainerTransform,

    /**
     * Hero shared-element pages with emphasized motion — album & artist detail. Same
     * no-slide constraint, but slower and with more travel (scale 0.92) per the app's
     * "emphasized" tier.
     */
    EmphasizedContainer,
}

/**
 * Complete transition set for one [PageTransitionType]: forward enter/exit, pop enter/exit,
 * and the predictive-back transform. Predictive is a function of the gesture's swipe edge
 * so lateral routes mirror the direction of the back swipe while directionless routes stay
 * directionless.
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
 * overlays. All specs derive from the active [MotionScheme] (built once per scheme, not per
 * recomposition) and collapse under [LocalReducedMotion].
 */
object ExpressiveAnimations {

    // =====================================================================================
    // Page vocabulary — assembled per route by [pageTransitions]
    // =====================================================================================

    /**
     * Builds the full transition set for a [PageTransitionType]. The predictive-back
     * transforms are pre-built at composition time (the predictive lambda itself is not
     * composable); directionless types get a scale+fade predictive, lateral types get a
     * swipe-edge-aware slide.
     */
    @Composable
    fun pageTransitions(type: PageTransitionType): PageTransitions = when (type) {
        PageTransitionType.FadePage -> {
            val enter = fadePageEnter()
            val exit = fadePageExit()
            val predictive = predictiveScaleEnter(scale = 0.94f) togetherWith
                predictiveScaleExit(scale = 0.94f)
            PageTransitions(
                enter = enter,
                exit = exit,
                popEnter = enter,
                popExit = exit,
                predictive = { predictive },
            )
        }

        PageTransitionType.SharedAxisX -> {
            val enter = sharedAxisXEnter()
            val exit = sharedAxisXExit()
            val popEnter = sharedAxisXPopEnter()
            val popExit = sharedAxisXPopExit()
            val predictiveFromStart = predictiveSlideEnter(fromStart = true) togetherWith
                predictiveSlideExit(fromStart = true)
            val predictiveFromEnd = predictiveSlideEnter(fromStart = false) togetherWith
                predictiveSlideExit(fromStart = false)
            PageTransitions(
                enter = enter,
                exit = exit,
                popEnter = popEnter,
                popExit = popExit,
                predictive = { swipeEdge ->
                    if (swipeEdge == NavigationEvent.EDGE_RIGHT) predictiveFromEnd else predictiveFromStart
                },
            )
        }

        PageTransitionType.ContainerTransform -> {
            val enter = containerTransformEnter()
            val exit = containerTransformExit()
            val predictive = predictiveScaleEnter(scale = 0.94f) togetherWith
                predictiveScaleExit(scale = 0.94f)
            PageTransitions(
                enter = enter,
                exit = exit,
                popEnter = enter,
                popExit = exit,
                predictive = { predictive },
            )
        }

        PageTransitionType.EmphasizedContainer -> {
            val enter = emphasizedEnter()
            val exit = emphasizedExit()
            val predictive = predictiveScaleEnter(scale = 0.92f) togetherWith
                predictiveScaleExit(scale = 0.92f)
            PageTransitions(
                enter = enter,
                exit = exit,
                popEnter = enter,
                popExit = exit,
                predictive = { predictive },
            )
        }
    }

    // ===== Fade page — top-level tab switches (directionless, unlike shared axis) =====
    // Scale travel widened to 0.96 so tab switches read as a real depth change, not a faint
    // crossfade.

    @Composable
    private fun fadePageEnter(): EnterTransition {
        if (LocalReducedMotion.current) return EnterTransition.None
        val scheme = MaterialTheme.motionScheme
        return remember(scheme) {
            fadeIn(animationSpec = PageFadeSpring) +
                scaleIn(initialScale = 0.96f, animationSpec = scheme.slowSpatialSpec())
        }
    }

    @Composable
    private fun fadePageExit(): ExitTransition {
        if (LocalReducedMotion.current) return ExitTransition.None
        val scheme = MaterialTheme.motionScheme
        return remember(scheme) {
            fadeOut(animationSpec = PageFadeSpring) +
                scaleOut(targetScale = 0.96f, animationSpec = scheme.slowSpatialSpec())
        }
    }

    // ===== Shared Axis X — lateral navigation (settings, directory content, scan flows) =====
    // M3 guidance favors a modest slide: 1/3 of the width instead of a full-width sweep, with
    // both pages moving in the same direction (parallax) so the push feels directed but light.

    @Composable
    private fun sharedAxisXEnter(): EnterTransition {
        if (LocalReducedMotion.current) return EnterTransition.None
        val scheme = MaterialTheme.motionScheme
        return remember(scheme) {
            slideInHorizontally(
                animationSpec = scheme.slowSpatialSpec(),
                initialOffsetX = { it / 3 },
            ) + fadeIn(animationSpec = PageFadeSpring)
        }
    }

    @Composable
    private fun sharedAxisXExit(): ExitTransition {
        if (LocalReducedMotion.current) return ExitTransition.None
        val scheme = MaterialTheme.motionScheme
        return remember(scheme) {
            slideOutHorizontally(
                animationSpec = scheme.slowSpatialSpec(),
                targetOffsetX = { -it / 3 },
            ) + fadeOut(animationSpec = PageFadeSpring)
        }
    }

    @Composable
    private fun sharedAxisXPopEnter(): EnterTransition {
        if (LocalReducedMotion.current) return EnterTransition.None
        val scheme = MaterialTheme.motionScheme
        return remember(scheme) {
            slideInHorizontally(
                animationSpec = scheme.slowSpatialSpec(),
                initialOffsetX = { -it / 3 },
            ) + fadeIn(animationSpec = PageFadeSpring)
        }
    }

    @Composable
    private fun sharedAxisXPopExit(): ExitTransition {
        if (LocalReducedMotion.current) return ExitTransition.None
        val scheme = MaterialTheme.motionScheme
        return remember(scheme) {
            slideOutHorizontally(
                animationSpec = scheme.slowSpatialSpec(),
                targetOffsetX = { it / 3 },
            ) + fadeOut(animationSpec = PageFadeSpring)
        }
    }

    // ===== Container Transform (shared-element pages) — fade + scale only, no slide =====
    // A slide would fight the shared-element bounds animation. Restrained tier (metadata
    // editor): scale 0.95.

    @Composable
    private fun containerTransformEnter(): EnterTransition {
        if (LocalReducedMotion.current) return EnterTransition.None
        val scheme = MaterialTheme.motionScheme
        return remember(scheme) {
            fadeIn(animationSpec = PageFadeSpring) +
                scaleIn(initialScale = 0.95f, animationSpec = scheme.slowSpatialSpec())
        }
    }

    @Composable
    private fun containerTransformExit(): ExitTransition {
        if (LocalReducedMotion.current) return ExitTransition.None
        val scheme = MaterialTheme.motionScheme
        return remember(scheme) {
            fadeOut(animationSpec = PageFadeSpring) +
                scaleOut(targetScale = 0.95f, animationSpec = scheme.slowSpatialSpec())
        }
    }

    // ===== Emphasized Container — hero pages (album/artist detail) =====
    // Same no-slide constraint, but with the app's emphasized tier: slower spatial spring and
    // a deeper 0.92 scale so the moment reads as deliberate.

    @Composable
    private fun emphasizedEnter(): EnterTransition {
        if (LocalReducedMotion.current) return EnterTransition.None
        return remember(EmphasizedSpatialSpring) {
            fadeIn(animationSpec = EmphasizedEffectsSpring) +
                scaleIn(initialScale = 0.92f, animationSpec = EmphasizedSpatialSpring)
        }
    }

    @Composable
    private fun emphasizedExit(): ExitTransition {
        if (LocalReducedMotion.current) return ExitTransition.None
        return remember(EmphasizedSpatialSpring) {
            fadeOut(animationSpec = EmphasizedEffectsSpring) +
                scaleOut(targetScale = 0.92f, animationSpec = EmphasizedSpatialSpring)
        }
    }

    // ===== Predictive back — route-aware =====
    // Directionless types scale + fade (the M3 scale pattern); lateral types slide 1/3 in the
    // direction of the back-swipe edge (EDGE_LEFT in LTR, EDGE_RIGHT mirrored). All use the
    // M3 gesture tween (400ms cubic-bezier) so the completion follows the finger.

    @Composable
    private fun predictiveScaleEnter(scale: Float): EnterTransition {
        if (LocalReducedMotion.current) return EnterTransition.None
        return remember(scale) {
            scaleIn(initialScale = scale, animationSpec = PredictiveBackTween) +
                fadeIn(animationSpec = PredictiveBackTween)
        }
    }

    @Composable
    private fun predictiveScaleExit(scale: Float): ExitTransition {
        if (LocalReducedMotion.current) return ExitTransition.None
        return remember(scale) {
            scaleOut(targetScale = scale, animationSpec = PredictiveBackTween) +
                fadeOut(animationSpec = PredictiveBackTween)
        }
    }

    @Composable
    private fun predictiveSlideEnter(fromStart: Boolean): EnterTransition {
        if (LocalReducedMotion.current) return EnterTransition.None
        return remember(fromStart) {
            slideInHorizontally(
                animationSpec = PredictiveBackTweenSlide,
                initialOffsetX = { if (fromStart) -it / 3 else it / 3 },
            ) + fadeIn(animationSpec = PredictiveBackTween)
        }
    }

    @Composable
    private fun predictiveSlideExit(fromStart: Boolean): ExitTransition {
        if (LocalReducedMotion.current) return ExitTransition.None
        return remember(fromStart) {
            slideOutHorizontally(
                animationSpec = PredictiveBackTweenSlide,
                targetOffsetX = { if (fromStart) it / 3 else -it / 3 },
            ) + fadeOut(animationSpec = PredictiveBackTween)
        }
    }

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

    // ===== Search overlay — library search sheet dropping from the top =====
    // Fast-tier spring slide replaces the old inline tween(220/180); a spring here animates
    // translation only (no re-layout), so the slight overshoot reads as a lively drop.

    @Composable
    fun searchOverlayEnter(): EnterTransition {
        if (LocalReducedMotion.current) return EnterTransition.None
        val scheme = MaterialTheme.motionScheme
        return remember(scheme) {
            slideInVertically(
                animationSpec = scheme.fastSpatialSpec(),
                initialOffsetY = { -it },
            ) + fadeIn(animationSpec = scheme.fastEffectsSpec())
        }
    }

    @Composable
    fun searchOverlayExit(): ExitTransition {
        if (LocalReducedMotion.current) return ExitTransition.None
        val scheme = MaterialTheme.motionScheme
        return remember(scheme) {
            slideOutVertically(
                animationSpec = scheme.fastSpatialSpec(),
                targetOffsetY = { -it },
            ) + fadeOut(animationSpec = scheme.fastEffectsSpec())
        }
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

    // ===== Bottom bar slot — centralized timing =====
    // Deliberately a short tween, not a spring: the Scaffold bottomBar slot collapses to zero
    // height on hide, re-laying out the whole content underneath. A spring (even the fast
    // tier) would overshoot the slot height and cause a visible content jump; 120ms keeps the
    // hide snappy while minimizing the re-layout jank window. The number lives here, with the
    // rest of the motion vocabulary, instead of inline in the component.

    val bottomBarEnter: EnterTransition = fadeIn(tween(120)) + expandVertically(tween(120))
    val bottomBarExit: ExitTransition = fadeOut(tween(120)) + shrinkVertically(tween(120))
}

/**
 * Bounds animation spec for the adaptive large-screen panes (`ListDetailPaneScaffold` +
 * `AnimatedPane`). Uses the scheme's default spatial spring — identical to the library's
 * [androidx.compose.material3.adaptive.layout.PaneMotionDefaults] (0.8 damping / 380
 * stiffness) on the expressive scheme, so there is no visual change by default, but the panes
 * now follow the theme: a custom MotionScheme or the reduced-motion [InstantMotionScheme]
 * collapses pane motion to a single frame too.
 */
@Composable
fun rememberPaneBoundsAnimationSpec(): FiniteAnimationSpec<IntRect> =
    MaterialTheme.motionScheme.defaultSpatialSpec()

/**
 * Bounds transform for shared-element container transforms, from the active [MotionScheme]
 * (default spatial: 0.8 damping, 380 stiffness). Captured once per scheme so the spring is
 * built once, not per invocation.
 */
@Composable
fun rememberSharedElementBoundsTransform(): BoundsTransform {
    val spec = MaterialTheme.motionScheme.defaultSpatialSpec<Rect>()
    return remember(spec) { BoundsTransform { _, _ -> spec } }
}

/**
 * Bounds transform for small text shared elements (album titles, artists, names), from the
 * active [MotionScheme] fast-spatial spring (0.6 damping, 800 stiffness). Text reads best
 * when the morph is crisp and settles fast — the slower default spring makes glyphs visibly
 * "swim" across the gap between list and detail.
 */
@Composable
fun rememberSharedElementTextBoundsTransform(): BoundsTransform {
    val spec = MaterialTheme.motionScheme.fastSpatialSpec<Rect>()
    return remember(spec) { BoundsTransform { _, _ -> spec } }
}

/**
 * Bounds transform for the hero title morph: an arc below the straight line over 400ms, per
 * the shared-element customization guidance. The arc gives the headline a pleasant "dip" as
 * it travels between list and detail, matching the app's expressive personality.
 */
@Composable
fun rememberSharedElementTitleBoundsTransform(): BoundsTransform {
    val reducedMotion = LocalReducedMotion.current
    return remember {
        if (reducedMotion) {
            BoundsTransform { _, _ -> tween(durationMillis = 0) }
        } else {
            BoundsTransform { initialBounds, targetBounds ->
                keyframes {
                    durationMillis = 400
                    initialBounds at 0 using ArcMode.ArcBelow using FastOutSlowInEasing
                    targetBounds at 400
                }
            }
        }
    }
}

/**
 * Scales the modifier down while pressed, with the scheme's fast-spatial spring release.
 * Pass the same [interactionSource] the clickable uses so press state and ripple stay in sync.
 * Uses [androidx.compose.ui.composed] so this stays a plain (non-@Composable) Modifier
 * extension that can be imported anywhere.
 */
fun Modifier.scaleOnPress(
    interactionSource: MutableInteractionSource,
    pressedScale: Float = 0.96f,
    label: String = "scaleOnPress",
): Modifier = composed {
    if (LocalReducedMotion.current) {
        this
    } else {
        val isPressed by interactionSource.collectIsPressedAsState()
        val scale by animateFloatAsState(
            targetValue = if (isPressed) pressedScale else 1f,
            animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
            label = label,
        )
        Modifier.scale(scale)
    }
}
