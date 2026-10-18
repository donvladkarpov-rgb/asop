package ru.asop.distributor.ui.screen

import android.widget.Toast
import androidx.compose.foundation.Image
import ru.asop.distributor.R
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import ru.asop.distributor.SyncUi
import ru.asop.distributor.core.TopUpViewModel
import ru.asop.distributor.ui.OmegaColors
import ru.asop.distributor.ui.components.BannerKind
import ru.asop.distributor.ui.components.FiscalQrImage
import ru.asop.distributor.ui.components.OmegaButton
import ru.asop.distributor.ui.components.OmegaCard
import ru.asop.distributor.ui.components.OmegaOutlinedButton
import ru.asop.distributor.ui.components.OmegaTextField
import ru.asop.distributor.ui.components.StatusBanner
import java.text.SimpleDateFormat
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TopUpScreen(
    vm: TopUpViewModel,
    syncUi: SyncUi,
    defaultFare: Double,
    onSync: () -> Unit,
    onReset: () -> Unit = { vm.reset() }
) {
    val state = vm.state
    val context = LocalContext.current
    var amount by remember { mutableStateOf("90") }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "Пополнение карты",
                            style = MaterialTheme.typography.titleLarge,
                            color = OmegaColors.Ink
                        )
                        Text(
                            text = topBarSubtitle(syncUi),
                            style = MaterialTheme.typography.bodySmall,
                            color = OmegaColors.InkMuted
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = OmegaColors.Surface),
                actions = {
                    IconButton(onClick = onSync, enabled = !syncUi.busy) {
                        if (syncUi.busy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                color = OmegaColors.Primary,
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Синхронизировать",
                                tint = OmegaColors.Primary
                            )
                        }
                    }
                }
            )
        },
        containerColor = OmegaColors.Background
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Ошибка синхронизации — баннер только при проблеме
            if (syncUi.message.isNotEmpty() && syncUi.message.startsWith("Ошибка")) {
                StatusBanner(text = syncUi.message, kind = BannerKind.Error)
            }

            // Основной контент по шагу
            when (state.step) {
                TopUpViewModel.Step.IDLE,
                TopUpViewModel.Step.DISTRIBUTOR_SCAN -> DistributorScanView(
                    loading = state.step == TopUpViewModel.Step.DISTRIBUTOR_SCAN,
                    onCancel = onReset
                )

                TopUpViewModel.Step.DISTRIBUTOR_AUTHED -> OperatorAuthView(
                    state = state,
                    syncUi = syncUi,
                    defaultFare = defaultFare,
                    onContinue = { vm.beginMethod() },
                    onCancel = onReset
                )

                TopUpViewModel.Step.METHOD -> MethodSelectionView(
                    amount = amount,
                    onAmountChange = { amount = it.filter { c -> c.isDigit() || c == '.' } },
                    defaultFare = defaultFare,
                    onPayCard = {
                        val a = amount.toDoubleOrNull() ?: run {
                            Toast.makeText(context, "Неверная сумма", Toast.LENGTH_SHORT).show()
                            0.0
                        }
                        if (a > 0) vm.payCard(a)
                    },
                    onPayCash = {
                        val a = amount.toDoubleOrNull() ?: 0.0
                        if (a > 0) vm.payCash(a)
                    },
                    onCancel = onReset
                )

                TopUpViewModel.Step.BANK_CARD -> BankCardView(
                    amount = state.amount,
                    payStatus = state.payStatus,
                    payError = state.payError,
                    onSwitchToCash = {
                        val a = state.amount ?: 0.0
                        if (a > 0) vm.payCash(a)
                    },
                    onCancel = onReset
                )

                TopUpViewModel.Step.MIFARE_WRITE,
                TopUpViewModel.Step.PAYING -> MifareWriteView(
                    state = state,
                    onCancel = onReset
                )

                TopUpViewModel.Step.DONE -> SuccessView(
                    state = state,
                    syncUi = syncUi,
                    defaultFare = defaultFare,
                    onNextPayment = { vm.resetForNextPayment() }
                )
            }

            // Фискальный QR (наложен поверх, как в макете)
            state.fiscalQr?.let { qr ->
                OmegaCard(title = "Фискальный чек") {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        FiscalQrImage(url = qr.url)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Чек: ${qr.receiptId.take(8)}…",
                            style = MaterialTheme.typography.bodySmall,
                            color = OmegaColors.InkMuted
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun topBarSubtitle(syncUi: SyncUi): String {
    val server = if (syncUi.certReady) "Сервер онлайн" else "Сервер офлайн"
    val time = if (syncUi.lastSyncAtMs > 0) {
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(syncUi.lastSyncAtMs)
    } else "—"
    return "$server · обновлено $time"
}

@Composable
private fun DistributorScanView(
    loading: Boolean,
    onCancel: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(32.dp))
        Image(
            painter = painterResource(id = R.drawable.il_scan),
            contentDescription = null,
            modifier = Modifier.size(180.dp)
        )
        Spacer(Modifier.height(24.dp))
        Text(
            text = "Приложите карту дистрибьютора",
            style = MaterialTheme.typography.headlineSmall,
            color = OmegaColors.Ink,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Администратор или диспетчер",
            style = MaterialTheme.typography.bodyLarge,
            color = OmegaColors.InkSecondary,
            textAlign = TextAlign.Center
        )
        if (loading) {
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), color = OmegaColors.Primary, strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Жду карту…",
                    style = MaterialTheme.typography.bodyLarge,
                    color = OmegaColors.Primary
                )
            }
        }
        Spacer(Modifier.height(32.dp))
        OmegaOutlinedButton(text = "Отменить", onClick = onCancel)
    }
}

@Composable
private fun WaitCardView(
    icon: @Composable () -> Unit,
    title: String,
    subtitle: String?,
    loading: Boolean,
    loadingText: String,
    onCancel: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(32.dp))
        Box(
            modifier = Modifier
                .size(160.dp)
                .background(OmegaColors.BlueSoft, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            icon()
        }
        Spacer(Modifier.height(24.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            color = OmegaColors.Ink,
            textAlign = TextAlign.Center
        )
        if (subtitle != null) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyLarge,
                color = OmegaColors.InkSecondary,
                textAlign = TextAlign.Center
            )
        }
        if (loading) {
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), color = OmegaColors.Primary, strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = loadingText,
                    style = MaterialTheme.typography.bodyLarge,
                    color = OmegaColors.Primary
                )
            }
        }
        Spacer(Modifier.height(32.dp))
        OmegaOutlinedButton(text = "Отменить", onClick = onCancel)
    }
}

@Composable
private fun OperatorAuthView(
    state: TopUpViewModel.UiState,
    syncUi: SyncUi,
    defaultFare: Double,
    onContinue: () -> Unit,
    onCancel: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OmegaCard {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "Оператор ${state.operatorCardId?.take(8) ?: "—"}…",
                            style = MaterialTheme.typography.titleMedium,
                            color = OmegaColors.Ink
                        )
                        Text(
                            text = state.operatorRoles.joinToString().ifEmpty { "Роль не определена" },
                            style = MaterialTheme.typography.bodyMedium,
                            color = OmegaColors.InkSecondary
                        )
                    }
                    Box(
                        modifier = Modifier
                            .background(OmegaColors.SuccessBg, RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = "Авторизован",
                            style = MaterialTheme.typography.labelMedium,
                            color = OmegaColors.Success
                        )
                    }
                }
            }
        }

        OmegaCard(title = "Терминал") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                InfoRow(label = "Тариф", value = "$defaultFare ₽ за поездку")
                InfoRow(label = "Ключей ASOP", value = "${syncUi.keysCount}")
                InfoRow(
                    label = "Синхронизация",
                    value = if (syncUi.lastSyncAtMs > 0) {
                        SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(syncUi.lastSyncAtMs)
                    } else "—"
                )
            }
        }

        if (state.canTopUp) {
            OmegaButton(text = "Продолжить", onClick = onContinue)
        } else {
            StatusBanner(
                text = "Роль не позволяет пополнение",
                kind = BannerKind.Error
            )
            OmegaOutlinedButton(text = "Назад", onClick = onCancel)
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = label, style = MaterialTheme.typography.bodyMedium, color = OmegaColors.InkSecondary)
        Text(text = value, style = MaterialTheme.typography.bodyLarge, color = OmegaColors.Ink)
    }
}

@Composable
private fun MethodSelectionView(
    amount: String,
    onAmountChange: (String) -> Unit,
    defaultFare: Double,
    onPayCard: () -> Unit,
    onPayCash: () -> Unit,
    onCancel: () -> Unit
) {
    var method by remember { mutableStateOf(TopUpViewModel.Method.CARD) }
    val previewTrips = (amount.toDoubleOrNull() ?: 0.0)
        .let { if (it > 0) (it / defaultFare).toInt().coerceAtLeast(1) else 0 }

    OmegaCard(title = "Сумма пополнения") {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // Переключатель способа оплаты
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(OmegaColors.Background, RoundedCornerShape(12.dp))
                    .padding(4.dp)
            ) {
                MethodChip(
                    text = "Картой",
                    selected = method == TopUpViewModel.Method.CARD,
                    onClick = { method = TopUpViewModel.Method.CARD },
                    modifier = Modifier.weight(1f)
                )
                MethodChip(
                    text = "Наличными",
                    selected = method == TopUpViewModel.Method.CASH,
                    onClick = { method = TopUpViewModel.Method.CASH },
                    modifier = Modifier.weight(1f)
                )
            }

            OmegaTextField(
                value = amount,
                onValueChange = onAmountChange,
                label = "Сумма, ₽"
            )

            Text(
                text = "Будет добавлено поездок: $previewTrips",
                style = MaterialTheme.typography.bodyMedium,
                color = OmegaColors.InkSecondary
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("90", "200", "500", "1000").forEach { preset ->
                    PresetChip(
                        text = preset,
                        onClick = { onAmountChange(preset) }
                    )
                }
            }
        }
    }

    val total = amount.toDoubleOrNull() ?: 0.0
    if (method == TopUpViewModel.Method.CARD) {
        OmegaButton(
            text = if (total > 0) "Оплатить ${total.toInt()} ₽" else "Оплатить",
            onClick = onPayCard,
            enabled = total > 0
        )
    } else {
        OmegaButton(
            text = if (total > 0) "Пополнить на ${total.toInt()} ₽" else "Пополнить",
            onClick = onPayCash,
            enabled = total > 0
        )
    }
    OmegaOutlinedButton(text = "Отменить", onClick = onCancel)
}

@Composable
private fun MethodChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) OmegaColors.Surface else Color.Transparent)
            .border(
                width = if (selected) 0.dp else 0.dp,
                color = Color.Transparent,
                shape = RoundedCornerShape(10.dp)
            )
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleMedium,
            color = if (selected) OmegaColors.Ink else OmegaColors.InkSecondary
        )
    }
}

@Composable
private fun PresetChip(text: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .border(1.5.dp, OmegaColors.Primary.copy(alpha = 0.3f), RoundedCornerShape(12.dp))
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleMedium,
            color = OmegaColors.Primary
        )
    }
}

@Composable
private fun BankCardView(
    amount: Double?,
    payStatus: String?,
    payError: String?,
    onSwitchToCash: () -> Unit,
    onCancel: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(24.dp))
        Box(
            modifier = Modifier
                .size(160.dp)
                .background(OmegaColors.BlueSoft, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Image(
                painter = painterResource(id = R.drawable.ic_credit_card),
                contentDescription = null,
                modifier = Modifier.size(72.dp)
            )
        }
        Spacer(Modifier.height(24.dp))
        Text(
            text = "Приложите банковскую карту",
            style = MaterialTheme.typography.headlineSmall,
            color = OmegaColors.Ink,
            textAlign = TextAlign.Center
        )
        amount?.let {
            Spacer(Modifier.height(8.dp))
            Text(
                text = "К оплате терминалом: ${it.toInt()} ₽",
                style = MaterialTheme.typography.bodyLarge,
                color = OmegaColors.InkSecondary,
                textAlign = TextAlign.Center
            )
        }

        if (payStatus == "APPROVED") {
            Spacer(Modifier.height(16.dp))
            StatusBanner(text = "Оплачено. Приложите транспортную карту", kind = BannerKind.Success)
        } else if (payError != null) {
            Spacer(Modifier.height(16.dp))
            StatusBanner(text = payError, kind = BannerKind.Error)
        } else {
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), color = OmegaColors.Primary, strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Жду оплату…",
                    style = MaterialTheme.typography.bodyLarge,
                    color = OmegaColors.Primary
                )
            }
        }

        Spacer(Modifier.height(32.dp))
        OmegaButton(text = "Оплатить наличными", onClick = onSwitchToCash)
        OmegaOutlinedButton(text = "Отменить", onClick = onCancel)
    }
}

@Composable
private fun MifareWriteView(
    state: TopUpViewModel.UiState,
    onCancel: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (state.payStatus == "APPROVED" || state.step == TopUpViewModel.Step.PAYING) {
            StatusBanner(
                text = "Оплачено. Приложите транспортную карту",
                kind = BannerKind.Success
            )
            Spacer(Modifier.height(16.dp))
        }

        Image(
            painter = painterResource(id = R.drawable.il_nfc),
            contentDescription = null,
            modifier = Modifier.size(180.dp)
        )
        Spacer(Modifier.height(24.dp))
        Text(
            text = "Теперь приложите транспортную карту",
            style = MaterialTheme.typography.headlineSmall,
            color = OmegaColors.Ink,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(16.dp))
        if (state.step == TopUpViewModel.Step.PAYING) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), color = OmegaColors.Primary, strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Запись поездок…",
                    style = MaterialTheme.typography.bodyLarge,
                    color = OmegaColors.Primary
                )
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), color = OmegaColors.Primary, strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Жду карту…",
                    style = MaterialTheme.typography.bodyLarge,
                    color = OmegaColors.Primary
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = "Карта не читается?",
            style = MaterialTheme.typography.bodyMedium,
            color = OmegaColors.Primary,
            modifier = Modifier.clickable { /* TODO: показать подсказку */ }
        )
        Spacer(Modifier.height(16.dp))
        OmegaOutlinedButton(text = "Отменить", onClick = onCancel)
    }
}

@Composable
private fun SuccessView(
    state: TopUpViewModel.UiState,
    syncUi: SyncUi,
    defaultFare: Double,
    onNextPayment: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(16.dp))
        Box(
            modifier = Modifier
                .size(120.dp)
                .background(OmegaColors.Success, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(64.dp)
            )
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = "Карта пополнена",
            style = MaterialTheme.typography.headlineMedium,
            color = OmegaColors.Ink
        )
        val added = state.amount?.toInt() ?: 0
        val trips = state.newTrips ?: (if (added > 0) (added / defaultFare).toInt() else 0)
        Text(
            text = "Зачислено $trips поездок · $added ₽",
            style = MaterialTheme.typography.bodyLarge,
            color = OmegaColors.InkSecondary
        )

        Spacer(Modifier.height(16.dp))

        // Предупреждение о связи с сервером (как в макете)
        if (!syncUi.certReady || syncUi.message.startsWith("Ошибка")) {
            StatusBanner(
                text = "Нет связи с сервером. Операция сохранена на терминале и отправится автоматически.",
                kind = BannerKind.Warning
            )
            Spacer(Modifier.height(12.dp))
        }

        OmegaCard(title = "Детали операции") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                InfoRow(label = "Было поездок", value = "${state.passengerTrips ?: 0}")
                InfoRow(label = "Стало", value = "${state.newTrips ?: trips}")
                InfoRow(label = "Карта", value = state.passengerUid ?: "—")
                InfoRow(label = "Оператор", value = state.operatorCardId?.take(8)?.plus("…") ?: "—")
                InfoRow(label = "Терминал", value = syncUi.distributorId?.plus("…") ?: "—")
                InfoRow(label = "Ключей ASOP", value = "${syncUi.keysCount}")
            }
        }

        Spacer(Modifier.height(16.dp))
        OmegaButton(text = "Перейти к новому платежу", onClick = onNextPayment)
    }
}
