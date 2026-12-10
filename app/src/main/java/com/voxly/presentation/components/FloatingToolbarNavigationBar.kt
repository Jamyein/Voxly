package com.voxly.presentation.components

import androidx.compose.animation.core.animate
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.style.ExperimentalFoundationStyleApi
import androidx.compose.foundation.style.Style
import androidx.compose.foundation.style.rememberUpdatedStyleState
import androidx.compose.foundation.style.styleable
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.voxly.presentation.theme.rememberPageSpatialSpec
import com.voxly.presentation.theme.VoxlyStyles
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

/** One destination of the floating bottom bar. */
@Immutable
data class FloatingNavDestination(
    val label: String,
    val icon: ImageVector,
    val selectedIcon: ImageVector,
)

/** Corner radius of the selection capsule (`ExpressiveShapes.ExtraLarge`). */
private val IndicatorCorner = 28.dp

/**
 * Floating Pill / Capsule bottom navigation bar (M3E style) with a **finger-following
 * swipe indicator**.
 *
 * A floating capsule (translucent `surfaceContainerHigh` + a draw-phase top highlight,
 * `CircleShape`) that hugs its content width (the active pill widens to fit `[icon][label]`,
 * unused indicators are icon-only) and floats above the gesture-nav inset
 * (`WindowInsets.safeDrawing` + 16 dp lift). The capsule container's visuals (shape/clip/background)
 * live in [VoxlyStyles.floatingToolbarBarStyle] via `Modifier.styleable`. Elevation is a
 * deliberately light **ambient-only** 3 dp shadow (the directional spot term is transparent),
 * with no outline border — the highlight and ambient halo are the only edge treatments.
 *
 * Smoothness: every item animates its width from one shared `previewIndex` (hovered while
 * dragging, committed target while settling, selected at rest). Width uses `fastSpatialSpec`;
 * label/icon alpha uses `defaultEffectsSpec` as in the official `NavigationBarItem`, so the
 * label fades once instead of flickering across a width threshold. The pill clips its content
 * to reveal the label progressively, with no mid-expansion ellipsis.
 *
 * **Single indicator**: one fixed-width capsule is painted BEHIND the items in every state —
 * resting, dragging and settling. Items never paint a pill of their own. The bar intercepts
 * horizontal drags; the capsule centre follows the finger 1:1 and only translates between
 * items. Hovering previews the item (filled icon / active colour) with a light haptic tick.
 * On release the item is committed (the page switches with the usual NavDisplay transition)
 * and the capsule glides into place on the same soft page spring. A fling that starts and ends
 * on the current item steps one destination in the fling direction.
 *
 * M3E styling applied:
 *   - Horizontal nav items: the label sits to the RIGHT of the icon and follows the preview
 *     indicator, fading in with the effects spec while the pill widens;
 *   - Selection is carried by the solid `primary` overlay capsule only (no outline);
 *   - Active content `onPrimary`, resting `onSurfaceVariant`.
 *
 * Modifier chain (insets first, then the lift):
 *
 * ```
 * .windowInsetsPadding(WindowInsets.safeDrawing)  // status + gesture nav
 * .padding(bottom = 16.dp)                         // extra lift above gesture nav
 * ```
 *
 * @param destinations tabs in display order (icon, filled icon, label).
 * @param selectedIndex index of the current destination.
 * @param onSelect invoked with the destination index to navigate to — from a tap or
 *   from a drag release.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class, ExperimentalFoundationStyleApi::class)
@Composable
fun FloatingToolbarNavigationBar(
    destinations: List<FloatingNavDestination>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    style: Style = Style
) {
    // Capsule container visuals (shape + clip + surfaceContainerHigh) live in
    // VoxlyStyles.floatingToolbarBarStyle, applied through Modifier.styleable.
    val styleState = rememberUpdatedStyleState(null)
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    // One shared expanded width for every item: the longest label decides it, so switching
    // expands one item by exactly what the other shrinks and the bar's edges never move.
    val textMeasurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)
    val labelWidths = remember(destinations, labelStyle, density) {
        destinations.map { destination ->
            with(density) {
                textMeasurer.measure(
                    text = AnnotatedString(destination.label),
                    style = labelStyle,
                    maxLines = 1,
                ).size.width.toDp()
            }
        }
    }
    val expandedWidth = labelWidths.maxOf { it + (24 + 8).dp + (16 * 2).dp }
    // Solid primary capsule: high-contrast selection with onPrimary content, no outline.
    val indicatorColor = MaterialTheme.colorScheme.primary
    // The capsule shares the tab/page spatial rhythm, so width, indicator and crossfade settle
    // together. Reduced motion is handled by the shared page spec.
    val settleSpec = rememberPageSpatialSpec<Float>()
    val flingThreshold = with(density) { 500.dp.toPx() }

    // Latest values captured by the long-lived pointerInput lambda below. Without these
    // the gesture handlers would keep reading the composition state of the first frame.
    val currentSelected by rememberUpdatedState(selectedIndex)
    val currentOnSelect by rememberUpdatedState(onSelect)

    // Item bounds in ROOT coordinates (updated after every layout). Stored in root space
    // so the drag layer only has to subtract the bar origin at draw time — no assumption
    // about Row padding / Modifier.padding coordinate spaces.
    val itemRects = remember { mutableStateMapOf<Int, Rect>() }
    var barOrigin by remember { mutableStateOf(Offset.Zero) }

    var dragging by remember { mutableStateOf(false) }
    var settling by remember { mutableStateOf(false) }
    var hoveredIndex by remember { mutableIntStateOf(-1) }
    var settleTargetIndex by remember { mutableIntStateOf(-1) }
    // Geometry of the drag layer, in root coordinates.
    var dragRect by remember { mutableStateOf(Rect.Zero) }
    var settleFromRect by remember { mutableStateOf(Rect.Zero) }
    // "Grab point" of the drag: the finger x it started at, and the capsule centre at that
    // moment. The capsule then follows the finger's DELTA, so it never jumps under the
    // finger when the drag starts (the finger may be anywhere on the wide active pill).
    var dragAnchorX by remember { mutableFloatStateOf(0f) }
    var dragBaseCenterX by remember { mutableFloatStateOf(0f) }
    // 0f = at the release point, 1f = docked on the committed item. Kept as plain state and
    // driven by `animate` so it can be reset to 0 synchronously — an Animatable would need a
    // suspend snapTo and the next frame would draw the previous run's settled value.
    var settleProgress by remember { mutableFloatStateOf(0f) }
    var settleJob by remember { mutableStateOf<Job?>(null) }

    // The single source of truth for both the overlay capsule and the item highlight: the
    // hovered item while dragging, the target while settling, the committed item at rest.
    val previewIndex = when {
        settling -> settleTargetIndex
        dragging -> hoveredIndex
        else -> selectedIndex
    }

    /**
     * Capsule geometry for a finger at [rootX]: the capsule keeps the shared expanded width
     * and only follows the finger horizontally. Returns the rect (root coordinates) and the
     * item that would be selected.
     *
     * Destination slots are ordered by their physical x position, not by list index, so the
     * mapping is correct in RTL layouts too (where the first dest sits on the right).
     */
    fun dragGeometry(rootX: Float): Pair<Rect, Int>? {
        if (destinations.size < 2) return null
        val rects = ArrayList<Rect>(destinations.size)
        for (index in destinations.indices) {
            rects += itemRects[index] ?: return null
        }
        val order = destinations.indices.sortedBy { rects[it].center.x }
        val centers = FloatArray(order.size) { rects[order[it]].center.x }
        val x = rootX.coerceIn(centers.first(), centers.last())
        var slot = 0
        while (slot < order.size - 2 && x > centers[slot + 1]) slot++
        val start = rects[order[slot]]
        val span = (centers[slot + 1] - centers[slot]).takeIf { it > 0f } ?: 1f
        val t = ((x - centers[slot]) / span).coerceIn(0f, 1f)
        val width = with(density) { expandedWidth.toPx() }
        val hovered = if (t < 0.5f) order[slot] else order[slot + 1]
        return Rect(
            left = x - width / 2f,
            top = start.top,
            right = x + width / 2f,
            bottom = start.bottom,
        ) to hovered
    }

    /** Move the drag layer to the finger at [localX] (bar-local coordinates). */
    fun updateDrag(localX: Float) {
        val localCenter = dragBaseCenterX + (localX - dragAnchorX)
        val geometry = dragGeometry(barOrigin.x + localCenter) ?: return
        dragRect = geometry.first
        if (geometry.second != hoveredIndex) {
            hoveredIndex = geometry.second
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }

    /** Abort a running settle (a tap or a new drag owns the bar again). */
    fun cancelSettle() {
        settleJob?.cancel()
        settleJob = null
        dragging = false
        settling = false
        settleTargetIndex = -1
        hoveredIndex = -1
    }

    /** Commit [index] and slide the indicator into that item's live bounds. */
    fun settleTo(index: Int) {
        settleJob?.cancel()
        val target = index.coerceIn(0, destinations.lastIndex)
        // If the gesture ended before any drag geometry existed (a cancel on the very first
        // frame), start the settle from the target item instead of the top-left corner.
        settleFromRect = dragRect.takeIf { it.width > 0f } ?: itemRects[target] ?: Rect.Zero
        settleTargetIndex = target
        settleProgress = 0f
        settling = true
        dragging = false
        if (target != currentSelected) {
            currentOnSelect(target)
        }
        settleJob = scope.launch {
            animate(0f, 1f, animationSpec = settleSpec) { value, _ ->
                settleProgress = value
            }
            settleProgress = 1f
            settling = false
            settleTargetIndex = -1
            hoveredIndex = -1
            settleJob = null
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            // 1. Reserve space for status bar + gesture-nav inset.
            .windowInsetsPadding(WindowInsets.safeDrawing)
            // 2. Lift the pill 16 dp above the gesture-nav top edge so it visibly floats.
            .padding(bottom = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        // Capsule container: wraps the items' content width, fully-rounded. Edge definition is
        // the ambient-only elevation below — no outline border, and the directional (spot) term
        // is disabled because at this elevation it only smeared a grey halo under the bar.
        Box(
            modifier = Modifier
                .wrapContentWidth()
                .shadow(
                    elevation = 3.dp,
                    shape = CircleShape,
                    // The Style layer already clips to the capsule; skip the extra clip layer.
                    // Ambient term uses the platform default shadow color; only the
                    // directional term is suppressed.
                    clip = false,
                    spotColor = Color.Transparent,
                )
                .styleable(styleState, VoxlyStyles.floatingToolbarBarStyle, style)
                .drawBehind {
                    // Top highlight over the translucent surface: a zero-cost glass cue.
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(Color.White.copy(alpha = 0.12f), Color.Transparent),
                        ),
                        cornerRadius = CornerRadius(size.minDimension / 2f),
                    )
                }
                .onGloballyPositioned { barOrigin = it.positionInRoot() }
                .pointerInput(destinations.size) {
                    val tracker = VelocityTracker()
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            cancelSettle()
                            dragging = true
                            tracker.resetTracking()
                            // Grab the current capsule where it is: the drag layer continues
                            // from the selected item's exact bounds and then follows the
                            // finger's movement delta. No tick for the initial grab.
                            val selectedRect = itemRects[currentSelected]
                            dragAnchorX = offset.x
                            dragBaseCenterX = if (selectedRect != null) {
                                selectedRect.center.x - barOrigin.x
                            } else {
                                offset.x
                            }
                            dragRect = selectedRect ?: Rect.Zero
                            hoveredIndex = currentSelected
                        },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            tracker.addPosition(change.uptimeMillis, change.position)
                            updateDrag(change.position.x)
                        },
                        onDragEnd = {
                            var target = hoveredIndex
                            // A flick that ends on the current item still steps one
                            // destination — that is the "swipe to switch" affordance. The
                            // step is resolved in physical-x order so RTL swipes go the
                            // visually expected way.
                            val velocity = tracker.calculateVelocity().x
                            if (target == currentSelected && abs(velocity) > flingThreshold) {
                                val order = destinations.indices
                                    .filter { itemRects.containsKey(it) }
                                    .sortedBy { itemRects[it]?.center?.x ?: 0f }
                                val position = order.indexOf(currentSelected)
                                if (position >= 0) {
                                    val step = if (velocity > 0f) 1 else -1
                                    target = order[(position + step).coerceIn(0, order.lastIndex)]
                                }
                            }
                            settleTo(if (target >= 0) target else currentSelected)
                        },
                        onDragCancel = { settleTo(currentSelected) }
                    )
                }
        ) {
            // The ONE selection capsule, painted BEHIND the items in every state. Items never
            // draw a pill of their own, so switching is a pure slide with no handoff/fade.
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .drawBehind {
                        val rect = when {
                            dragging -> dragRect
                            settling -> {
                                val target = itemRects[settleTargetIndex] ?: return@drawBehind
                                lerpRect(settleFromRect, target, settleProgress)
                            }
                            else -> itemRects[currentSelected] ?: return@drawBehind
                        }
                        if (rect.width <= 0f || rect.height <= 0f) return@drawBehind
                        val origin = barOrigin
                        val rawLocal = rect.translate(-origin.x, -origin.y)
                        // Keep the indicator width constant — only its centre follows the
                        // finger / settle interpolation, so the bar never looks like it breathes.
                        val fixedWidth = expandedWidth.toPx()
                        val local = Rect(
                            left = rawLocal.center.x - fixedWidth / 2f,
                            top = rawLocal.top,
                            right = rawLocal.center.x + fixedWidth / 2f,
                            bottom = rawLocal.bottom,
                        )
                        val corner = CornerRadius(
                            minOf(local.height / 2f, IndicatorCorner.toPx())
                        )
                        drawRoundRect(
                            color = indicatorColor,
                            topLeft = local.topLeft,
                            size = local.size,
                            cornerRadius = corner,
                        )
                    }
            )

            // Custom Row with tight arrangement + selectableGroup for accessibility.
            Row(
                modifier = Modifier
                    .wrapContentWidth()
                    // selectableGroup() lets screen readers know the items are mutually
                    // exclusive choices (the standard NavigationBar behaviour).
                    .selectableGroup()
                    // Match the 48 dp minimum touch-target guideline while staying compact.
                    .defaultMinSize(minHeight = 48.dp)
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(
                    space = 2.dp,
                    alignment = Alignment.CenterHorizontally,
                ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                destinations.forEachIndexed { index, destination ->
                    Box(
                        modifier = Modifier.onGloballyPositioned { coordinates ->
                            val position = coordinates.positionInRoot()
                            val rect = Rect(
                                left = position.x,
                                top = position.y,
                                right = position.x + coordinates.size.width,
                                bottom = position.y + coordinates.size.height,
                            )
                            if (itemRects[index] != rect) {
                                itemRects[index] = rect
                            }
                        }
                    ) {
                        FloatingNavBarItem(
                            selected = index == selectedIndex,
                            previewSelected = index == previewIndex,
                            onClick = {
                                cancelSettle()
                                currentOnSelect(index)
                            },
                            icon = destination.icon,
                            selectedIcon = destination.selectedIcon,
                            label = destination.label,
                            expandedWidth = expandedWidth,
                            labelWidth = labelWidths[index],
                        )
                    }
                }
            }
        }
    }
}

/** Linear interpolation between two rectangles (used by the release settle). */
private fun lerpRect(from: Rect, to: Rect, fraction: Float): Rect = Rect(
    left = from.left + (to.left - from.left) * fraction,
    top = from.top + (to.top - from.top) * fraction,
    right = from.right + (to.right - from.right) * fraction,
    bottom = from.bottom + (to.bottom - from.bottom) * fraction,
)
