package ru.asop.krs.ui.screen

import android.app.Activity
import android.nfc.Tag
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import ru.asop.krs.MainActivity
import ru.asop.krs.R
import ru.asop.krs.data.ControllerIdentity
import ru.asop.krs.ui.KrsViewModel
import ru.asop.krs.ui.theme.OmegaColors

/**
 * Первичный вход в KRS-приложение по карте сотрудника (VCM1).
 * Промпт 020.1: открытый вопрос #4 — вход по карте, а не ручной ввод userId.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoginScreen(
    viewModel: KrsViewModel,
    activity: Activity,
    onLoggedIn: () -> Unit
) {
    var error by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        viewModel.registerNfcTagCallback { tag ->
            readControllerCard(tag, viewModel, activity) { result ->
                result.onSuccess {
                    error = null
                    onLoggedIn()
                }.onFailure {
                    error = it.message
                }
            }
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
                title = { Text("Вход КРС") },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = OmegaColors.Surface)
            )
        },
        containerColor = OmegaColors.Background
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(OmegaColors.Background)
                .padding(padding)
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Image(
                painter = painterResource(id = R.drawable.il_nfc),
                contentDescription = null,
                modifier = Modifier.size(160.dp)
            )

            Spacer(modifier = Modifier.height(24.dp))

            Text(
                text = "Приложите карту контролёра",
                style = MaterialTheme.typography.headlineSmall,
                color = OmegaColors.Ink,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(12.dp))

            Text(
                text = "VCM1 (MIFARE Classic) — вход по карте сотрудника КРС",
                style = MaterialTheme.typography.bodyLarge,
                color = OmegaColors.InkSecondary,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(32.dp))

            if (error != null) {
                Text(
                    text = error ?: "",
                    style = MaterialTheme.typography.bodyMedium,
                    color = OmegaColors.Error,
                    textAlign = TextAlign.Center
                )
            } else {
                CircularProgressIndicator(color = OmegaColors.Primary)
            }
        }
    }
}

private fun readControllerCard(
    tag: Tag,
    viewModel: KrsViewModel,
    activity: Activity,
    onResult: (Result<Unit>) -> Unit
) {
    // TODO(prod): заменить dev-ключ на ключи из защищённого хранилища/сервера
    viewModel.readControllerCard(tag) { identity, message ->
        if (identity != null) {
            onResult(Result.success(Unit))
        } else {
            onResult(Result.failure(IllegalStateException(message ?: "Не удалось прочитать карту")))
        }
    }
}
