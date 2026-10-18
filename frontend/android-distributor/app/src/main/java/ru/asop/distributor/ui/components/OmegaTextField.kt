package ru.asop.distributor.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import ru.asop.distributor.ui.OmegaColors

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
    singleLine: Boolean = true
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        enabled = enabled,
        readOnly = readOnly,
        singleLine = singleLine,
        label = label?.let { { Text(it) } },
        placeholder = placeholder?.let { { Text(it, color = OmegaColors.InkMuted) } },
        shape = MaterialTheme.shapes.medium,
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = OmegaColors.Primary,
            unfocusedBorderColor = OmegaColors.InkMuted.copy(alpha = 0.25f),
            focusedLabelColor = OmegaColors.Primary,
            unfocusedLabelColor = OmegaColors.InkSecondary,
            disabledTextColor = OmegaColors.Ink,
            focusedTextColor = OmegaColors.Ink,
            unfocusedTextColor = OmegaColors.Ink,
            cursorColor = OmegaColors.Primary
        )
    )
}
