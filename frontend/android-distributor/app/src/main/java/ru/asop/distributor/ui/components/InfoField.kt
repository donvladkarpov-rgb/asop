package ru.asop.distributor.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ru.asop.distributor.ui.OmegaColors

@Composable
fun InfoField(label: String, value: String, modifier: Modifier = Modifier, hint: String? = null) {
    Column(
        modifier = modifier.fillMaxWidth().background(OmegaColors.Background, MaterialTheme.shapes.medium).padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Text(text = label, style = MaterialTheme.typography.labelMedium, color = OmegaColors.InkMuted)
        Spacer(Modifier.height(2.dp))
        Text(text = if (value.isBlank() && hint != null) hint else value, style = MaterialTheme.typography.bodyLarge, color = if (value.isBlank()) OmegaColors.InkMuted else OmegaColors.Ink)
    }
}
