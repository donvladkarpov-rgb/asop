package ru.asop.terminal.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import ru.asop.terminal.ui.theme.OmegaColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OmegaTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String? = null,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    singleLine: Boolean = true,
    isError: Boolean = false,
    supportingText: String? = null,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    trailingIcon: @Composable (() -> Unit)? = null,
    leadingIcon: @Composable (() -> Unit)? = null
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        enabled = enabled,
        readOnly = readOnly,
        singleLine = singleLine,
        isError = isError,
        label = label?.let { { Text(it) } },
        placeholder = placeholder?.let { { Text(it, color = OmegaColors.InkMuted) } },
        supportingText = supportingText?.let { { Text(it, color = if (isError) OmegaColors.Error else OmegaColors.InkMuted) } },
        visualTransformation = visualTransformation,
        keyboardOptions = keyboardOptions,
        trailingIcon = trailingIcon,
        leadingIcon = leadingIcon,
        shape = MaterialTheme.shapes.medium,
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = OmegaColors.Primary,
            unfocusedBorderColor = OmegaColors.InkMuted.copy(alpha = 0.25f),
            disabledBorderColor = OmegaColors.InkMuted.copy(alpha = 0.2f),
            errorBorderColor = OmegaColors.Error,
            focusedLabelColor = OmegaColors.Primary,
            unfocusedLabelColor = OmegaColors.InkSecondary,
            disabledLabelColor = OmegaColors.InkMuted,
            disabledTextColor = OmegaColors.Ink,
            focusedTextColor = OmegaColors.Ink,
            unfocusedTextColor = OmegaColors.Ink,
            errorTextColor = OmegaColors.Ink,
            cursorColor = OmegaColors.Primary,
            errorSupportingTextColor = OmegaColors.Error
        )
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OmegaSelectorField(
    label: String,
    value: String,
    placeholder: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    Box(modifier = modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick)) {
        OutlinedTextField(
            value = value,
            onValueChange = {},
            readOnly = true,
            enabled = false,
            label = { Text(label) },
            placeholder = { Text(placeholder, color = OmegaColors.InkMuted) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = false) },
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth(),
            colors = OutlinedTextFieldDefaults.colors(
                disabledBorderColor = OmegaColors.InkMuted.copy(alpha = 0.25f),
                disabledTextColor = OmegaColors.Ink,
                disabledLabelColor = OmegaColors.InkSecondary,
                disabledPlaceholderColor = OmegaColors.InkMuted,
                disabledTrailingIconColor = OmegaColors.InkMuted
            )
        )
    }
}
