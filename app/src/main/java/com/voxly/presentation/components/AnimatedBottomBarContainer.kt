package com.voxly.presentation.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.voxly.presentation.theme.ExpressiveAnimations

/**
 * Float-up / float-down wrapper for the floating pill bottom navigation bar.
 *
 * Show and hide are a pure vertical translation of the pill — it floats up from the bottom
 * edge and sinks back down out of view — paired with a short fade so a hide/show interrupted
 * mid-flight blends instead of popping. [AnimatedVisibility] applies the slide as a
 * render-phase graphics-layer transform, so no frame of the transition re-measures the bar.
 *
 * The pill is an overlay: the host Scaffold measures its body at full window size and the page
 * ignores the bottom slot's innerPadding, so the slot's height is invisible to the page layout.
 * That is what lets this wrapper use slide only (no expand/shrink): the content underneath
 * keeps its layout while the pill floats away over it.
 *
 * Timing and the reduced-motion policy live in the motion vocabulary
 * ([ExpressiveAnimations.bottomBarEnter] / [ExpressiveAnimations.bottomBarExit]): the active
 * MotionScheme's default spatial spring owns the travel and its fast effects spring owns the
 * fade; reduced motion collapses both to one frame.
 *
 * The hide/show decision is read from [BottomBarVisibilityController.isVisible] via the
 * [LocalBottomBarVisibilityController] provided by [ProvideBottomBarVisibilityController].
 */
@Composable
fun AnimatedBottomBarContainer(
    modifier: Modifier = Modifier,
    visible: Boolean = true,
    content: @Composable () -> Unit
) {
    val controller = LocalBottomBarVisibilityController.current
    val isVisible = visible && controller.isVisible

    // AnimatedVisibility stays composed through the exit so the pill finishes its float-down
    // before the slot drops to zero height; the slot height never affects the page layout.
    AnimatedVisibility(
        visible = isVisible,
        modifier = modifier.fillMaxWidth(),
        enter = ExpressiveAnimations.bottomBarEnter(),
        exit = ExpressiveAnimations.bottomBarExit(),
    ) {
        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
            content()
        }
    }
}
