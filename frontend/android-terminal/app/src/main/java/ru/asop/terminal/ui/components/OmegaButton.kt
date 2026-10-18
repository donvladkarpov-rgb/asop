package ru.asop.terminal.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import ru.asop.terminal.ui.theme.OmegaColors

@Composable
fun OmegaOutlinedButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    icon: @Composable (() -> Unit)? = null
) = OmegaButton(
    text = text,
    onClick = onClick,
    modifier = modifier,
    enabled = enabled,
    loading = loading,
    variant = OmegaButtonVariant.Outlined,
    icon = icon
)

enum class OmegaButtonVariant {
    Primary,
    Secondary,
    Outlined,
    Ghost,
    Danger
}

@Composable
fun OmegaButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    variant: OmegaButtonVariant = OmegaButtonVariant.Primary,
    textStyle: TextStyle = MaterialTheme.typography.titleMedium,
    icon: @Composable (() -> Unit)? = null
) {
    val colors = when (variant) {
        OmegaButtonVariant.Primary -> ButtonDefaults.buttonColors(
            containerColor = OmegaColors.Primary,
            contentColor = Color.White,
            disabledContainerColor = OmegaColors.Primary.copy(alpha = 0.4f),
            disabledContentColor = Color.White.copy(alpha = 0.7f)
        )
        OmegaButtonVariant.Secondary -> ButtonDefaults.buttonColors(
            containerColor = OmegaColors.BlueSoft,
            contentColor = OmegaColors.Primary,
            disabledContainerColor = OmegaColors.BlueSoft.copy(alpha = 0.5f),
            disabledContentColor = OmegaColors.Primary.copy(alpha = 0.5f)
        )
        OmegaButtonVariant.Danger -> ButtonDefaults.buttonColors(
            containerColor = OmegaColors.Error,
            contentColor = Color.White,
            disabledContainerColor = OmegaColors.Error.copy(alpha = 0.4f),
            disabledContentColor = Color.White.copy(alpha = 0.7f)
        )
        else -> ButtonDefaults.buttonColors()
    }

    val shape = RoundedCornerShape(16.dp)
    val contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp)

    when (variant) {
        OmegaButtonVariant.Outlined -> {
            OutlinedButton(
                onClick = onClick,
                enabled = enabled && !loading,
                modifier = modifier.fillMaxWidth().height(56.dp),
                shape = shape,
                border = BorderStroke(1.5.dp, if (enabled) OmegaColors.Primary else OmegaColors.Primary.copy(alpha = 0.4f)),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = OmegaColors.Primary,
                    disabledContentColor = OmegaColors.Primary.copy(alpha = 0.4f)
                ),
                contentPadding = contentPadding
            ) {
                ButtonContent(text, loading, icon, textStyle, OmegaColors.Primary)
            }
        }
        OmegaButtonVariant.Ghost -> {
            TextButton(
                onClick = onClick,
                enabled = enabled && !loading,
                modifier = modifier.fillMaxWidth().height(56.dp),
                colors = ButtonDefaults.textButtonColors(
                    contentColor = OmegaColors.Primary,
                    disabledContentColor = OmegaColors.Primary.copy(alpha = 0.4f)
                ),
                contentPadding = contentPadding
            ) {
                ButtonContent(text, loading, icon, textStyle, OmegaColors.Primary)
            }
        }
        else -> {
            Button(
                onClick = onClick,
                enabled = enabled && !loading,
                modifier = modifier.fillMaxWidth().height(56.dp),
                shape = shape,
                colors = colors,
                contentPadding = contentPadding
            ) {
                ButtonContent(text, loading, icon, textStyle, colors.contentColor)
            }
        }
    }
}

@Composable
private fun ButtonContent(
    text: String,
    loading: Boolean,
    icon: @Composable (() -> Unit)?,
    textStyle: TextStyle,
    contentColor: Color
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                color = contentColor,
                strokeWidth = 2.dp
            )
            Spacer(Modifier.width(10.dp))
        } else if (icon != null) {
            icon()
            Spacer(Modifier.width(10.dp))
        }
        Text(
            text = text,
            style = textStyle.copy(color = Color.Unspecified),
            color = contentColor
        )
    }
}
