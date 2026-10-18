package ru.asop.terminal.ui.components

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
import ru.asop.terminal.ui.theme.OmegaColors
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Warning

enum class BannerKind { Success, Warning, Error, Info, Violet }

@Composable
fun StatusBanner(
    text: String,
    kind: BannerKind = BannerKind.Info,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null
) {
    val (bg, fg) = bannerColors(kind)
    val defaultIcon = when (kind) {
        BannerKind.Success -> Icons.Default.CheckCircle
        BannerKind.Warning -> Icons.Default.Warning
        BannerKind.Error -> Icons.Default.Error
        BannerKind.Info -> Icons.Default.Info
        BannerKind.Violet -> Icons.Default.Info
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(bg, MaterialTheme.shapes.medium)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Start
    ) {
        Icon(
            imageVector = icon ?: defaultIcon,
            contentDescription = null,
            tint = fg,
            modifier = Modifier.size(22.dp)
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            color = fg,
            modifier = Modifier.weight(1f)
        )
    }
}

fun bannerColors(kind: BannerKind): Pair<Color, Color> = when (kind) {
    BannerKind.Success -> OmegaColors.SuccessBg to OmegaColors.Success
    BannerKind.Warning -> OmegaColors.WarningBg to OmegaColors.Warning
    BannerKind.Error -> OmegaColors.ErrorBg to OmegaColors.Error
    BannerKind.Info -> OmegaColors.BlueSoft to OmegaColors.PrimaryDarker
    BannerKind.Violet -> OmegaColors.VioletBg to OmegaColors.Violet
}
