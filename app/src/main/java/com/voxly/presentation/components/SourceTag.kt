package com.voxly.presentation.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.style.ExperimentalFoundationStyleApi
import androidx.compose.foundation.style.Style
import androidx.compose.foundation.style.rememberUpdatedStyleState
import androidx.compose.foundation.style.styleable
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.voxly.presentation.theme.VoxlyStyles

/**
 * Small tertiary-colored metadata tag (source name, LRC badge, etc.) shown
 * on online-search result rows. Unified so the tag styling lives in one place.
 *
 * Visuals (pill shape, tertiary container, `labelSmall` + `onTertiaryContainer`) are owned
 * by [VoxlyStyles.sourceTagStyle] and applied through `Modifier.styleable`; the label Text
 * inherits its typography/color from the Style (requires
 * `ComposeFoundationFlags.isInheritedTextStyleEnabled`, set in MP3TagApplication.onCreate).
 */
@OptIn(ExperimentalFoundationStyleApi::class)
@Composable
fun SourceTag(text: String, modifier: Modifier = Modifier, style: Style = Style) {
    val styleState = rememberUpdatedStyleState(null)
    Box(
        modifier = modifier.styleable(styleState, VoxlyStyles.sourceTagStyle, style)
    ) {
        Text(text = text)
    }
}
