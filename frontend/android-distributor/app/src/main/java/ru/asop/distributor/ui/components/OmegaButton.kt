package ru.asop.distributor.ui.components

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
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import ru.asop.distributor.ui.OmegaColors

enum class OmegaButtonVariant { Primary, Outlined, Ghost }

@Composable
fun OmegaOutlinedButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    textStyle: TextStyle = MaterialTheme.typography.titleMedium
) = OmegaButton(text, onClick, modifier, enabled, loading, OmegaButtonVariant.Outlined, textStyle)

@Composable
fun OmegaButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    variant: OmegaButtonVariant = OmegaButtonVariant.Primary,
    textStyle: TextStyle = MaterialTheme.typography.titleMedium
) {
    val shape = RoundedCornerShape(16.dp)
    val contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp)
    when (variant) {
        OmegaButtonVariant.Outlined -> OutlinedButton(
            onClick = onClick,
            enabled = enabled && !loading,
            modifier = modifier.fillMaxWidth().height(56.dp),
            shape = shape,
            border = BorderStroke(1.5.dp, if (enabled) OmegaColors.Primary else OmegaColors.Primary.copy(alpha = 0.4f)),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = OmegaColors.Primary, disabledContentColor = OmegaColors.Primary.copy(alpha = 0.4f)),
            contentPadding = contentPadding
        ) { ButtonContent(text, loading, textStyle, OmegaColors.Primary) }
        else -> Button(
            onClick = onClick,
            enabled = enabled && !loading,
            modifier = modifier.fillMaxWidth().height(56.dp),
            shape = shape,
            colors = ButtonDefaults.buttonColors(
                containerColor = OmegaColors.Primary,
                contentColor = Color.White,
                disabledContainerColor = OmegaColors.Primary.copy(alpha = 0.4f),
                disabledContentColor = Color.White.copy(alpha = 0.7f)
            ),
            contentPadding = contentPadding
        ) { ButtonContent(text, loading, textStyle, Color.White) }
    }
}

@Composable
private fun ButtonContent(text: String, loading: Boolean, textStyle: TextStyle, contentColor: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        if (loading) {
            CircularProgressIndicator(modifier = Modifier.size(20.dp), color = contentColor, strokeWidth = 2.dp)
            Spacer(Modifier.width(10.dp))
        }
        Text(
            text = text,
            style = textStyle.copy(color = Color.Unspecified),
            color = contentColor
        )
    }
}
