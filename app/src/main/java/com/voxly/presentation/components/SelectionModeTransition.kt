@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.voxly.presentation.components

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntOffset

/**
 * Selection-mode enter/exit vocabulary for the file-browser song lists.
 * Every spec comes from the active M3 Expressive [androidx.compose.material3.MotionScheme],
 * so reduced motion collapses all of them to a single frame via InstantMotionScheme.
 */
object SelectionModeTransition {
    /** Swap transform for top-bar title/actions and the row trailing icon. */
    @Composable
    fun contentTransform(): ContentTransform {
        val scheme = MaterialTheme.motionScheme
        val spatial = scheme.defaultSpatialSpec<Float>()
        val effects = scheme.fastEffectsSpec<Float>()
        return (fadeIn(animationSpec = effects) + scaleIn(animationSpec = spatial, initialScale = 0.85f)) togetherWith
            (fadeOut(animationSpec = effects) + scaleOut(animationSpec = spatial, targetScale = 0.85f))
    }

    @Composable
    fun toolbarEnter(): EnterTransition {
        val scheme = MaterialTheme.motionScheme
        val spatial = scheme.defaultSpatialSpec<IntOffset>()
        val effects = scheme.fastEffectsSpec<Float>()
        return slideInVertically(animationSpec = spatial) { it / 2 } + fadeIn(animationSpec = effects)
    }

    @Composable
    fun toolbarExit(): ExitTransition {
        val scheme = MaterialTheme.motionScheme
        val spatial = scheme.defaultSpatialSpec<IntOffset>()
        val effects = scheme.fastEffectsSpec<Float>()
        return slideOutVertically(animationSpec = spatial) { it / 2 } + fadeOut(animationSpec = effects)
    }

    @Composable
    fun <T> spatialSpec(): FiniteAnimationSpec<T> = MaterialTheme.motionScheme.defaultSpatialSpec()
}

/** Light haptic tick on selection-mode enter/exit; skips the initial composition. */
@Composable
fun SelectionModeHaptics(active: Boolean) {
    val haptic = LocalHapticFeedback.current
    var initialized by remember { mutableStateOf(false) }
    LaunchedEffect(active) {
        if (initialized) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        initialized = true
    }
}
