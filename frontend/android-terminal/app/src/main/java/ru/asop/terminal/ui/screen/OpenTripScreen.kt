package ru.asop.terminal.ui.screen

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import ru.asop.terminal.R
import ru.asop.terminal.nfc.TonePlayer
import ru.asop.terminal.ui.components.NfcWavesIcon
import ru.asop.terminal.ui.components.OmegaButton
import ru.asop.terminal.ui.components.OmegaCard
import ru.asop.terminal.ui.components.OmegaOutlinedButton
import ru.asop.terminal.ui.components.StatusBanner
import ru.asop.terminal.ui.components.BannerKind
import ru.asop.terminal.ui.theme.OmegaColors

@Composable
fun OpenTripScreen(
    onConfirmed: () -> Unit,
    viewModel: SessionFlowViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { TonePlayer.readyBeep() }

    SessionFlowScreen(
        initialKind = SessionFlowViewModel.FlowKind.OPEN_TRIP,
        title = "Открыть рейс",
        confirmLabel = "Открыть рейс",
        viewModel = viewModel,
        onConfirmedNavigateBack = onConfirmed,
        onConfirm = { it.confirmOpenTrip() },
        extraChildren = { state ->
            TripCascadePicker(state = state, viewModel = viewModel)
        }
    )
}

@Composable
fun TripCascadePicker(
    state: SessionFlowViewModel.State,
    viewModel: SessionFlowViewModel
) {
    val tids by viewModel.observeTids().collectAsState(initial = emptyList())
    val vehicles by viewModel.observeVehicles().collectAsState(initial = emptyList())
    val routes by viewModel.observeRoutes().collectAsState(initial = emptyList())
    val paths by viewModel.observePaths().collectAsState(initial = emptyList())

    val isPassengerMode = state.kind == SessionFlowViewModel.FlowKind.TAP_PASSENGER

    if (isPassengerMode && state.openTrip != null) {
        PassengerModeContent(state = state)
    } else {
        OmegaCard(title = "Параметры рейса") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                DropdownRow(
                    label = "TID эквайринга",
                    required = true,
                    rows = tids,
                    payloadParser = ::parseTidPayload,
                    selectedId = state.tripTidId,
                    onPick = { id, label -> viewModel.setTripTid(id, label) }
                )
                if (tids.isEmpty()) {
                    StatusBanner(
                        text = "Для перевозчика нет действующих TID. Обновите справочники.",
                        kind = BannerKind.Warning
                    )
                }
                DropdownRow(
                    label = "Транспортное средство",
                    required = true,
                    rows = vehicles,
                    payloadParser = ::parseVehiclePayload,
                    selectedId = state.tripVehicleId,
                    onPick = { id, label -> viewModel.setTripVehicle(id, label) }
                )
                DropdownRow(
                    label = "Маршрут",
                    required = true,
                    rows = routes,
                    payloadParser = ::parseRoutePayload,
                    selectedId = state.tripRouteId,
                    onPick = { id, label -> viewModel.setTripRoute(id, label) }
                )
                DropdownRow(
                    label = "Путь следования",
                    required = true,
                    rows = paths,
                    payloadParser = ::parsePathPayload,
                    selectedId = state.tripPathId,
                    onPick = { id, label -> viewModel.setTripPath(id, label) },
                    disabled = state.tripRouteId == null
                )
                if (state.tripRouteId == null && routes.isNotEmpty()) {
                    Text(
                        "Сначала выберите маршрут — он определяет список путей.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = OmegaColors.InkSecondary
                    )
                }
            }
        }
    }
}

@Composable
private fun PassengerModeContent(state: SessionFlowViewModel.State) {
    val now = System.currentTimeMillis()
    val showResult = state.validationResultTime > 0 && (now - state.validationResultTime) < 2500

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        state.passengerRouteLabel?.let { route ->
            Text(
                "Маршрут: $route",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = OmegaColors.Ink
            )
        }
        state.passengerDriverLabel?.let { driver ->
            Text(
                "Водитель: $driver",
                style = MaterialTheme.typography.bodyLarge,
                color = OmegaColors.InkSecondary
            )
        }

        state.bankPayment?.let { bp ->
            Spacer(Modifier.height(10.dp))
            val (bankText, bankColor) = when (bp.phase) {
                SessionFlowViewModel.BankPaymentPhase.REQUESTED,
                SessionFlowViewModel.BankPaymentPhase.PROCESSING ->
                    "Оплата банковской картой…" to OmegaColors.Primary
                SessionFlowViewModel.BankPaymentPhase.SUCCESS ->
                    buildString {
                        append("Оплачено")
                        if (bp.amount > 0) append(": %.2f ₽".format(bp.amount))
                        bp.maskedPan?.let { append(" · карта $it") }
                    } to OmegaColors.Success
                SessionFlowViewModel.BankPaymentPhase.FAILED ->
                    (bp.errorMessage ?: "Оплата не прошла") to OmegaColors.Error
                SessionFlowViewModel.BankPaymentPhase.NONE -> "" to OmegaColors.InkSecondary
            }
            if (bankText.isNotEmpty()) {
                Text(
                    bankText,
                    color = bankColor,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyLarge
                )
            }
        }

        state.fiscalQr?.let { qr ->
            Spacer(Modifier.height(12.dp))
            Text(
                "Фискальный чек",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = OmegaColors.Ink
            )
            Spacer(Modifier.height(8.dp))
            FiscalQrImage(url = qr.url)
            Spacer(Modifier.height(6.dp))
            Text(
                "Чек: ${qr.receiptId.take(8)}…",
                style = MaterialTheme.typography.bodySmall,
                color = OmegaColors.InkMuted
            )
        }

        Spacer(Modifier.height(32.dp))
        val isBankPaymentProcessing = state.bankPayment?.phase == SessionFlowViewModel.BankPaymentPhase.REQUESTED ||
            state.bankPayment?.phase == SessionFlowViewModel.BankPaymentPhase.PROCESSING

        if (isBankPaymentProcessing) {
            Box(
                modifier = Modifier
                    .size(160.dp)
                    .background(OmegaColors.BlueSoft, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = OmegaColors.Primary, modifier = Modifier.size(72.dp))
            }
            Spacer(Modifier.height(16.dp))
        } else if (showResult && state.validationResult != null) {
            val isOk = state.validationResult!!
            val color = if (isOk) OmegaColors.Success else OmegaColors.Error
            Box(
                modifier = Modifier
                    .size(160.dp)
                    .background(color, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isOk) Icons.Default.Check else Icons.Default.Close,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(72.dp)
                )
            }
            Spacer(Modifier.height(16.dp))
            Text(
                if (isOk) "Принято" else "Отказ",
                style = MaterialTheme.typography.headlineMedium,
                color = color,
                fontWeight = FontWeight.Bold
            )
            state.validationDetail?.let { detail ->
                Text(
                    detail,
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                    color = OmegaColors.Ink
                )
            }
        } else {
            NfcWavesIcon(size = 160)
            Spacer(Modifier.height(16.dp))
            Text(
                "Ждите карту пассажира",
                style = MaterialTheme.typography.headlineSmall,
                color = OmegaColors.Ink
            )
            Text(
                "или карту водителя для выхода",
                style = MaterialTheme.typography.bodyLarge,
                color = OmegaColors.InkSecondary
            )
        }
        Spacer(Modifier.height(24.dp))
        Text(
            "Валидаций: ${state.tripPayments.size}",
            style = MaterialTheme.typography.titleMedium,
            color = OmegaColors.InkSecondary
        )
    }
}

@Composable
private fun DropdownRow(
    label: String,
    required: Boolean = false,
    rows: List<String>,
    payloadParser: (String) -> Pair<String, String>,
    selectedId: String?,
    onPick: (String, String) -> Unit,
    disabled: Boolean = false
) {
    var expanded by remember { mutableStateOf(false) }
    val items: List<Pair<String, String>> = remember(rows) {
        rows.mapNotNull { json -> runCatching { payloadParser(json) }.getOrNull() }
    }
    val selectedLabel: String = items.firstOrNull { it.first == selectedId }?.second ?: "—"

    Column {
        Text(
            text = label + if (required) " *" else "",
            style = MaterialTheme.typography.bodyMedium,
            color = OmegaColors.InkSecondary
        )
        Spacer(Modifier.height(4.dp))
        OutlinedButton(
            onClick = { if (!disabled) expanded = true },
            enabled = !disabled,
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
            border = androidx.compose.foundation.BorderStroke(
                1.dp,
                if (disabled) OmegaColors.InkMuted.copy(alpha = 0.2f) else OmegaColors.InkMuted.copy(alpha = 0.25f)
            ),
            colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(
                containerColor = OmegaColors.Surface,
                contentColor = OmegaColors.Ink,
                disabledContentColor = OmegaColors.InkMuted
            )
        ) {
            Text(
                text = selectedLabel,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyLarge
            )
            Icon(Icons.Default.ArrowDropDown, contentDescription = null)
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.fillMaxWidth(0.85f)
        ) {
            if (items.isEmpty()) {
                DropdownMenuItem(text = { Text("Нет данных") }, onClick = { expanded = false })
            } else {
                items.forEach { (id, lbl) ->
                    DropdownMenuItem(
                        text = { Text(lbl) },
                        trailingIcon = if (id == selectedId) {
                            { Icon(Icons.Default.Check, contentDescription = null, tint = OmegaColors.Primary) }
                        } else null,
                        onClick = {
                            onPick(id, lbl)
                            expanded = false
                        }
                    )
                }
            }
        }
    }
}

private fun parseTidPayload(json: String): Pair<String, String> {
    val obj = org.json.JSONObject(json)
    val id = obj.optString("tidId", obj.optString("id"))
    val value = obj.optString("tidValue", "—")
    val status = obj.optString("status", "")
    return id to "$value [$status]"
}

private fun parseVehiclePayload(json: String): Pair<String, String> {
    val obj = org.json.JSONObject(json)
    val id = obj.optString("vehicleId", obj.optString("id"))
    val number = obj.optString("vehicleNumber", "—")
    val name = obj.optString("vehicleName", "")
    return id to if (name.isNotEmpty()) "$number $name" else number
}

private fun parseRoutePayload(json: String): Pair<String, String> {
    val obj = org.json.JSONObject(json)
    val id = obj.optString("routeId", obj.optString("id"))
    val number = obj.optString("routeNumber", "—")
    val name = obj.optString("routeName", "")
    return id to if (name.isNotEmpty()) "$number — $name" else number
}

private fun parsePathPayload(json: String): Pair<String, String> {
    val obj = org.json.JSONObject(json)
    val id = obj.optString("pathId", obj.optString("id"))
    val name = obj.optString("pathName", "—")
    return id to name
}

@Composable
private fun FiscalQrImage(url: String) {
    val bitmap = remember(url) {
        runCatching {
            val matrix = com.google.zxing.qrcode.QRCodeWriter().encode(
                url,
                com.google.zxing.BarcodeFormat.QR_CODE,
                512,
                512
            )
            val bmp = android.graphics.Bitmap.createBitmap(
                matrix.width,
                matrix.height,
                android.graphics.Bitmap.Config.ARGB_8888
            )
            val black = android.graphics.Color.BLACK
            val white = android.graphics.Color.WHITE
            for (x in 0 until matrix.width) {
                for (y in 0 until matrix.height) {
                    bmp.setPixel(x, y, if (matrix.get(x, y)) black else white)
                }
            }
            bmp
        }.getOrNull()
    }
    if (bitmap != null) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = "QR фискального чека",
            modifier = Modifier.size(220.dp)
        )
    } else {
        Text(
            url,
            style = MaterialTheme.typography.bodySmall,
            color = OmegaColors.Error,
            textAlign = TextAlign.Center
        )
    }
}
