package ru.asop.terminal.ui.screen

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.nfc.NfcAdapter
import android.util.Log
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Contactless
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import ru.asop.terminal.nfc.NfcReaderRefCount
import ru.asop.terminal.ui.components.OmegaButton
import ru.asop.terminal.ui.components.OmegaCard
import ru.asop.terminal.ui.components.OmegaOutlinedButton
import ru.asop.terminal.ui.components.OmegaTopAppBar
import ru.asop.terminal.ui.components.StatusBanner
import ru.asop.terminal.ui.components.BannerKind
import ru.asop.terminal.ui.components.TapCardPrompt
import ru.asop.terminal.ui.theme.OmegaColors

@Composable
fun SessionFlowScreen(
    initialKind: SessionFlowViewModel.FlowKind,
    title: String,
    confirmLabel: String,
    onConfirmedNavigateBack: () -> Unit,
    onConfirm: (SessionFlowViewModel) -> Unit,
    extraChildren: @Composable ((SessionFlowViewModel.State) -> Unit)? = null,
    viewModel: SessionFlowViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsState()
    val context = LocalContext.current
    val activity = remember { resolveActivity(context) }
    val nfcAdapter = remember { NfcAdapter.getDefaultAdapter(context) }
    var nfcEnabled by remember { mutableStateOf(false) }
    val handingOff = state.nfcBlocked

    LaunchedEffect(Unit) {
        viewModel.setKind(initialKind)
        nfcEnabled = true
    }

    LaunchedEffect(state.submitState) {
        if (state.submitState == SessionFlowViewModel.SubmitState.ACCEPTED &&
            state.kind != SessionFlowViewModel.FlowKind.TAP_PASSENGER
        ) {
            kotlinx.coroutines.delay(700)
            onConfirmedNavigateBack()
        }
    }

    LaunchedEffect(state.openTrip, state.kind) {
        if (state.openTrip != null && state.kind == SessionFlowViewModel.FlowKind.OPEN_TRIP) {
            kotlinx.coroutines.delay(100)
            viewModel.switchToPassengerMode()
        }
    }

    DisposableEffect(Unit) {
        viewModel.onScreenEnter()
        onDispose { viewModel.onScreenExit() }
    }

    DisposableEffect(nfcAdapter, activity, nfcEnabled, handingOff) {
        val needsActiveReader = nfcEnabled && !handingOff
        var acquired = false
        if (nfcAdapter != null && activity != null && nfcAdapter.isEnabled && needsActiveReader) {
            try {
                nfcAdapter.enableReaderMode(
                    activity,
                    { tag -> viewModel.onTagDiscovered(tag) },
                    NfcAdapter.FLAG_READER_NFC_A or
                        NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK or
                        NfcAdapter.FLAG_READER_NO_PLATFORM_SOUNDS,
                    null
                )
            } catch (e: Exception) {
                Log.w("SessionNFC", "enableReaderMode failed: ${e.message}")
            }
            try {
                val intent = android.content.Intent(activity, activity.javaClass).apply {
                    addFlags(android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP)
                }
                val pendingIntent = android.app.PendingIntent.getActivity(
                    activity, 0, intent,
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT or
                        android.app.PendingIntent.FLAG_MUTABLE
                )
                val filters = arrayOf(
                    android.content.IntentFilter(android.nfc.NfcAdapter.ACTION_TAG_DISCOVERED),
                    android.content.IntentFilter(android.nfc.NfcAdapter.ACTION_TECH_DISCOVERED)
                )
                val techLists = arrayOf(
                    arrayOf("android.nfc.tech.MifareClassic"),
                    arrayOf("android.nfc.tech.IsoDep")
                )
                nfcAdapter.enableForegroundDispatch(activity, pendingIntent, filters, techLists)
            } catch (e: Exception) {
                Log.w("SessionNFC", "enableForegroundDispatch failed: ${e.message}")
            }
            NfcReaderRefCount.acquire()
            acquired = true
        }
        onDispose {
            if (acquired && nfcAdapter != null && activity != null && NfcReaderRefCount.releaseAndShouldDisable()) {
                try { nfcAdapter.disableReaderMode(activity) } catch (_: Exception) {}
                try { nfcAdapter.disableForegroundDispatch(activity) } catch (_: Exception) {}
            }
        }
    }

    if (state.kind == SessionFlowViewModel.FlowKind.TAP_PASSENGER ||
        state.kind == SessionFlowViewModel.FlowKind.OPEN_TRIP ||
        state.kind == SessionFlowViewModel.FlowKind.CLOSE_TRIP
    ) {
        ru.asop.terminal.ui.siyanie.SiyanieTheme {
            if (state.kind == SessionFlowViewModel.FlowKind.TAP_PASSENGER) {
                Box(modifier = Modifier.fillMaxSize()) {
                    extraChildren?.invoke(state)
                }
            } else {
                ru.asop.terminal.ui.siyanie.SiyanieDriverFlow(
                    state = state,
                    viewModel = viewModel,
                    onExit = onConfirmedNavigateBack,
                    onConfirm = { onConfirm(viewModel) }
                )
            }
        }
        return
    }

    Scaffold(
        topBar = { OmegaTopAppBar(title = title, onBackClick = onConfirmedNavigateBack) },
        containerColor = OmegaColors.Background
    ) { padding ->
        if (state.kind == SessionFlowViewModel.FlowKind.TAP_PASSENGER) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(OmegaColors.Background)
                    .padding(padding),
                contentAlignment = Alignment.Center
            ) {
                extraChildren?.invoke(state)
            }
        } else {
            // Кнопки держим в фиксированной нижней зоне: на 720×1280 контент
            // (подсказка + карточка NFC + баннеры) выше экрана, и раньше кнопка
            // «Закрыть смену» уезжала за нижнюю границу — до неё нельзя было добраться.
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(OmegaColors.Background)
                    .padding(padding)
            ) {
                val submitting = state.submitState == SessionFlowViewModel.SubmitState.SUBMITTING
                val disabled = submitting || state.cardStep != SessionFlowViewModel.CardStep.AUTH_OK

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 16.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Spacer(Modifier.height(4.dp))

                val closeHint = when (state.kind) {
                    SessionFlowViewModel.FlowKind.CLOSE_SHIFT ->
                        "Закрыть смену может любой водитель этого перевозчика, диспетчер, администратор перевозчика / организатора / региона / главный администратор."
                    SessionFlowViewModel.FlowKind.CLOSE_TRIP ->
                        "Закрыть рейс может любой водитель этого перевозчика, диспетчер, администратор перевозчика / организатора / региона / главный администратор."
                    else -> null
                }
                if (closeHint != null) {
                    Text(
                        closeHint,
                        style = MaterialTheme.typography.bodyMedium,
                        color = OmegaColors.InkSecondary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                // Step 1 — card tap
                TapStatusCard(state)

                // Optional extra widgets
                extraChildren?.invoke(state)

                if (state.infoMessage != null) {
                    StatusBanner(text = state.infoMessage!!, kind = BannerKind.Success)
                }
                if (state.errorMessage != null && state.submitState == SessionFlowViewModel.SubmitState.FAILED) {
                    StatusBanner(text = state.errorMessage!!, kind = BannerKind.Error)
                }
                Spacer(Modifier.height(8.dp))
                }   // scrollable content

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .padding(top = 8.dp, bottom = 16.dp)
                ) {
                    OmegaButton(
                        text = if (submitting) "Отправка…" else confirmLabel,
                        onClick = { onConfirm(viewModel) },
                        enabled = !disabled,
                        loading = submitting
                    )
                    Spacer(Modifier.height(10.dp))
                    OmegaOutlinedButton(
                        text = "Отмена",
                        onClick = onConfirmedNavigateBack
                    )
                }
            }
        }
    }
}

@Composable
private fun TapStatusCard(state: SessionFlowViewModel.State) {
    val isWaiting = state.cardStep == SessionFlowViewModel.CardStep.WAITING_TAP ||
        state.cardStep == SessionFlowViewModel.CardStep.IDLE
    val isProcessing = state.cardStep == SessionFlowViewModel.CardStep.PROCESSING
    val isSuccess = state.cardStep == SessionFlowViewModel.CardStep.AUTH_OK
    val isError = state.cardStep == SessionFlowViewModel.CardStep.AUTH_DENIED ||
        state.cardStep == SessionFlowViewModel.CardStep.NOT_DRIVER ||
        state.cardStep == SessionFlowViewModel.CardStep.NFC_ERROR

    val bg = when {
        isSuccess -> OmegaColors.SuccessBg
        isError -> OmegaColors.ErrorBg
        isProcessing -> OmegaColors.WarningBg
        else -> OmegaColors.Surface
    }

    OmegaCard {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (isWaiting) {
                val (title, subtitle) = when (state.kind) {
                    SessionFlowViewModel.FlowKind.CLOSE_SHIFT,
                    SessionFlowViewModel.FlowKind.CLOSE_TRIP ->
                        "Приложите карту для подтверждения" to "Водитель, диспетчер или администратор"
                    else ->
                        "Приложите карту водителя" to "Водитель, диспетчер или администратор"
                }
                TapCardPrompt(
                    title = title,
                    subtitle = subtitle,
                    icon = {
                        // Компактная эмблема вместо большой иллюстрации: на 720×1280
                        // картинка 180dp выталкивала кнопку подтверждения за экран.
                        Box(
                            modifier = Modifier
                                .size(72.dp)
                                .background(OmegaColors.Primary, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Contactless,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(36.dp)
                            )
                        }
                    }
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(80.dp)
                        .background(
                            when {
                                isSuccess -> OmegaColors.Success
                                isError -> OmegaColors.Error
                                isProcessing -> OmegaColors.Warning
                                else -> OmegaColors.Primary
                            },
                            CircleShape
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    when {
                        isSuccess -> Icon(Icons.Default.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(40.dp))
                        isError -> Icon(Icons.Default.Close, contentDescription = null, tint = Color.White, modifier = Modifier.size(40.dp))
                        isProcessing -> CircularProgressIndicator(color = Color.White, modifier = Modifier.size(36.dp), strokeWidth = 3.dp)
                        else -> Icon(Icons.Default.Warning, contentDescription = null, tint = Color.White, modifier = Modifier.size(40.dp))
                    }
                }
                Spacer(Modifier.height(16.dp))
                val stateCard = when (state.cardStep) {
                    SessionFlowViewModel.CardStep.WAITING_TAP -> "Ожидание NFC tap"
                    SessionFlowViewModel.CardStep.PROCESSING -> "Чтение карты…"
                    SessionFlowViewModel.CardStep.AUTH_OK -> "Авторизован"
                    SessionFlowViewModel.CardStep.AUTH_DENIED -> "Доступ запрещён"
                    SessionFlowViewModel.CardStep.NOT_DRIVER -> "Роль не подходит"
                    SessionFlowViewModel.CardStep.NFC_ERROR -> "NFC ошибка"
                    SessionFlowViewModel.CardStep.IDLE -> "Готов к tap"
                }
                Text(
                    stateCard,
                    style = MaterialTheme.typography.headlineSmall,
                    color = when {
                        isSuccess -> OmegaColors.Success
                        isError -> OmegaColors.Error
                        isProcessing -> OmegaColors.Warning
                        else -> OmegaColors.Ink
                    }
                )
                if (state.lastTapUidHex != null) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "UID: ${state.lastTapUidHex}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = OmegaColors.InkSecondary
                    )
                }
            }

            state.cardTap?.let { tap ->
                Spacer(Modifier.height(16.dp))
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = OmegaColors.Background),
                    shape = MaterialTheme.shapes.medium
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            tap.userFullName,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = OmegaColors.Ink
                        )
                        Text(
                            "Роли: ${tap.roles.joinToString(", ")}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = OmegaColors.InkSecondary
                        )
                    }
                }
            }

            state.errorMessage?.let { err ->
                if (state.cardStep != SessionFlowViewModel.CardStep.AUTH_OK) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "Ошибка: $err",
                        style = MaterialTheme.typography.bodyMedium,
                        color = OmegaColors.Error,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

private fun resolveActivity(ctx: Context): Activity? {
    var c: Context? = ctx
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}
