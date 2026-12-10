package com.voxly.presentation.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.style.ExperimentalFoundationStyleApi
import androidx.compose.foundation.style.Style
import androidx.compose.foundation.style.rememberUpdatedStyleState
import androidx.compose.foundation.style.styleable
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.voxly.presentation.theme.VoxlyStyles

/** Pill height — a compact icon-only chip. */
private val ItemHeight = 56.dp
private val InactiveWidth = 56.dp

/**
 * Companion item for [FloatingToolbarNavigationBar].
 *
 * Horizontal nav item (M3E horizontal variant): the label sits **to the RIGHT of the icon**
 * and follows the bar's preview indicator — not just the committed page. All visuals are driven
 * by one boolean ([previewSelected]) through two monotonic progress values, mirroring the
 * official `NavigationBarItem`:
 *   - geometry (item width) uses `MotionScheme.fastSpatialSpec`;
 *   - label/icon alpha uses `MotionScheme.defaultEffectsSpec` (critically damped — no overshoot,
 *     so the label cannot flash twice when the width crosses an old visibility threshold);
 *   - content color uses `defaultEffectsSpec` as well.
 *
 * The label is always composed and the pill clips its children, so expansion reveals the text
 * instead of ellipsizing it or conditionally composing it. Reduced motion is handled by the
 * theme's `InstantMotionScheme`.
 *
 * M3E styling applied:
 *   - `pressed` squashes the pill to 0.98 with the scheme's fast-spatial spring;
 *   - Icon 24 dp, filled when active / outlined when resting, active `onPrimary` on the solid
 *     primary capsule, resting `onSurfaceVariant`;
 *   - Active label semibold (600) `onPrimary`.
 *
 * Accessibility: the click target is a `selectable` `Role.Tab` (mutually-exclusive navigation
 * choices) so TalkBack announces the selected state; the icon's content description is the
 * label until the visible label takes over.
 *
 * @param selected committed selection — used for accessibility state only.
 * @param onClick invoked when the user taps this item.
 * @param icon image vector shown when this item is not highlighted.
 * @param selectedIcon image vector shown when highlighted (typically the filled variant of
 *   [icon]).
 * @param label short label (e.g. "Files", "Albums", "Artists").
 * @param expandedWidth shared width for the highlighted pill, measured by the bar from the
 *   longest label so switching never changes the bar's total width.
 * @param labelWidth this item's own label width, so the label stays at full size while the pill
 *   clips it during expansion (no intermediate ellipsis).
 * @param previewSelected true while the bar's indicator hovers this item (during a swipe or
 *   settle, and for the selected item at rest).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class, ExperimentalFoundationStyleApi::class)
@Composable
fun FloatingNavBarItem(
    selected: Boolean,
    onClick: () -> Unit,
    icon: ImageVector,
    selectedIcon: ImageVector,
    label: String,
    expandedWidth: Dp,
    labelWidth: Dp,
    modifier: Modifier = Modifier,
    previewSelected: Boolean = false,
    style: Style = Style
) {
    val motionScheme = MaterialTheme.motionScheme
    val geometrySpec = remember(motionScheme) { motionScheme.fastSpatialSpec<Float>() }
    val alphaSpec = remember(motionScheme) { motionScheme.defaultEffectsSpec<Float>() }
    val colorSpec = remember(motionScheme) { motionScheme.defaultEffectsSpec<Color>() }

    val highlighted = previewSelected
    val geometryProgress by animateFloatAsState(
        targetValue = if (highlighted) 1f else 0f,
        animationSpec = geometrySpec,
        label = "floatingNavItemGeometry",
    )
    val alphaProgress by animateFloatAsState(
        targetValue = if (highlighted) 1f else 0f,
        animationSpec = alphaSpec,
        label = "floatingNavItemLabelAlpha",
    )
    val contentColor by animateColorAsState(
        targetValue =
            if (highlighted) MaterialTheme.colorScheme.onPrimary
            else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = colorSpec,
        label = "floatingNavItemContentColor",
    )
    // Clamped so a spring overshoot can never widen the row and move the bar's edges.
    val animatedWidth = InactiveWidth + (expandedWidth - InactiveWidth) *
        geometryProgress.coerceIn(0f, 1f)

    val interactionSource = remember { MutableInteractionSource() }
    val styleState = rememberUpdatedStyleState(interactionSource)

    Box(
        modifier = modifier
            .height(ItemHeight)
            .width(animatedWidth)
            // The fixed-width row overflows while the pill is narrow; clipping reveals the label
            // progressively instead of letting it spill outside the capsule.
            .clipToBounds()
            // No ripple / state-layer indication — `indication = null` keeps the surface
            // clean; the width squeeze, pill highlight and pressed-scale are the feedback.
            // `selectable` (not `clickable`) so TalkBack announces the tab as selected and
            // the item participates in the row's selectableGroup.
            .selectable(
                selected = selected,
                interactionSource = interactionSource,
                indication = null,
                role = Role.Tab,
                onClick = onClick
            )
            .styleable(styleState, VoxlyStyles.floatingNavBarItemStyle, style),
        contentAlignment = Alignment.CenterStart
    ) {
        Row(
            // The Style's 16.dp contentPadding supplies the icon's inset; the fixed width keeps
            // the full label measurable while the pill clips it during expansion.
            modifier = Modifier.width(expandedWidth),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = if (highlighted) selectedIcon else icon,
                // The label Text is always in the semantics tree, so the icon must not repeat
                // it — and reading the fade progress here would recompose the item every frame.
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(24.dp)
            )
            Text(
                text = label,
                // M3E type hierarchy: active label semibold (600).
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .width(labelWidth)
                    .alpha(alphaProgress)
            )
        }
    }
}
