package ru.asop.terminal.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import ru.asop.terminal.R
import ru.asop.terminal.ui.theme.OmegaColors

@Composable
fun TapCardPrompt(
    title: String = "Приложите карту",
    subtitle: String? = null,
    icon: @Composable () -> Unit = { PhoneNfcIcon() }
) {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        icon()
        Spacer(Modifier.height(20.dp))
        Text(
            title,
            style = MaterialTheme.typography.headlineSmall,
            color = OmegaColors.Ink,
            textAlign = TextAlign.Center
        )
        subtitle?.let {
            Spacer(Modifier.height(8.dp))
            Text(
                it,
                style = MaterialTheme.typography.bodyLarge,
                color = OmegaColors.InkSecondary,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
fun PhoneNfcIcon(modifier: Modifier = Modifier, size: Int = 180) {
    Image(
        painter = painterResource(id = R.drawable.il_nfc),
        contentDescription = null,
        modifier = modifier.size(size.dp)
    )
}

@Composable
fun NfcWavesIcon(modifier: Modifier = Modifier, size: Int = 180) {
    Image(
        painter = painterResource(id = R.drawable.state_circle),
        contentDescription = null,
        modifier = modifier.size(size.dp)
    )
}

@Composable
fun CardErrorIcon(modifier: Modifier = Modifier, size: Int = 180) {
    Image(
        painter = painterResource(id = R.drawable.il_error),
        contentDescription = null,
        modifier = modifier.size(size.dp)
    )
}

@Composable
fun SuccessIcon(modifier: Modifier = Modifier, size: Int = 160) {
    Image(
        painter = painterResource(id = R.drawable.status_icon),
        contentDescription = null,
        modifier = modifier.size(size.dp)
    )
}
