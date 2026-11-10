package ru.asop.terminal.ui.screen

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.nfc.NfcAdapter
import android.util.Log
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import kotlinx.coroutines.delay
import ru.asop.terminal.R
import ru.asop.terminal.krs.KrsHandoverBus
import ru.asop.terminal.krs.KrsHandoverManager
import ru.asop.terminal.nfc.TonePlayer
import ru.asop.terminal.ui.theme.OmegaColors

/**
 * Экран передачи данных рейса КРС-контролёру (промпт 020).
 * Показывает прогресс NFC + Bluetooth + авторизация + передача.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KrsHandoverScreen(
    viewModel: KrsHandoverViewModel = hiltViewModel(),
    onFinished: () -> Unit = {}
) {
    val context = LocalContext.current
    val state by KrsHandoverBus.state.collectAsState()

    val activity = remember { resolveActivity(context) }
    val nfcAdapter = remember { NfcAdapter.getDefaultAdapter(context) }

    LaunchedEffect(Unit) {
        Log.d("KrsHandoverScreen", "LaunchedEffect start")
        viewModel.start()
    }

    DisposableEffect(Unit) {
        // Feitian F20 не поддерживает Android HCE (card emulation).
        // Handover идёт только по Bluetooth: гасим reader/foreground dispatch,
        // чтобы терминал не пытался считать телефон контролёра как банковскую карту.
        try { nfcAdapter?.disableReaderMode(activity) } catch (_: Exception) {}
        try { nfcAdapter?.disableForegroundDispatch(activity) } catch (_: Exception) {}
        onDispose {
            // Восстанавливаем нормальный NFC-ридер при уходе с экрана.
            try { nfcAdapter?.disableForegroundDispatch(activity) } catch (_: Exception) {}
        }
    }

    LaunchedEffect(state) {
        if (state is KrsHandoverBus.HandoverState.Success || state is KrsHandoverBus.HandoverState.Error) {
            delay(1500)
            viewModel.stop()
            onFinished()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Передача данных КРС") },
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
            val imageRes = when (state) {
                is KrsHandoverBus.HandoverState.Idle,
                is KrsHandoverBus.HandoverState.WaitingNfc -> R.drawable.il_nfc
                is KrsHandoverBus.HandoverState.NfcConnected,
                is KrsHandoverBus.HandoverState.BluetoothConnected,
                is KrsHandoverBus.HandoverState.Authenticating,
                is KrsHandoverBus.HandoverState.Transferring -> R.drawable.state_circle
                is KrsHandoverBus.HandoverState.Success -> R.drawable.status_icon
                is KrsHandoverBus.HandoverState.Error -> R.drawable.il_error
            }

            Image(
                painter = painterResource(id = imageRes),
                contentDescription = null,
                modifier = Modifier.size(160.dp)
            )

            Spacer(modifier = Modifier.height(32.dp))

            Text(
                text = titleForState(state),
                style = MaterialTheme.typography.headlineSmall,
                color = OmegaColors.Ink,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(12.dp))

            Text(
                text = subtitleForState(state),
                style = MaterialTheme.typography.bodyLarge,
                color = OmegaColors.InkSecondary,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(32.dp))

            when (state) {
                is KrsHandoverBus.HandoverState.Transferring -> {
                    val s = state as KrsHandoverBus.HandoverState.Transferring
                    LinearProgressIndicator(
                        progress = { if (s.total > 0) s.progress.toFloat() / s.total else 0f },
                        modifier = Modifier.fillMaxWidth(),
                        color = OmegaColors.Primary,
                        trackColor = OmegaColors.BlueSoft3
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "${s.progress / 1024} / ${s.total / 1024} КБ",
                        style = MaterialTheme.typography.bodyMedium,
                        color = OmegaColors.InkSecondary
                    )
                }
                is KrsHandoverBus.HandoverState.Success,
                is KrsHandoverBus.HandoverState.Error -> {
                    // Автовозврат через 1.5с
                }
                else -> {
                    CircularProgressIndicator(color = OmegaColors.Primary)
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            OutlinedButton(
                onClick = {
                    viewModel.stop()
                    onFinished()
                }
            ) {
                Text("Отмена")
            }
        }
    }
}

private fun titleForState(state: KrsHandoverBus.HandoverState): String = when (state) {
    is KrsHandoverBus.HandoverState.Idle -> "Подготовка..."
    is KrsHandoverBus.HandoverState.WaitingNfc -> "Приложите устройство КРС"
    is KrsHandoverBus.HandoverState.NfcConnected -> "NFC-связь установлена"
    is KrsHandoverBus.HandoverState.BluetoothConnected -> "Bluetooth-связь установлена"
    is KrsHandoverBus.HandoverState.Authenticating -> "Аутентификация контролёра..."
    is KrsHandoverBus.HandoverState.Transferring -> "Передача данных рейса..."
    is KrsHandoverBus.HandoverState.Success -> "Данные переданы"
    is KrsHandoverBus.HandoverState.Error -> "Ошибка передачи"
}

private fun subtitleForState(state: KrsHandoverBus.HandoverState): String = when (state) {
    is KrsHandoverBus.HandoverState.Idle -> "Запуск HCE-сервиса..."
    is KrsHandoverBus.HandoverState.WaitingNfc -> "Контролёр должен приложить своё устройство к терминалу"
    is KrsHandoverBus.HandoverState.NfcConnected -> "Получены Bluetooth-реквизиты, подключение..."
    is KrsHandoverBus.HandoverState.BluetoothConnected -> "Проверка полномочий контролёра"
    is KrsHandoverBus.HandoverState.Authenticating -> "Проверка задания и бригады..."
    is KrsHandoverBus.HandoverState.Transferring -> "Отправка рейса и оплат"
    is KrsHandoverBus.HandoverState.Success -> "Контролёр получил данные"
    is KrsHandoverBus.HandoverState.Error -> (state as KrsHandoverBus.HandoverState.Error).message
}

private fun resolveActivity(ctx: Context): Activity? {
    var c: Context? = ctx
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}
