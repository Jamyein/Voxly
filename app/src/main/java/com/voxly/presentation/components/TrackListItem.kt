package com.voxly.presentation.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.style.ExperimentalFoundationStyleApi
import androidx.compose.foundation.style.Style
import androidx.compose.foundation.style.rememberUpdatedStyleState
import androidx.compose.foundation.style.styleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.voxly.domain.model.AudioFile
import com.voxly.presentation.theme.VoxlyStyles

/**
 * Track list item for album detail screen.
 * Displays track number instead of album art, along with title and duration.
 *
 * NOTE: currently unreferenced (dead code) — kept as the reference migration of an M3
 * `Card(shape = 0.dp, surface)` into a clickable Row whose visuals (surface background,
 * square shape, content padding) are owned by [VoxlyStyles.trackListItemStyle] and applied
 * through `Modifier.styleable`; click behavior stays a `Modifier.clickable` (ripple).
 *
 * @param audioFile The audio file to display
 * @param onClick Callback when the item is clicked
 */
@OptIn(ExperimentalFoundationStyleApi::class)
@Composable
fun TrackListItem(
    audioFile: AudioFile,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: Style = Style
) {
    val rememberedOnClick = remember(audioFile) { { onClick() } }
    val interactionSource = remember { MutableInteractionSource() }
    val styleState = rememberUpdatedStyleState(interactionSource)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(
                interactionSource = interactionSource,
                onClick = rememberedOnClick
            )
            .styleable(styleState, VoxlyStyles.trackListItemStyle, style),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Track number
        Text(
            text = audioFile.metadata.trackNumber?.toString() ?: "-",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.width(32.dp)
        )

        Spacer(modifier = Modifier.width(12.dp))

        // Title and subtitle
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = audioFile.metadata.getDisplayTitle(audioFile.name),
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            // Show format info
            Text(
                text = "${audioFile.format.displayName} • ${audioFile.getFormattedDuration()}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
