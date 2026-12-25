package com.voxly.presentation.screens.metadata

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.withStyle
import com.voxly.R

/**
 * Shared input style for the metadata editor.
 *
 * Built on Material 3 Expressive's filled tonal text field: the official rounded shape with
 * inside labels instead of the large cut-out outlines. Resting fields sit quietly on
 * surfaceContainer; focus lifts the active field onto the cover-tinted primaryContainer and
 * switches its text, label and icons to the paired onPrimaryContainer role. Material3 animates
 * the container through the active MotionScheme, so reduced motion collapses it automatically.
 *
 * Single-line fields expose a clear action only while focused and non-empty. Long-form fields
 * (comment, lyrics) deliberately keep clearing as an editing action rather than a one-tap button.
 * The modified marker is appended as emphasized text in the label so it inherits the label's
 * state-dependent color and is announced as text by accessibility services.
 */
@Composable
internal fun MetadataTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    isModified: Boolean = false,
    singleLine: Boolean = true,
    minLines: Int = 1,
    keyboardType: KeyboardType = KeyboardType.Text,
    placeholder: String? = null,
    textStyle: TextStyle = MaterialTheme.typography.bodyLarge,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val modifiedSuffix = stringResource(R.string.field_modified)
    val labelText = remember(label, isModified, modifiedSuffix) {
        buildAnnotatedString {
            append(label)
            if (isModified) {
                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) {
                    append(modifiedSuffix)
                }
            }
        }
    }

    val colors = TextFieldDefaults.tonalColors().copy(
        focusedContainerColor = MaterialTheme.colorScheme.primaryContainer,
        focusedTextColor = MaterialTheme.colorScheme.onPrimaryContainer,
        focusedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
        focusedTrailingIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
        cursorColor = MaterialTheme.colorScheme.onPrimaryContainer,
    )
    val keyboardOptions = remember(singleLine, keyboardType) {
        KeyboardOptions(
            keyboardType = keyboardType,
            imeAction = if (singleLine) ImeAction.Next else ImeAction.Default,
        )
    }
    val showClearAction = singleLine && isFocused && value.isNotEmpty()

    TextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        textStyle = textStyle,
        label = { Text(labelText) },
        placeholder = if (placeholder != null) {
            { Text(placeholder) }
        } else {
            null
        },
        trailingIcon = if (showClearAction) {
            {
                IconButton(onClick = { onValueChange("") }) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.cd_clear_field, label),
                    )
                }
            }
        } else {
            null
        },
        singleLine = singleLine,
        minLines = if (singleLine) 1 else minLines,
        keyboardOptions = keyboardOptions,
        interactionSource = interactionSource,
        shape = TextFieldDefaults.roundedShape,
        colors = colors,
    )
}
