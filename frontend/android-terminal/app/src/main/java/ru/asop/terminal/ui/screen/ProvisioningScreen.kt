package ru.asop.terminal.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import ru.asop.terminal.ui.components.InfoField
import ru.asop.terminal.ui.components.OmegaButton
import ru.asop.terminal.ui.components.StepHeader
import ru.asop.terminal.ui.components.StatusBanner
import ru.asop.terminal.ui.components.BannerKind
import ru.asop.terminal.ui.theme.OmegaColors

@Composable
fun ProvisioningScreen(
    onProvisioned: () -> Unit,
    viewModel: TerminalViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsState()

    LaunchedEffect(state) {
        if (state is TerminalViewModel.UiState.Ready) {
            onProvisioned()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Spacer(Modifier.height(8.dp))
        StepHeader(
            step = 1,
            of = 3,
            title = "Сертификат безопасности",
            subtitle = "Терминал создаст ключи и запросит сертификат у АСОП. Подтверждение придёт автоматически."
        )
        StatusBanner(
            text = "Без сертификата терминал не сможет принимать оплату и синхронизироваться.",
            kind = BannerKind.Info
        )
        InfoField(label = "Android ID", value = viewModel.androidId)

        when (state) {
            is TerminalViewModel.UiState.Idle, TerminalViewModel.UiState.Ready -> {
                Spacer(Modifier.weight(1f))
                OmegaButton(
                    text = "Выпустить сертификат",
                    onClick = { viewModel.autoProvision() }
                )
            }
            is TerminalViewModel.UiState.Provisioning -> {
                Spacer(Modifier.weight(1f))
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(16.dp))
                    Text(
                        "Генерация ключей и запрос сертификата...",
                        style = MaterialTheme.typography.bodyLarge,
                        color = OmegaColors.InkSecondary
                    )
                }
            }
            is TerminalViewModel.UiState.Error -> {
                Spacer(Modifier.weight(1f))
                Text(
                    text = (state as TerminalViewModel.UiState.Error).message,
                    color = OmegaColors.Error,
                    style = MaterialTheme.typography.bodyLarge
                )
                Spacer(Modifier.height(16.dp))
                OmegaButton(text = "Повторить", onClick = { viewModel.autoProvision() })
            }
            is TerminalViewModel.UiState.Registering -> {
                Spacer(Modifier.weight(1f))
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(16.dp))
                    Text(
                        "Регистрация терминала...",
                        style = MaterialTheme.typography.bodyLarge,
                        color = OmegaColors.InkSecondary
                    )
                }
            }
            is TerminalViewModel.UiState.Registered -> {
                Spacer(Modifier.weight(1f))
                StatusBanner("Терминал зарегистрирован", kind = BannerKind.Success)
            }
        }
    }
}
