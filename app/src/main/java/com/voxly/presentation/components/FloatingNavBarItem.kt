package com.voxly.presentation.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.voxly.presentation.theme.VoxlyStyles

/**
 * Geometry of the floating navigation bar, shared by the bar (measurement + drag geometry)
 * and its items so the measured expanded width always matches what is laid out.
 */
internal val ItemHeight = 52.dp
internal val InactiveWidth = 52.dp
internal val ItemIconSize = 24.dp
internal val ItemIconGap = 8.dp
internal val ItemHorizontalInset = 18.dp

/**
 * Label typography for both the item and the bar's width measurement. The larger, semibold
 * label is the expressive "active is louder" half of the hierarchy; inactive labels are
 * hidden by the indicator clip rather than restyled.
 */
@Composable
internal fun floatingNavLabelStyle() = MaterialTheme.typography.labelLarge.copy(
    fontWeight = FontWeight.Bold,
)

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
 *   - content color uses `defaultEffectsSpec` as well;
 *   - the highlighted icon swells to 1.08× on `fastSpatialSpec` ("size = importance"), while
 *     the label slides in a few dp from behind the icon as it fades in;
 *   - content colours come from the neutral dock's roles: active `onPrimary` on the solid
 *     `primary` chip, resting `onSurfaceVariant` on the solid `surfaceContainerHigh` shell.
 *
 * The label is always composed and the pill clips its children, so expansion reveals the text
 * instead of ellipsizing it or conditionally composing it. Reduced motion is handled by the
 * theme's `InstantMotionScheme`.
 *
 * M3E styling applied:
 *   - `pressed` squashes the pill to 0.98 with the scheme's fast-spatial spring;
 *   - Icon 24 dp, filled and enlarged when active / outlined when resting, active
 *     `onPrimary` on the chip, resting `onSurfaceVariant`;
 *   - Active label `labelLarge` bold (700) `onPrimary`.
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
    val layoutDirection = LocalLayoutDirection.current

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
    val iconScale by animateFloatAsState(
        targetValue = if (highlighted) 1.08f else 1f,
        animationSpec = geometrySpec,
        label = "floatingNavItemIconScale",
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
            // The fixed width keeps the full label measurable while the indicator clips it
            // during expansion; the inset lives inside that width so the measured expanded
            // width and the laid-out row agree exactly.
            modifier = Modifier
                .width(expandedWidth)
                .padding(horizontal = ItemHorizontalInset),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ItemIconGap)
        ) {
            Icon(
                imageVector = if (highlighted) selectedIcon else icon,
                // The label Text is always in the semantics tree, so the icon must not repeat
                // it — and reading the fade progress here would recompose the item every frame.
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier
                    .size(ItemIconSize)
                    .graphicsLayer {
                        scaleX = iconScale
                        scaleY = iconScale
                    }
            )
            Text(
                text = label,
                // M3E type hierarchy: the active label is a size step louder than the rest.
                style = floatingNavLabelStyle(),
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .width(labelWidth)
                    // Reveal from behind the icon: the label is uncovered by the expanding
                    // indicator and eases out the last few dp into place.
                    .graphicsLayer {
                        alpha = alphaProgress.coerceIn(0f, 1f)
                        translationX = (1f - alphaProgress.coerceIn(0f, 1f)) *
                            if (layoutDirection == LayoutDirection.Rtl) ItemIconGap.toPx() else -ItemIconGap.toPx()
                    }
            )
        }
    }
}
