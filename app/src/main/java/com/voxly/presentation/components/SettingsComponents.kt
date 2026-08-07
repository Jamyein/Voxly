package com.voxly.presentation.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.style.ExperimentalFoundationStyleApi
import androidx.compose.foundation.style.Style
import androidx.compose.foundation.style.rememberUpdatedStyleState
import androidx.compose.foundation.style.styleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.voxly.presentation.theme.VoxlyStyles

@OptIn(ExperimentalFoundationStyleApi::class)
@Composable
fun SettingsSection(
    title: String,
    modifier: Modifier = Modifier,
    style: Style = Style,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(modifier = modifier) {
        // Section title visuals (typography + color) live in VoxlyStyles.settingsSectionTitleStyle;
        // callers can restyle every section title via the style parameter.
        val titleStyleState = rememberUpdatedStyleState(null)
        Text(
            text = title,
            modifier = Modifier
                .padding(bottom = 8.dp)
                .styleable(titleStyleState, VoxlyStyles.settingsSectionTitleStyle, style)
        )

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            content = content
        )
    }
}
