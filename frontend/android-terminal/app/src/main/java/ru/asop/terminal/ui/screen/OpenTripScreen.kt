package ru.asop.terminal.ui.screen

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import ru.asop.terminal.nfc.TonePlayer
import ru.asop.terminal.ui.siyanie.EmblemSpec
import ru.asop.terminal.ui.siyanie.PassengerTapUi
import ru.asop.terminal.ui.siyanie.PassengerTapView
import ru.asop.terminal.ui.siyanie.SiyanieColors
import ru.asop.terminal.ui.siyanie.SiyanieGlow
import ru.asop.terminal.ui.siyanie.SiyanieStatus

/**
 * Открытие маршрута (дизайн «Сияние Pro», сценарий водителя) + экран ожидания
 * пассажирских карт внутри открытого маршрута.
 *
 * Терминология: «смена/рейс» → «маршрут» (тексты для пользователя).
 */
@Composable
fun OpenTripScreen(
    onConfirmed: () -> Unit,
    viewModel: SessionFlowViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val state by viewModel.state.collectAsState()
    var closing by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { TonePlayer.readyBeep() }

    // Карта водителя внутри открытого маршрута открывает экран «Закрыть маршрут»
    // в ТОЙ ЖЕ ViewModel — чтобы tap сразу авторизовал закрытие (cardTap сохраняется).
    LaunchedEffect(state.closeRouteRequested) {
        if (state.closeRouteRequested) {
            viewModel.consumeCloseRouteRequest()
            closing = true
        }
    }

    // Маршрут закрыт с инлайн-экрана: показываем подтверждение и уходим на главный.
    LaunchedEffect(closing, state.submitState) {
        if (closing && state.submitState == SessionFlowViewModel.SubmitState.ACCEPTED) {
            kotlinx.coroutines.delay(1200)
            onConfirmed()
        }
    }

    if (closing) {
        ru.asop.terminal.ui.siyanie.SiyanieTheme {
            ru.asop.terminal.ui.siyanie.SiyanieCloseRouteScreen(
                state = state,
                onExit = { closing = false },
                onConfirm = { viewModel.confirmCloseTrip() }
            )
        }
        return
    }

    SessionFlowScreen(
        initialKind = SessionFlowViewModel.FlowKind.OPEN_TRIP,
        title = "Открытие маршрута",
        confirmLabel = "Начать маршрут",
        viewModel = viewModel,
        onConfirmedNavigateBack = onConfirmed,
        onConfirm = { it.confirmOpenTrip() },
        extraChildren = { state ->
            if (state.kind == SessionFlowViewModel.FlowKind.TAP_PASSENGER) {
                PassengerModeContent(state = state, onExit = onConfirmed)
            }
        }
    )
}

@Composable
private fun PassengerModeContent(
    state: SessionFlowViewModel.State,
    onExit: () -> Unit
) {
    val ui = remember(state) { buildPassengerUi(state) }
    PassengerTapView(ui = ui, onExit = onExit)
}

/**
 * Маппинг состояния сессии на экран пассажира (8 кадров макета).
 *
 * Данные берём только те, что реально есть офлайн: остаток и льгота приходят
 * в validationDetail от VCM1-карты, сумма — из handoff банковской карты.
 * «до 31.12.2026» (срок льготы) в карте не хранится, поэтому чип показывает
 * название льготы, а не дату.
 */
private fun buildPassengerUi(state: SessionFlowViewModel.State): PassengerTapUi {
    val bank = state.bankPayment
    val processing = bank?.phase == SessionFlowViewModel.BankPaymentPhase.REQUESTED ||
        bank?.phase == SessionFlowViewModel.BankPaymentPhase.PROCESSING ||
        state.cardStep == SessionFlowViewModel.CardStep.PROCESSING

    if (processing) {
        val amount = bank?.amount?.takeIf { it > 0 }
        return PassengerTapUi(
            tone = SiyanieGlow.Blue,
            headline = "Оплата…",
            emblem = EmblemSpec(SiyanieStatus.PROCESSING),
            bigValue = amount?.let { formatRub(it) },
            note = "Не убирайте карту или телефон",
        )
    }

    val detail = state.validationDetail.orEmpty()
    val result = state.validationResult

    if (result == true) {
        val benefitName = Regex("Льгота:\\s*([^.]+)").find(detail)?.groupValues?.get(1)?.trim()
        val tripsLeft = Regex("Осталось поездок:\\s*(\\d+)").find(detail)?.groupValues?.get(1)?.toIntOrNull()

        if (benefitName != null) {
            return PassengerTapUi(
                tone = SiyanieGlow.Green,
                headline = "Льгота прошла",
                emblem = EmblemSpec(SiyanieStatus.BENEFIT),
                chip = benefitName,
                chipColor = SiyanieColors.SuccessBright,
                note = tripsLeft?.let { "Поездок на карте: $it" },
                showExit = false
            )
        }
        if (tripsLeft != null) {
            return PassengerTapUi(
                tone = SiyanieGlow.Green,
                headline = "Осталось поездок:",
                emblem = EmblemSpec(SiyanieStatus.SUCCESS),
                bigValue = tripsLeft.toString(),
                showExit = false
            )
        }
        val paidAmount = bank?.amount?.takeIf { it > 0 }
        return PassengerTapUi(
            tone = SiyanieGlow.Green,
            headline = if (paidAmount != null) "Оплачено" else "Проезд принят",
            emblem = EmblemSpec(SiyanieStatus.SUCCESS),
            bigValue = paidAmount?.let { "−${formatRub(it)}" },
            bigValueColor = SiyanieColors.SuccessBright,
            showExit = false
        )
    }

    if (result == false) {
        val writeFailed = detail.contains("Ошибка записи", ignoreCase = true)
        val noTrips = detail.contains("Нет поездок", ignoreCase = true)
        return PassengerTapUi(
            tone = SiyanieGlow.Red,
            headline = when {
                noTrips -> "Нет поездок"
                writeFailed -> "Ещё раз"
                else -> "Карта не считалась"
            },
            emblem = EmblemSpec(if (writeFailed) SiyanieStatus.RETRY else SiyanieStatus.ERROR),
            note = when {
                noTrips -> "Пополните карту и приложите снова"
                writeFailed -> "Приложите карту ещё раз"
                else -> detail.ifBlank { state.errorMessage }
            },
            showExit = false
        )
    }

    return PassengerTapUi(
        tone = SiyanieGlow.Blue,
        headline = "Приложите карту или телефон",
        emblem = EmblemSpec(SiyanieStatus.NFC, size = 110.dp),
        qrUrl = state.fiscalQr?.url
    )
}

private fun formatRub(amount: Double): String {
    val rounded = if (amount % 1.0 == 0.0) amount.toInt().toString() else "%.2f".format(amount)
    return "$rounded ₽"
}
