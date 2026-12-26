package com.voxly.presentation.components.indexbar

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.voxly.R
import com.voxly.presentation.components.scrollbar.ScrollbarState
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Width of the trailing strip owned by the index bar, and its horizontal touch target.
 * Lists that show the bar end their content at this strip via [alphabetIndexContentPadding],
 * so nothing sits underneath the letters and the list's own trailing margin is folded into
 * the strip instead of being added on top of it.
 *
 * Kept deliberately slim (the letters are ~8dp wide): every dp here is taken from the
 * list's trailing margin, so a wider strip visibly shifts grid columns and rows away
 * from the trailing edge.
 */
val AlphabetIndexBarWidth: Dp = 20.dp

/**
 * Trailing content padding for a list that shows the index bar. The bar's strip owns the
 * trailing edge; the list's original margin folds into it, and is never reduced when it
 * is already wider than the strip.
 *
 * @param baseEnd The list's trailing content padding when the bar is not shown.
 */
fun alphabetIndexContentPadding(baseEnd: Dp = 12.dp): Dp =
    maxOf(baseEnd, AlphabetIndexBarWidth)

/** Height of one letter row when the list is tall enough to spare it. */
private val AlphabetIndexLetterHeight: Dp = 18.dp

/** Circular preview bubble shown beside the bar while scrubbing. */
private val AlphabetIndexBubbleSize: Dp = 56.dp

/** Gap between the preview bubble and the bar. */
private val AlphabetIndexBubbleGap: Dp = 8.dp

/** Bubble spring stiffness (Material 3 Expressive FastEffects). */
private const val BUBBLE_STIFFNESS = 3800f

/** Smallest / largest font size for the letter column, in sp. */
private const val MIN_LETTER_SP = 8f
private const val MAX_LETTER_SP = 11f

/**
 * Always-visible A–Z index bar for an alphabetically sorted list or grid.
 *
 * - Shows the full [AlphabetIndex.entries] set; labels without items are dimmed and inert.
 * - The label of the current leading item stays highlighted as the list scrolls normally.
 * - Pressing an enabled letter jumps to its first item (animated); dragging along the bar
 *   scrubs instantly, haptics tick on every label change, and a large letter bubble follows
 *   the active row on the trailing edge.
 * - Hides itself when there is no content or the list fits on screen without scrolling.
 *
 * @param index Buckets of the displayed list, in display order.
 * @param state Read-only scroll state shared with the list/grid being indexed.
 * @param modifier Applied to the bar's root; align it to the trailing edge of the list.
 */
@Composable
fun AlphabetIndexBar(
    index: AlphabetIndex,
    state: ScrollbarState,
    modifier: Modifier = Modifier
) {
    if (!index.hasContent) return

    val isScrollable by remember(state) {
        derivedStateOf { state.isScrollable }
    }
    if (!isScrollable) return

    val entries = index.entries
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val coroutineScope = rememberCoroutineScope()
    val indexDescription = stringResource(R.string.alphabet_index_description)

    // Label currently under the finger, or null when not scrubbing.
    var activeLabel by remember { mutableStateOf<String?>(null) }
    // Last active label, kept so the bubble can fade out in place.
    var bubbleLabel by remember { mutableStateOf<String?>(null) }

    val currentLabel by remember(index, state) {
        derivedStateOf { index.labelForItem(state.leadingItemIndex) }
    }
    val highlightedLabel = activeLabel ?: currentLabel

    BoxWithConstraints(modifier = modifier.width(AlphabetIndexBarWidth)) {
        val cellHeight = minOf(AlphabetIndexLetterHeight, maxHeight / entries.size)
        val cellHeightPx = with(density) { cellHeight.toPx() }
        val barHeightPx = cellHeightPx * entries.size
        val fontSize = with(density) { (cellHeight * 0.72f).toSp().value }
            .coerceIn(MIN_LETTER_SP, MAX_LETTER_SP)
            .sp
        val letterStyle = MaterialTheme.typography.labelSmall.copy(
            fontSize = fontSize,
            lineHeight = fontSize,
            textAlign = TextAlign.Center
        )

        Column(
            modifier = Modifier
                .width(AlphabetIndexBarWidth)
                .semantics { contentDescription = indexDescription }
                .pointerInput(index, cellHeightPx) {
                    if (cellHeightPx <= 0f) return@pointerInput
                    fun entryAt(y: Float): AlphabetEntry {
                        val position = (y / cellHeightPx).toInt().coerceIn(0, entries.lastIndex)
                        return entries[position]
                    }

                    awaitEachGesture {
                        var animation: Job? = null
                        var lastLabel: String? = null
                        var dragged = false

                        fun activate(entry: AlphabetEntry, animate: Boolean) {
                            val target = entry.firstItemIndex ?: return
                            if (entry.label == lastLabel) return
                            lastLabel = entry.label
                            activeLabel = entry.label
                            bubbleLabel = entry.label
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            if (animate) {
                                animation = coroutineScope.launch { state.animateScrollToItem(target) }
                            } else {
                                animation?.cancel()
                                coroutineScope.launch { state.scrollToItem(target) }
                            }
                        }

                        try {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            // A press on an enabled letter animates; disabled letters stay inert
                            // until the finger reaches an enabled one.
                            activate(entryAt(down.position.y), animate = true)
                            down.consume()

                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) break

                                val entry = entryAt(change.position.y)
                                if (entry.firstItemIndex != null && entry.label != lastLabel) {
                                    dragged = true
                                    activate(entry, animate = false)
                                }
                                change.consume()
                            }
                        } finally {
                            if (dragged) animation?.cancel()
                            activeLabel = null
                        }
                    }
                }
        ) {
            entries.forEach { entry ->
                val enabled = entry.firstItemIndex != null
                val isHighlighted = entry.label == highlightedLabel
                Text(
                    text = entry.label,
                    style = letterStyle.copy(
                        fontWeight = if (isHighlighted) FontWeight.Bold else FontWeight.Normal
                    ),
                    color = when {
                        isHighlighted -> MaterialTheme.colorScheme.primary
                        enabled -> MaterialTheme.colorScheme.onSurfaceVariant
                        else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = DISABLED_LETTER_ALPHA)
                    },
                    modifier = Modifier
                        .width(AlphabetIndexBarWidth)
                        .height(cellHeight)
                        .wrapContentHeight(Alignment.CenterVertically)
                )
            }
        }

        if (bubbleLabel != null) {
            val anchor = bubbleLabel ?: entries.first().label
            val rowIndex = entries.indexOfFirst { it.label == anchor }.coerceAtLeast(0)
            val bubbleSizePx = with(density) { AlphabetIndexBubbleSize.toPx() }
            val bubbleGapPx = with(density) { AlphabetIndexBubbleGap.toPx() }
            val rowCenterPx = rowIndex * cellHeightPx + cellHeightPx / 2f
            val maxTopPx = (barHeightPx - bubbleSizePx).coerceAtLeast(0f)
            val bubbleTopPx = (rowCenterPx - bubbleSizePx / 2f).coerceIn(0f, maxTopPx)

            AlphabetIndexBubble(
                label = anchor,
                visible = activeLabel != null,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .offset {
                        IntOffset(
                            x = -(bubbleSizePx + bubbleGapPx).roundToInt(),
                            y = bubbleTopPx.roundToInt()
                        )
                    }
            )
        }
    }
}

/**
 * Circular preview of the active letter. Scale/alpha are animated and read only in the
 * draw lambda, so the spring frames never recompose the letter column.
 */
@Composable
private fun AlphabetIndexBubble(
    label: String,
    visible: Boolean,
    modifier: Modifier = Modifier
) {
    val scale by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = BUBBLE_STIFFNESS),
        label = "alphabetBubbleScale"
    )
    val alpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = BUBBLE_STIFFNESS),
        label = "alphabetBubbleAlpha"
    )
    Box(
        modifier = modifier
            .size(AlphabetIndexBubbleSize)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                this.alpha = alpha
            }
            .shadow(elevation = 6.dp, shape = CircleShape)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onPrimaryContainer
        )
    }
}

/** Alpha of letters that currently have no items. */
private const val DISABLED_LETTER_ALPHA = 0.25f
