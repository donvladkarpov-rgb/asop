package ru.asop.terminal.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import ru.asop.terminal.ui.components.OmegaButton
import ru.asop.terminal.ui.components.StatusBanner
import ru.asop.terminal.ui.components.BannerKind
import ru.asop.terminal.ui.theme.OmegaColors

@Composable
fun WelcomeScreen(
    terminalRegistered: Boolean,
    onNavigateToMain: () -> Unit,
    onNavigateToCertificate: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(OmegaColors.Background)
            .padding(horizontal = 24.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            modifier = Modifier.weight(1f),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Image(
                painter = painterResource(id = R.drawable.il_scan),
                contentDescription = null,
                modifier = Modifier.size(180.dp)
            )
            Spacer(Modifier.height(32.dp))
            Text(
                text = "АСОП Терминал",
                style = MaterialTheme.typography.displayMedium,
                color = OmegaColors.Ink,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = if (terminalRegistered) {
                    "Терминал зарегистрирован и готов к работе"
                } else {
                    "Программа для терминалов АСОП"
                },
                style = MaterialTheme.typography.bodyLarge,
                color = OmegaColors.InkSecondary,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(20.dp))
            StatusBanner(
                text = if (terminalRegistered) "Терминал зарегистрирован" else "Требуется настройка",
                kind = if (terminalRegistered) BannerKind.Success else BannerKind.Info,
                modifier = Modifier.fillMaxWidth()
            )
        }

        OmegaButton(
            text = if (terminalRegistered) "Войти" else "Начать настройку",
            onClick = {
                if (terminalRegistered) onNavigateToMain() else onNavigateToCertificate()
            },
            modifier = Modifier.fillMaxWidth()
        )
    }
}
