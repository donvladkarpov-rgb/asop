package ru.asop.terminal.ui.siyanie

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import ru.asop.terminal.db.entity.TripPaymentEntity
import ru.asop.terminal.ui.screen.SessionFlowViewModel

private enum class OpenStep { CARD, PARAMS, CONFIRM }

/**
 * Водительские сценарии «Сияние Pro»: открытие маршрута и закрытие маршрута.
 *
 * Терминология: «смена» → «маршрут» (решение владельца продукта, 2026-12-11).
 * Внутри по-прежнему используется сущность TRIP — меняется только текст для пользователя.
 */
@Composable
fun SiyanieDriverFlow(
    state: SessionFlowViewModel.State,
    viewModel: SessionFlowViewModel,
    onExit: () -> Unit,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier
) {
    when (state.kind) {
        SessionFlowViewModel.FlowKind.CLOSE_TRIP -> SiyanieCloseRouteScreen(
            state = state,
            onExit = onExit,
            onConfirm = onConfirm,
            modifier = modifier
        )
        else -> OpenRouteFlow(
            state = state,
            viewModel = viewModel,
            onExit = onExit,
            onConfirm = onConfirm,
            modifier = modifier
        )
    }
}

@Composable
private fun OpenRouteFlow(
    state: SessionFlowViewModel.State,
    viewModel: SessionFlowViewModel,
    onExit: () -> Unit,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier
) {
    var step by remember(state.kind) { mutableStateOf(OpenStep.CARD) }

    LaunchedEffect(state.cardStep) {
        if (state.cardStep == SessionFlowViewModel.CardStep.AUTH_OK && step == OpenStep.CARD) {
            step = OpenStep.PARAMS
        }
    }

    // Смены нет — маршрут открыть нельзя. Показываем предупреждение из макета
    // («Смена ещё не открыта» → «Маршрут ещё не открыт»).
    if (state.openShift == null && state.cardStep != SessionFlowViewModel.CardStep.AUTH_OK) {
        GlowBackdrop(palette = SiyanieGlow.Red, modifier = modifier) {
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = SiyanieDimens.ScreenPadding)
                    .statusBarsPadding()
                    .navigationBarsPadding()
            ) {
                Spacer(Modifier.height(18.dp))
                SiyanieBackRow(onBack = onExit)
                Spacer(Modifier.height(18.dp))
                StatusEmblem(status = SiyanieStatus.ERROR, size = 150.dp)
                Spacer(Modifier.height(22.dp))
                SiyanieTitle("Маршрут ещё не открыт")
                Spacer(Modifier.height(10.dp))
                SiyanieSubtitle("Сначала откройте смену")
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "Приложите карту водителя или администратора перевозчика на экране «Открыть смену».",
                    style = MaterialTheme.typography.bodyLarge,
                    color = SiyanieColors.TextMuted
                )
                Spacer(Modifier.weight(1f))
                SiyanieGhostButton(text = "Назад", onClick = onExit)
                Spacer(Modifier.height(20.dp))
            }
        }
        return
    }

    when (step) {
        OpenStep.CARD -> DriverCardStep(state = state, onExit = onExit, modifier = modifier)
        OpenStep.PARAMS -> OpenParamsStep(
            state = state,
            viewModel = viewModel,
            onExit = onExit,
            onNext = { step = OpenStep.CONFIRM },
            modifier = modifier
        )
        OpenStep.CONFIRM -> OpenConfirmStep(
            state = state,
            onBack = { step = OpenStep.PARAMS },
            onConfirm = onConfirm,
            modifier = modifier
        )
    }
}

@Composable
private fun DriverCardStep(
    state: SessionFlowViewModel.State,
    onExit: () -> Unit,
    modifier: Modifier = Modifier
) {
    val denied = state.cardStep == SessionFlowViewModel.CardStep.AUTH_DENIED ||
        state.cardStep == SessionFlowViewModel.CardStep.NOT_DRIVER ||
        state.cardStep == SessionFlowViewModel.CardStep.NFC_ERROR
    val processing = state.cardStep == SessionFlowViewModel.CardStep.PROCESSING
    val tapped = state.cardTap != null || state.cardStep == SessionFlowViewModel.CardStep.AUTH_OK
    val tone = if (denied) SiyanieGlow.Red else SiyanieGlow.Blue
    val emblem = when {
        denied -> SiyanieStatus.ERROR
        processing -> SiyanieStatus.PROCESSING
        else -> SiyanieStatus.NFC
    }

    GlowBackdrop(palette = tone, modifier = modifier) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = SiyanieDimens.ScreenPadding)
                    .statusBarsPadding()
                    .navigationBarsPadding()
        ) {
            Spacer(Modifier.height(10.dp))
            SiyanieBackRow(onBack = onExit)
            Spacer(Modifier.height(14.dp))

            Text(
                text = "Приложите карту водителя",
                style = MaterialTheme.typography.displayMedium,
                color = SiyanieColors.TextPrimary
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "или администратора перевозчика",
                style = MaterialTheme.typography.headlineSmall,
                color = SiyanieColors.TextSecondary
            )

            if (processing || denied || tapped) {
                Spacer(Modifier.height(18.dp))
                StatusEmblem(status = emblem, size = 132.dp)
                Spacer(Modifier.height(10.dp))
            }

            val status = when (state.cardStep) {
                SessionFlowViewModel.CardStep.PROCESSING -> "Чтение карты…"
                SessionFlowViewModel.CardStep.AUTH_DENIED -> "Доступ запрещён"
                SessionFlowViewModel.CardStep.NOT_DRIVER -> "Карта не водителя"
                SessionFlowViewModel.CardStep.NFC_ERROR -> "Карта не считалась"
                SessionFlowViewModel.CardStep.AUTH_OK -> "Карта принята"
                else -> null
            }
            if (status != null) {
                Text(
                    text = status,
                    style = MaterialTheme.typography.titleLarge,
                    color = if (denied) SiyanieColors.ErrorBright else SiyanieColors.TextMuted
                )
            }

            state.cardTap?.let { tap ->
                Spacer(Modifier.height(10.dp))
                Text(
                    text = tap.userFullName,
                    style = MaterialTheme.typography.headlineSmall,
                    color = SiyanieColors.TextPrimary
                )
                Text(
                    text = tap.roles.joinToString(", "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = SiyanieColors.TextMuted
                )
            }

            state.errorMessage?.let {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodyMedium,
                    color = SiyanieColors.ErrorBright
                )
            }

            Spacer(Modifier.weight(1f))

            TerminalInfoCard(
                number = state.terminalNumber,
                subtitle = listOfNotNull(
                    state.terminalCarrierName,
                    state.terminalRegionName
                ).joinToString(" · ").ifBlank { null }
            )
            Spacer(Modifier.height(12.dp))
            SiyanieGhostButton(text = "Отменить", onClick = onExit)
            Spacer(Modifier.height(14.dp))
        }
    }
}

/** Карточка «Терминал № …» из макета. */
@Composable
private fun TerminalInfoCard(number: String?, subtitle: String?) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(SiyanieDimens.RadiusCard))
            .background(SiyanieColors.Surface)
            .border(
                BorderStroke(1.dp, SiyanieColors.Stroke),
                RoundedCornerShape(SiyanieDimens.RadiusCard)
            )
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(SiyanieColors.Primary.copy(alpha = 0.22f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.CreditCard,
                contentDescription = null,
                tint = SiyanieColors.LightBlue,
                modifier = Modifier.size(22.dp)
            )
        }
        Spacer(Modifier.width(12.dp))
        Column {
            Text(
                text = if (number.isNullOrBlank()) "Терминал" else "Терминал № $number",
                style = MaterialTheme.typography.titleLarge,
                color = SiyanieColors.TextPrimary
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = SiyanieColors.TextMuted,
                    maxLines = 2
                )
            }
        }
    }
}

@Composable
private fun OpenParamsStep(
    state: SessionFlowViewModel.State,
    viewModel: SessionFlowViewModel,
    onExit: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier
) {
    val routes by viewModel.observeRoutes().collectAsState(initial = emptyList())
    val paths by viewModel.observePaths().collectAsState(initial = emptyList())
    val vehicles by viewModel.observeVehicles().collectAsState(initial = emptyList())
    val tids by viewModel.observeTids().collectAsState(initial = emptyList())

    var sheet by remember { mutableStateOf<String?>(null) }

    val routeOptions = remember(routes) { routes.mapNotNull(::toRouteOption) }
    val pathOptions = remember(paths) { paths.mapNotNull(::toPathOption) }
    val vehicleOptions = remember(vehicles) { vehicles.mapNotNull(::toVehicleOption) }
    val tidOptions = remember(tids) { tids.mapNotNull(::toTidOption) }

    val ready = state.tripRouteId != null && state.tripPathId != null &&
        state.tripVehicleId != null && state.tripTidId != null

    GlowBackdrop(palette = SiyanieGlow.Blue, modifier = modifier) {
        Box(Modifier.fillMaxSize()) {
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = SiyanieDimens.ScreenPadding)
                    .statusBarsPadding()
                    .navigationBarsPadding()
            ) {
                Spacer(Modifier.height(18.dp))
                SiyanieBackRow(onBack = onExit)
                Spacer(Modifier.height(6.dp))
                SiyanieTitle("Новый маршрут")
                Spacer(Modifier.height(22.dp))

                SiyanieField(
                    label = "Маршрут",
                    value = routeOptions.firstOrNull { it.id == state.tripRouteId }?.title,
                    onClick = { sheet = "route" }
                )
                Spacer(Modifier.height(SiyanieDimens.Gap))
                SiyanieField(
                    label = "Направление",
                    value = pathOptions.firstOrNull { it.id == state.tripPathId }?.title,
                    onClick = { sheet = "path" },
                    enabled = state.tripRouteId != null
                )
                Spacer(Modifier.height(SiyanieDimens.Gap))
                SiyanieField(
                    label = "Транспорт",
                    value = vehicleOptions.firstOrNull { it.id == state.tripVehicleId }?.title,
                    onClick = { sheet = "vehicle" }
                )
                Spacer(Modifier.height(SiyanieDimens.Gap))
                SiyanieField(
                    label = "Терминал оплаты",
                    value = tidOptions.firstOrNull { it.id == state.tripTidId }?.title,
                    onClick = { sheet = "tid" }
                )

                if (routeOptions.isEmpty() || tidOptions.isEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "Нет данных для выбора — обновите справочники (дельта / полная выкачка).",
                        style = MaterialTheme.typography.bodyMedium,
                        color = SiyanieColors.Warning
                    )
                }

                Spacer(Modifier.height(24.dp))
                SiyanieButton(text = "Продолжить", onClick = onNext, enabled = ready)
                Spacer(Modifier.height(20.dp))
            }

            SiyanieSheet(
                visible = sheet != null,
                title = when (sheet) {
                    "route" -> "Маршрут"
                    "path" -> "Направление"
                    "vehicle" -> "Транспорт"
                    else -> "Терминал оплаты"
                },
                onDismiss = { sheet = null },
                options = when (sheet) {
                    "route" -> routeOptions
                    "path" -> pathOptions
                    "vehicle" -> vehicleOptions
                    else -> tidOptions
                }.map { it.copy(selected = it.id == selectedIdFor(sheet, state)) },
                onPick = { option ->
                    when (sheet) {
                        "route" -> viewModel.setTripRoute(option.id, option.title)
                        "path" -> viewModel.setTripPath(option.id, option.title)
                        "vehicle" -> viewModel.setTripVehicle(option.id, option.title)
                        "tid" -> viewModel.setTripTid(option.id, option.title)
                    }
                    sheet = null
                }
            )
        }
    }
}

private fun selectedIdFor(sheet: String?, state: SessionFlowViewModel.State): String? = when (sheet) {
    "route" -> state.tripRouteId
    "path" -> state.tripPathId
    "vehicle" -> state.tripVehicleId
    "tid" -> state.tripTidId
    else -> null
}

@Composable
private fun OpenConfirmStep(
    state: SessionFlowViewModel.State,
    onBack: () -> Unit,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier
) {
    val submitting = state.submitState == SessionFlowViewModel.SubmitState.SUBMITTING

    GlowBackdrop(palette = SiyanieGlow.Blue, modifier = modifier) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = SiyanieDimens.ScreenPadding)
                    .statusBarsPadding()
                    .navigationBarsPadding()
        ) {
            Spacer(Modifier.height(18.dp))
            SiyanieBackRow(onBack = onBack, label = "Изменить")
            Spacer(Modifier.height(6.dp))
            SiyanieTitle("Всё верно?")
            Spacer(Modifier.height(20.dp))

            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(SiyanieDimens.RadiusCard))
                    .background(SiyanieColors.Surface)
                    .border(
                        BorderStroke(1.dp, SiyanieColors.Stroke),
                        RoundedCornerShape(SiyanieDimens.RadiusCard)
                    )
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                state.cardTap?.userFullName?.let { ConfirmRow("Водитель", it) }
                ConfirmRow("Маршрут", state.tripRouteLabel ?: "—")
                ConfirmRow("Направление", state.tripPathLabel ?: "—")
                ConfirmRow("Транспорт", state.tripVehicleLabel ?: "—")
                ConfirmRow("Терминал оплаты", state.tripTidLabel ?: "—")
            }

            state.errorMessage?.let {
                Spacer(Modifier.height(14.dp))
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodyLarge,
                    color = SiyanieColors.ErrorBright
                )
            }

            Spacer(Modifier.weight(1f))
            SiyanieButton(
                text = if (submitting) "Открываем…" else "Начать маршрут",
                onClick = onConfirm,
                enabled = !submitting,
                loading = submitting
            )
            Spacer(Modifier.height(10.dp))
            SiyanieGhostButton(text = "Изменить", onClick = onBack)
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun ConfirmRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = SiyanieColors.TextMuted
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
            color = SiyanieColors.TextPrimary,
            modifier = Modifier.padding(start = 12.dp)
        )
    }
}

@Composable
fun SiyanieCloseRouteScreen(
    state: SessionFlowViewModel.State,
    onExit: () -> Unit,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier
) {
    val submitting = state.submitState == SessionFlowViewModel.SubmitState.SUBMITTING
    val payments = state.tripPayments
    val bankSum = payments.filter { it.isBankPayment() }.sumOf { it.amount }
    val benefitCount = payments.count { it.isBenefit() }
    val durationMinutes = state.openTrip?.let { trip ->
        ((System.currentTimeMillis() - trip.openedAt) / 60_000L).toInt().coerceAtLeast(0)
    } ?: 0
    val cardConfirmed = state.cardStep == SessionFlowViewModel.CardStep.AUTH_OK
    val accepted = state.submitState == SessionFlowViewModel.SubmitState.ACCEPTED

    if (accepted) {
        GlowBackdrop(palette = SiyanieGlow.Green, modifier = modifier) {
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = SiyanieDimens.ScreenPadding)
                    .statusBarsPadding()
                    .navigationBarsPadding()
            ) {
                Spacer(Modifier.height(48.dp))
                StatusEmblem(status = SiyanieStatus.SUCCESS, size = 168.dp)
                Spacer(Modifier.height(24.dp))
                SiyanieTitle("Маршрут закрыт")
                Spacer(Modifier.height(8.dp))
                SiyanieSubtitle("Можно начинать новый")
                Spacer(Modifier.weight(1f))
                Spacer(Modifier.height(20.dp))
            }
        }
        return
    }

    GlowBackdrop(palette = SiyanieGlow.Blue, modifier = modifier) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = SiyanieDimens.ScreenPadding)
                    .statusBarsPadding()
                    .navigationBarsPadding()
        ) {
            Spacer(Modifier.height(18.dp))
            SiyanieBackRow(onBack = onExit)
            Spacer(Modifier.height(6.dp))
            SiyanieTitle("Закрыть маршрут?")
            Spacer(Modifier.height(8.dp))
            SiyanieSubtitle("В пути ${formatDuration(durationMinutes)}")
            Spacer(Modifier.height(18.dp))

            SiyanieNumberStat(value = payments.size.toString(), caption = "проходов")
            Spacer(Modifier.height(16.dp))

            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(SiyanieDimens.RadiusCard))
                    .background(SiyanieColors.Surface)
                    .border(
                        BorderStroke(1.dp, SiyanieColors.Stroke),
                        RoundedCornerShape(SiyanieDimens.RadiusCard)
                    )
                    .padding(horizontal = 18.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                SiyanieStatRow("Картой", formatMoney(bankSum))
                SiyanieStatRow("Льготных", benefitCount.toString())
                SiyanieStatRow("Оплачено поездок", payments.count { it.isTripDebit() }.toString())
            }

            Spacer(Modifier.weight(1f))

            if (!cardConfirmed) {
                Text(
                    text = "Приложите карту для подтверждения",
                    style = MaterialTheme.typography.titleMedium,
                    color = SiyanieColors.TextSecondary
                )
                Spacer(Modifier.height(12.dp))
            }

            state.errorMessage?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodyLarge,
                    color = SiyanieColors.ErrorBright
                )
                Spacer(Modifier.height(10.dp))
            }

            SiyanieButton(
                text = if (submitting) "Закрываем…" else "Закрыть маршрут",
                onClick = onConfirm,
                enabled = !submitting && cardConfirmed,
                loading = submitting
            )
            Spacer(Modifier.height(10.dp))
            SiyanieGhostButton(text = "Продолжить маршрут", onClick = onExit)
            Spacer(Modifier.height(20.dp))
        }
    }
}

// ---------- разбор payload_json справочников ----------

private fun toRouteOption(json: String): SiyanieOption? = runCatching {
    val obj = JSONObject(json)
    val id = obj.optString("routeId", obj.optString("id"))
    val number = obj.optString("routeNumber", "")
    val name = obj.optString("routeName", "")
    val title = listOf(number, name).filter { it.isNotBlank() }.joinToString(" · ")
    SiyanieOption(id = id, title = title.ifBlank { "Маршрут" })
}.getOrNull()

private fun toPathOption(json: String): SiyanieOption? = runCatching {
    val obj = JSONObject(json)
    val id = obj.optString("pathId", obj.optString("id"))
    val name = obj.optString("pathName", "")
    SiyanieOption(id = id, title = name.ifBlank { "Направление" })
}.getOrNull()

private fun toVehicleOption(json: String): SiyanieOption? = runCatching {
    val obj = JSONObject(json)
    val id = obj.optString("vehicleId", obj.optString("id"))
    val number = obj.optString("vehicleNumber", "")
    val name = obj.optString("vehicleName", "")
    val title = listOf(number, name).filter { it.isNotBlank() }.joinToString(" · ")
    SiyanieOption(id = id, title = title.ifBlank { "Транспорт" })
}.getOrNull()

private fun toTidOption(json: String): SiyanieOption? = runCatching {
    val obj = JSONObject(json)
    val id = obj.optString("tidId", obj.optString("id"))
    val value = obj.optString("tidValue", "—")
    val status = obj.optString("status", "")
    val isValid = obj.optBoolean("isValid", status.equals("ACTIVE", ignoreCase = true))
    SiyanieOption(
        id = id,
        title = value,
        subtitle = status.ifBlank { null },
        badge = when {
            isValid -> "Свободен"
            status.isBlank() -> null
            else -> "Недоступен"
        },
        badgeOk = isValid,
        available = isValid
    )
}.getOrNull()

// ---------- помощники ----------

private fun TripPaymentEntity.isBankPayment(): Boolean =
    amount > 0.0 && (metadata?.contains("\"bankCard\":true") == true)

private fun TripPaymentEntity.isBenefit(): Boolean =
    metadata?.let { meta ->
        runCatching {
            val json = JSONObject(meta)
            !json.isNull("benefitId") && json.optString("benefitId").isNotBlank()
        }.getOrDefault(false)
    } ?: false

private fun TripPaymentEntity.isTripDebit(): Boolean =
    metadata?.let { meta ->
        runCatching { JSONObject(meta).optInt("tripsDebited", 0) > 0 }.getOrDefault(false)
    } ?: false

private fun formatDuration(minutes: Int): String {
    val hours = minutes / 60
    val rest = minutes % 60
    return if (hours > 0) "$hours ч $rest мин" else "$rest мин"
}

private fun formatMoney(amount: Double): String = "%.0f ₽".format(amount)
