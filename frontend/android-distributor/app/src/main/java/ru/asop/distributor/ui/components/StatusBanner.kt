package ru.asop.distributor.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Warning
import ru.asop.distributor.ui.OmegaColors

enum class BannerKind { Success, Warning, Error, Info }

@Composable
fun StatusBanner(
    text: String,
    kind: BannerKind = BannerKind.Info,
    modifier: Modifier = Modifier
) {
    val (bg, fg) = when (kind) {
        BannerKind.Success -> OmegaColors.SuccessBg to OmegaColors.Success
        BannerKind.Warning -> OmegaColors.WarningBg to OmegaColors.Warning
        BannerKind.Error -> OmegaColors.ErrorBg to OmegaColors.Error
        BannerKind.Info -> OmegaColors.BlueSoft to OmegaColors.PrimaryDarker
    }
    val icon = when (kind) {
        BannerKind.Success -> Icons.Default.CheckCircle
        BannerKind.Warning -> Icons.Default.Warning
        BannerKind.Error -> Icons.Default.Close
        BannerKind.Info -> Icons.Default.Info
    }
    Row(
        modifier = modifier.fillMaxWidth().background(bg, MaterialTheme.shapes.medium).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Start
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = fg, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(12.dp))
        Text(text = text, style = MaterialTheme.typography.bodyLarge, color = fg, modifier = Modifier.weight(1f))
    }
}
