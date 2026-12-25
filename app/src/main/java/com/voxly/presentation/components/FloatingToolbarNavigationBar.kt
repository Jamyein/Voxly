package com.voxly.presentation.components

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.voxly.presentation.theme.rememberAnchoredMorphSpec
import com.voxly.presentation.theme.rememberAnchoredSettleSpec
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

/** Corner radius the selection capsule morphs into while it is held (a "grasped pebble"). */
private val IndicatorGrabCorner = 18.dp
/** How much the selection capsule swells while held, so it reads as lifted off the shell. */
private const val IndicatorGrabScale = 1.03f
private val BarHorizontalPadding = 6.dp
private val BarVerticalPadding = 6.dp
private val ItemGap = 2.dp

/**
 * Floating Pill / Capsule bottom navigation bar (M3E style) with a **finger-following
 * swipe indicator**.
 *
 * **Neutral tonal dock** — a solid neutral capsule (`surfaceContainerHigh`, `CircleShape`)
 * that hugs its content width and floats above the gesture-nav inset
 * (`WindowInsets.safeDrawing` + 16 dp lift). Shape and clip live in
 * [VoxlyStyles.floatingToolbarBarStyle] via `Modifier.styleable`, and the solid fill is
 * applied from the live composition scheme so it always matches the chip. There is no
 * translucency, gradient, gloss or blur anywhere in the component: the dock is a quiet
 * neutral surface layer and the selected item is the single saturated `primary` chip on top,
 * so color is reserved for the active destination. Elevation is a light **ambient-only**
 * 4 dp shadow.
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
 * items. At rest the indicator is a flat `primary` pill; while held it morphs its corners toward
 * [IndicatorGrabCorner] and swells by [IndicatorGrabScale], an expressive shape-morph cue
 * that releases into the settle. Hovering previews the item (filled
 * icon / active colour) with a light haptic tick.
 * On release the item is committed (the page switches with the usual NavDisplay transition)
 * and the capsule glides into place on a critically-damped spring: it lands squarely on the
 * slot with no overshoot, because a rebound on an anchored indicator is motion without meaning.
 * A fling that starts and ends on the current item steps one destination in the fling direction.
 *
 * M3E styling applied:
 *   - Horizontal nav items: the label sits beside the icon and follows the preview indicator,
 *     easing out from behind the icon while the pill widens; the active icon swells 1.08×;
 *   - Selection is carried by the solid `primary` overlay chip only (no outline), which stays
 *     inset in the neutral shell;
 *   - Active content `onPrimary`, resting `onSurfaceVariant` — the neutral container layers
 *     support the one colorful chip, and the inflated bold label keeps the active tab's
 *     emphasis readable even for monochrome users.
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
    // Capsule container shape + clip live in VoxlyStyles.floatingToolbarBarStyle via
    // Modifier.styleable; the solid fill is applied below from the live color scheme.
    val styleState = rememberUpdatedStyleState(null)
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    // One shared expanded width for every item: the longest label decides it, so switching
    // expands one item by exactly what the other shrinks and the bar's edges never move.
    val textMeasurer = rememberTextMeasurer()
    val labelStyle = floatingNavLabelStyle()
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
    val expandedWidth = labelWidths.maxOf {
        it + ItemIconSize + ItemIconGap + ItemHorizontalInset * 2
    }
    // Read the live scheme in composition (not through the Style bridge): the in-app
    // dynamic-color setting resolves asynchronously after first frame, so the neutral shell
    // and the accent chip must both come from the current scheme.
    val colorScheme = MaterialTheme.colorScheme
    // Neutral dock layer: the elevated neutral container role, filled solidly.
    val dockColor = colorScheme.surfaceContainerHigh
    // Selection chip: the single saturated accent on the neutral dock.
    val indicatorColor = colorScheme.primary
    // Indicator motion is critically damped: the Expressive spatial tokens are under-damped
    // and would overshoot the slot, reading as a pointless left-right wobble. Stiffness keeps
    // the scheme's tempo; reduced motion still collapses both specs to a single frame.
    val settleSpec = rememberAnchoredSettleSpec<Float>()
    val grabSpec = rememberAnchoredMorphSpec<Float>()
    val flingThreshold = with(density) { 500.dp.toPx() }

    // Latest values captured by the long-lived pointerInput lambda below. Without these
    // the gesture handlers would keep reading the composition state of the first frame.
    val currentSelected by rememberUpdatedState(selectedIndex)
    val currentOnSelect by rememberUpdatedState(onSelect)
    val layoutDirection = LocalLayoutDirection.current
    val physicalOrder = remember(destinations.size, layoutDirection) {
        val indices = destinations.indices.toList()
        if (layoutDirection == LayoutDirection.Rtl) indices.asReversed() else indices
    }

    var dragging by remember { mutableStateOf(false) }
    var settling by remember { mutableStateOf(false) }
    var hoveredIndex by remember { mutableIntStateOf(-1) }
    var settleTargetIndex by remember { mutableIntStateOf(-1) }
    // Capsule geometry in bar-local coordinates. Derived from the Row's known layout rather
    // than per-frame child measurement, so the indicator never chases a moving target while
    // item widths spring toward the new selection.
    var dragRect by remember { mutableStateOf(Rect.Zero) }
    var settleFromRect by remember { mutableStateOf(Rect.Zero) }
    // "Grab point" of the drag: the finger x it started at, and the capsule centre at that
    // moment. The capsule then follows the finger's DELTA, so it never jumps under the
    // finger when the drag starts (the finger may be anywhere on the wide active pill).
    var dragAnchorX by remember { mutableFloatStateOf(0f) }
    var dragBaseCenterX by remember { mutableFloatStateOf(0f) }
    var dragReferenceHighlight by remember { mutableIntStateOf(0) }
    // 0f = at the release point, 1f = docked on the committed item. Kept as plain state and
    // driven by `animate` so it can be reset to 0 synchronously — an Animatable would need a
    // suspend snapTo and the next frame would draw the previous run's settled value.
    var settleProgress by remember { mutableFloatStateOf(0f) }
    var settleJob by remember { mutableStateOf<Job?>(null) }
    // 0f = at rest (full pill), 1f = held by a drag (pebble corner + scale swell).
    val grabProgress by animateFloatAsState(
        targetValue = if (dragging) 1f else 0f,
        animationSpec = grabSpec,
        label = "floatingNavIndicatorGrab",
    )

    // The single source of truth for both the overlay capsule and the item highlight: the
    // hovered item while dragging, the target while settling, the committed item at rest.
    val previewIndex = when {
        settling -> settleTargetIndex
        dragging -> hoveredIndex
        else -> selectedIndex
    }

    /** Static centre x (bar-local px) of the [slot]-th item from the left when [highlightedIndex] is expanded. */
    fun physicalSlotCenterPx(slot: Int, highlightedIndex: Int): Float = with(density) {
        val gap = ItemGap.toPx()
        var x = BarHorizontalPadding.toPx()
        for (s in 0 until slot) {
            x += (if (physicalOrder[s] == highlightedIndex) expandedWidth else InactiveWidth).toPx() + gap
        }
        x + (if (physicalOrder[slot] == highlightedIndex) expandedWidth else InactiveWidth).toPx() / 2f
    }

    /** Static centre x (bar-local px) of [index] when [highlightedIndex] owns the expanded width. */
    fun slotCenterPx(index: Int, highlightedIndex: Int): Float =
        physicalSlotCenterPx(physicalOrder.indexOf(index), highlightedIndex)

    /** Capsule rect (bar-local px) centred at [centerX] with the constant expanded width. */
    fun capsuleRectAt(centerX: Float): Rect {
        val width = with(density) { expandedWidth.toPx() }
        val top = with(density) { BarVerticalPadding.toPx() }
        return Rect(
            left = centerX - width / 2f,
            top = top,
            right = centerX + width / 2f,
            bottom = top + with(density) { ItemHeight.toPx() },
        )
    }

    /** Resting capsule rect for [index], whose own width is expanded. */
    fun targetRect(index: Int): Rect = capsuleRectAt(slotCenterPx(index, index))

    /**
     * Capsule geometry for a finger at [localX]: the capsule keeps the shared expanded width
     * and only follows the finger horizontally. Returns the rect (bar-local coordinates) and
     * the item that would be selected. Slot centres use [referenceHighlight] so a stationary
     * finger never sees the capsule drift as the previewed item's width animates.
     */
    fun dragGeometry(localX: Float, referenceHighlight: Int): Pair<Rect, Int>? {
        if (destinations.size < 2) return null
        val centers = physicalOrder.indices.map { physicalSlotCenterPx(it, referenceHighlight) }
        val x = localX.coerceIn(centers.first(), centers.last())
        var slot = 0
        while (slot < centers.size - 2 && x > centers[slot + 1]) slot++
        val span = (centers[slot + 1] - centers[slot]).takeIf { it > 0f } ?: 1f
        val t = ((x - centers[slot]) / span).coerceIn(0f, 1f)
        val hovered = if (t < 0.5f) physicalOrder[slot] else physicalOrder[slot + 1]
        return capsuleRectAt(x) to hovered
    }

    /** Move the drag layer to the finger at [localX] (bar-local coordinates). */
    fun updateDrag(localX: Float) {
        val localCenter = dragBaseCenterX + (localX - dragAnchorX)
        val geometry = dragGeometry(localCenter, dragReferenceHighlight) ?: return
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

    /** Commit [index] and slide the indicator into that item's resting geometry. */
    fun settleTo(index: Int) {
        // Capture the capsule's current position before cancelling the settle or clearing drag
        // state; a stale dragRect from an earlier gesture must never be reused on a tap.
        val startCenter = when {
            dragging && dragRect.width > 0f -> dragRect.center.x
            settling -> lerpRect(
                settleFromRect,
                targetRect(settleTargetIndex),
                settleProgress,
            ).center.x
            else -> targetRect(currentSelected).center.x
        }
        settleJob?.cancel()
        val target = index.coerceIn(0, destinations.lastIndex)
        settleFromRect = capsuleRectAt(startCenter)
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
        // Capsule container: wraps the items' content width, fully-rounded, filled solidly
        // from VoxlyStyles. Only the soft ambient elevation is added here; the directional
        // (spot) shadow term is disabled because it only smeared a grey halo under the bar.
        Box(
            modifier = Modifier
                .wrapContentWidth()
                .shadow(
                    elevation = 4.dp,
                    shape = CircleShape,
                    // The Style layer already clips to the capsule; skip the extra clip layer.
                    // Ambient term uses the platform default shadow color; only the
                    // directional term is suppressed.
                    clip = false,
                    spotColor = Color.Transparent,
                )
                .styleable(styleState, VoxlyStyles.floatingToolbarBarStyle, style)
                // Solid neutral fill, drawn inside the Style's capsule clip. Kept in
                // composition so it follows dynamic-color changes immediately.
                .background(dockColor)
                .pointerInput(destinations.size) {
                    val tracker = VelocityTracker()
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            // Continue from wherever the capsule currently is, even mid-settle.
                            val startCenter = if (settling) {
                                lerpRect(
                                    settleFromRect,
                                    targetRect(settleTargetIndex),
                                    settleProgress,
                                ).center.x
                            } else {
                                targetRect(currentSelected).center.x
                            }
                            dragReferenceHighlight = if (settling) settleTargetIndex else currentSelected
                            cancelSettle()
                            dragging = true
                            tracker.resetTracking()
                            // Grab the current capsule where it is: the drag layer continues
                            // from the selected item's exact bounds and then follows the
                            // finger's movement delta. No tick for the initial grab.
                            dragAnchorX = offset.x
                            dragBaseCenterX = startCenter
                            dragRect = capsuleRectAt(startCenter)
                            hoveredIndex = dragReferenceHighlight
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
                                val position = physicalOrder.indexOf(currentSelected)
                                if (position >= 0) {
                                    val step = if (velocity > 0f) 1 else -1
                                    target = physicalOrder[
                                        (position + step).coerceIn(0, physicalOrder.lastIndex)
                                    ]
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
                            settling -> lerpRect(
                                settleFromRect,
                                targetRect(settleTargetIndex),
                                settleProgress,
                            )
                            else -> targetRect(currentSelected)
                        }
                        if (rect.width <= 0f || rect.height <= 0f) return@drawBehind
                        val held = grabProgress.coerceIn(0f, 1f)
                        // While held the capsule tightens its corners and swells slightly about
                        // its centre — the indicator stays under the finger (centre unchanged).
                        val scale = 1f + (IndicatorGrabScale - 1f) * held
                        val width = rect.width * scale
                        val height = rect.height * scale
                        val topLeft = Offset(
                            rect.center.x - width / 2f,
                            rect.center.y - height / 2f,
                        )
                        // Rest corner is a full pill (half the height); held it tightens to the
                        // grab corner, an expressive shape morph on the same frame as the swell.
                        val restCorner = rect.height / 2f
                        val grabCorner = IndicatorGrabCorner.toPx()
                        val cornerRadiusPx = restCorner + (grabCorner - restCorner) * held
                        drawRoundRect(
                            color = indicatorColor,
                            topLeft = topLeft,
                            size = Size(width, height),
                            cornerRadius = CornerRadius(cornerRadiusPx),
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
                    .padding(horizontal = BarHorizontalPadding, vertical = BarVerticalPadding),
                horizontalArrangement = Arrangement.spacedBy(
                    space = ItemGap,
                    alignment = Alignment.CenterHorizontally,
                ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                destinations.forEachIndexed { index, destination ->
                    FloatingNavBarItem(
                        selected = index == selectedIndex,
                        previewSelected = index == previewIndex,
                        onClick = { settleTo(index) },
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

/** Linear interpolation between two rectangles (used by the release settle). */
private fun lerpRect(from: Rect, to: Rect, fraction: Float): Rect = Rect(
    left = from.left + (to.left - from.left) * fraction,
    top = from.top + (to.top - from.top) * fraction,
    right = from.right + (to.right - from.right) * fraction,
    bottom = from.bottom + (to.bottom - from.bottom) * fraction,
)
