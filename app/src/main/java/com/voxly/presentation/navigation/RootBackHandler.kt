package com.voxly.presentation.navigation

import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.runtime.Composable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.collect

/**
 * One back layer of a root page, in priority order (the caller passes the most superficial
 * layer first). Exactly one target is ever handled: the first [isActive] one.
 */
class RootBackTarget(
    val isActive: Boolean,
    val onBack: () -> Unit,
    /** Non-null makes this layer predictive: called with 0..1 progress while the gesture runs. */
    val onProgress: (suspend (Float) -> Unit)? = null,
    val onCancel: (suspend () -> Unit)? = null,
)

/**
 * Single back dispatcher for the root pages (Files / Albums / Artists), so system back has one
 * owner instead of several competing handlers:
 *
 * - Only the first active target handles the gesture, so a preview can never animate a layer
 *   other than the one that is actually closed.
 * - Predictive layers follow the finger through [RootBackTarget.onProgress]; non-predictive
 *   layers (selection mode, embedded detail) just fire [RootBackTarget.onBack] on commit.
 * - A disabled handler never competes with child handlers (e.g. MetadataEditor's unsaved-changes
 *   confirm), which compose later and therefore win.
 */
@Composable
fun RootPageBackHandler(targets: List<RootBackTarget>) {
    val active = targets.firstOrNull { it.isActive }
    val onProgress = active?.onProgress
    PredictiveBackHandler(enabled = onProgress != null) { progress ->
        try {
            progress.collect { event -> onProgress?.invoke(event.progress) }
            active?.onBack?.invoke()
        } catch (e: CancellationException) {
            active?.onCancel?.invoke()
        }
    }
    BackHandler(enabled = active != null && onProgress == null) {
        active?.onBack?.invoke()
    }
}
