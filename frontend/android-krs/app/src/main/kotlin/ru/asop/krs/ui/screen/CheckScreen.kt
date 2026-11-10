package ru.asop.krs.ui.screen

import android.app.Activity
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import ru.asop.krs.MainActivity
import ru.asop.krs.data.PassengerCheck
import ru.asop.krs.ui.KrsViewModel
import ru.asop.krs.ui.theme.OmegaColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CheckScreen(
    viewModel: KrsViewModel,
    activity: Activity,
    onBack: () -> Unit
) {
    var lastCheck by remember { mutableStateOf<PassengerCheck?>(null) }

    LaunchedEffect(viewModel.lastCheck) {
        viewModel.lastCheck?.let { lastCheck = it }
    }

    DisposableEffect(Unit) {
        viewModel.registerNfcTagCallback { tag ->
            viewModel.onPassengerCardTapped(tag)
        }
        if (activity is MainActivity) {
            activity.enableNfcReaderMode { tag ->
                viewModel.nfcTagCallback?.invoke(tag)
            }
        }
        onDispose {
            viewModel.registerNfcTagCallback(null)
            if (activity is MainActivity) {
                activity.disableNfcReaderMode()
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Проверка пассажира") },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = OmegaColors.Surface)
            )
        },
        containerColor = OmegaColors.Background
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "Приложите транспортную карту",
                style = MaterialTheme.typography.headlineSmall,
                color = OmegaColors.Ink,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(12.dp))

            Text(
                text = "VCM1 (MIFARE Classic) — автоматическая проверка поездок",
                style = MaterialTheme.typography.bodyLarge,
                color = OmegaColors.InkSecondary,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(32.dp))

            lastCheck?.let { check ->
                CheckResultCard(check)
            }

            Spacer(modifier = Modifier.weight(1f))

            OutlinedButton(
                onClick = onBack,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Назад")
            }
        }
    }
}

@Composable
private fun CheckResultCard(check: PassengerCheck) {
    val isOk = check.result == "OK"
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (isOk) OmegaColors.BlueSoft1 else OmegaColors.Error.copy(alpha = 0.1f)
        )
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = if (isOk) "✓ Оплачено" else "✗ ${check.result}",
                style = MaterialTheme.typography.headlineSmall,
                color = if (isOk) OmegaColors.Success else OmegaColors.Error
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Тип: ${check.paymentType}",
                style = MaterialTheme.typography.bodyLarge,
                color = OmegaColors.Ink
            )
            if (check.amount != null) {
                Text(
                    text = "Сумма: ${check.amount} ₽",
                    style = MaterialTheme.typography.bodyLarge,
                    color = OmegaColors.Ink
                )
            }
            if (!check.maskedPan.isNullOrBlank()) {
                Text(
                    text = "Карта: ${check.maskedPan}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = OmegaColors.InkSecondary
                )
            }
        }
    }
}
