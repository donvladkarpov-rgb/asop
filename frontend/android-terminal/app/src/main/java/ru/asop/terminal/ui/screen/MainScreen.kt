package ru.asop.terminal.ui.screen

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import kotlinx.coroutines.launch
import ru.asop.terminal.db.SyncPreferences
import ru.asop.terminal.service.GpsTrackingService
import ru.asop.terminal.ui.components.OmegaButton
import ru.asop.terminal.ui.components.OmegaCard
import ru.asop.terminal.ui.theme.OmegaColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    terminalViewModel: TerminalViewModel = hiltViewModel(),
    syncViewModel: SyncViewModel = hiltViewModel(),
    referenceSyncViewModel: ReferenceSyncViewModel = hiltViewModel(),
    sessionFlowViewModel: SessionFlowViewModel = hiltViewModel(),
    certExpiryViewModel: CertExpiryViewModel = hiltViewModel(),
    onOpenShift: () -> Unit = {},
    onOpenTrip: () -> Unit = {},
    onCloseShift: () -> Unit = {}
) {
    val terminalState by terminalViewModel.state.collectAsState()
    val terminal by terminalViewModel.terminalInfo.collectAsState()
    val terminalId by terminalViewModel.terminalId.collectAsState()
    val regionLabel by terminalViewModel.regionLabel.collectAsState()
    val carrierLabel by terminalViewModel.carrierLabel.collectAsState()
    val certStatus by certExpiryViewModel.status.collectAsState()
    val pendingCount by syncViewModel.pendingCount.collectAsState()
    val currentSession by syncViewModel.currentSession.collectAsState()
    val lastSyncTime by syncViewModel.lastSyncTime.collectAsState()
    val activeReferenceCount by referenceSyncViewModel.activeReferenceCount.collectAsState()
    val pendingDeltaCount by referenceSyncViewModel.pendingDeltaCount.collectAsState()
    val deltaProgress by referenceSyncViewModel.deltaProgress.collectAsState()
    val sessionState by sessionFlowViewModel.state.collectAsState()

    LaunchedEffect(terminalId) {
        if (terminalId != null && terminal == null) {
            terminalViewModel.loadTerminal(terminalId!!)
        }
    }

    val context = LocalContext.current
    val syncPreferences = remember { SyncPreferences(context) }
    val gpsEnabled by syncPreferences.gpsEnabled.collectAsState(initial = true)
    // Кэш инвентарного номера: показываем карточку «Терминал» и без связи с сервером.
    val cachedTerminalNumber by syncPreferences.terminalNumber.collectAsState(initial = null)
    LaunchedEffect(gpsEnabled) {
        if (gpsEnabled) GpsTrackingService.start(context)
        else GpsTrackingService.stop(context)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("АСОП Терминал", style = MaterialTheme.typography.titleLarge) },
                actions = {
                    if (pendingCount > 0) {
                        BadgedBox(badge = { Badge { Text("$pendingCount") } }) {
                            Text("Ожидание", style = MaterialTheme.typography.bodyMedium)
                        }
                        Spacer(Modifier.width(12.dp))
                    }
                    Switch(
                        checked = syncViewModel.syncEnabled.collectAsState().value,
                        onCheckedChange = { syncViewModel.setSyncEnabled(it) }
                    )
                    Spacer(Modifier.width(8.dp))
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = OmegaColors.Surface)
            )
        },
        bottomBar = {
            Column {
                UploadInformer(
                    pendingCount = pendingCount,
                    sendingProgress = syncViewModel.syncEnabled.collectAsState().value,
                    modifier = Modifier.fillMaxWidth()
                )
                val androidContext = LocalContext.current
                CertExpiryInformer(
                    status = certStatus,
                    onRenew = { certExpiryViewModel.refresh() }
                )
                val syncActive = pendingDeltaCount > 0 || deltaProgress != null
                AnimatedVisibility(
                    visible = syncActive,
                    enter = slideInVertically { it },
                    exit = slideOutVertically { it }
                ) {
                    Surface(
                        tonalElevation = 2.dp,
                        color = OmegaColors.BlueSoft,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column {
                            val p = deltaProgress
                            if (p != null && p.totalChunks > 0) {
                                LinearProgressIndicator(
                                    progress = { p.fraction },
                                    modifier = Modifier.fillMaxWidth(),
                                    color = OmegaColors.Primary,
                                    trackColor = OmegaColors.BlueSoft3
                                )
                            } else {
                                LinearProgressIndicator(
                                    modifier = Modifier.fillMaxWidth(),
                                    color = OmegaColors.Primary,
                                    trackColor = OmegaColors.BlueSoft3
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                if (p != null && p.totalChunks > 0 && p.fraction > 0f) {
                                    val estimated = (activeReferenceCount / p.fraction).toInt()
                                    Text(
                                        text = "Скачано: $activeReferenceCount/$estimated строк",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = OmegaColors.InkSecondary
                                    )
                                    Text(
                                        text = "${p.currentChunk}/${p.totalChunks}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = OmegaColors.Primary
                                    )
                                } else if (pendingDeltaCount > 0) {
                                    Text(
                                        text = "Скачано: $activeReferenceCount строк",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = OmegaColors.InkSecondary
                                    )
                                    Text(
                                        text = "Загрузка...",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = OmegaColors.Primary
                                    )
                                } else {
                                    Text(
                                        text = "Скачано: $activeReferenceCount строк",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = OmegaColors.InkSecondary
                                    )
                                }
                            }
                        }
                    }
                }
                ShiftTripInformer(state = sessionState)
            }
        },
        containerColor = OmegaColors.Background
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .background(OmegaColors.Background)
                .padding(padding)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                OmegaCard {
                    Column {
                        Text(
                            text = "Смена",
                            style = MaterialTheme.typography.labelLarge,
                            color = OmegaColors.InkMuted
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = when {
                                sessionState.openTrip != null -> "Маршрут открыт"
                                sessionState.openShift != null -> "Смена открыта"
                                else -> "Закрыта"
                            },
                            style = MaterialTheme.typography.headlineSmall,
                            color = if (sessionState.openShift != null) OmegaColors.Success else OmegaColors.Ink
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = when {
                                sessionState.openTrip != null -> "Маршрут открыт — прикладывайте карты пассажиров."
                                sessionState.openShift != null -> "Смена открыта. Откройте маршрут через меню."
                                else -> "Откройте смену, чтобы начать маршрут и принимать оплату."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = OmegaColors.InkSecondary
                        )
                        Spacer(Modifier.height(14.dp))
                        when {
                            sessionState.openShift == null ->
                                OmegaButton(text = "Открыть смену", onClick = onOpenShift)
                            sessionState.openTrip == null ->
                                OmegaButton(text = "Открыть маршрут", onClick = onOpenTrip)
                            else ->
                                OmegaButton(text = "Перейти к маршруту", onClick = onOpenTrip)
                        }
                        if (sessionState.openShift != null) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = "Закрыть смену — в меню (маршрут закроется автоматически)",
                                style = MaterialTheme.typography.bodySmall,
                                color = OmegaColors.InkMuted
                            )
                        }
                    }
                }
            }

            item {
                terminal?.let { t ->
                    OmegaCard(title = "Терминал") {
                        InfoRow("Регион", regionLabel)
                        InfoRow("Перевозчик", carrierLabel)
                        InfoRow("Серийный номер", t.terminalSerial)
                        t.terminalModel?.let { InfoRow("Модель", it) }
                        t.terminalNumber?.let { InfoRow("Инвентарный №", it) }
                    }
                } ?: run {
                    if (terminalState is TerminalViewModel.UiState.Error) {
                        // Офлайн после перезагрузки: сервер недоступен, но терминал
                        // зарегистрирован — показываем локальные данные вместо ошибки.
                        OmegaCard(title = "Терминал") {
                            InfoRow("Регион", regionLabel)
                            InfoRow("Перевозчик", carrierLabel)
                            InfoRow("Серийный номер", terminalViewModel.androidId)
                            cachedTerminalNumber?.let { InfoRow("Инвентарный №", it) }
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = (terminalState as TerminalViewModel.UiState.Error).message,
                                color = OmegaColors.InkMuted,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    } else {
                        OmegaCard {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                CircularProgressIndicator(color = OmegaColors.Primary)
                                Spacer(Modifier.height(8.dp))
                                Text("Загрузка данных терминала...", color = OmegaColors.InkSecondary)
                            }
                        }
                    }
                }
            }

            item {
                OmegaCard(title = "Синхронизация") {
                    InfoRow("Ожидают отправки", "$pendingCount")
                    currentSession?.let { session ->
                        InfoRow("Сессия", if (session.status == "OPEN") "Открыта" else "Закрыта")
                    }
                    lastSyncTime?.let { time ->
                        val sdf = SimpleDateFormat("HH:mm:ss, dd.MM.yyyy", Locale.getDefault())
                        InfoRow("Последняя синхр.", sdf.format(Date(time)))
                    }
                    Spacer(Modifier.height(12.dp))
                    OmegaButton(
                        text = "Синхронизировать сейчас",
                        onClick = { syncViewModel.triggerSync() }
                    )
                }
            }

            item {
                GpsTrackingCard()
            }
        }
    }
}

@Composable
private fun GpsTrackingCard() {
    val context = LocalContext.current
    val syncPreferences = remember { SyncPreferences(context) }
    val gpsEnabled by syncPreferences.gpsEnabled.collectAsState(initial = true)
    // Кэш инвентарного номера: показываем карточку «Терминал» и без связи с сервером.
    val cachedTerminalNumber by syncPreferences.terminalNumber.collectAsState(initial = null)
    val coroutineScope = rememberCoroutineScope()
    OmegaCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(
                    text = "Геопозиция",
                    style = MaterialTheme.typography.titleMedium,
                    color = OmegaColors.Ink
                )
                Text(
                    text = if (gpsEnabled) "Активна" else "Остановлена",
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (gpsEnabled) OmegaColors.Success else OmegaColors.InkSecondary
                )
            }
            Switch(
                checked = gpsEnabled,
                onCheckedChange = { active ->
                    coroutineScope.launch {
                        syncPreferences.setGpsEnabled(active)
                    }
                    if (active) GpsTrackingService.start(context)
                    else GpsTrackingService.stop(context)
                },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = OmegaColors.Surface,
                    checkedTrackColor = OmegaColors.Success,
                    uncheckedThumbColor = OmegaColors.Surface,
                    uncheckedTrackColor = OmegaColors.InkMuted.copy(alpha = 0.3f)
                )
            )
        }
    }
}

@Composable
internal fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = OmegaColors.InkSecondary
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyLarge,
            color = OmegaColors.Ink
        )
    }
}

@Composable
private fun CertExpiryInformer(
    status: CertExpiryViewModel.Status,
    onRenew: () -> Unit
) {
    when (status) {
        CertExpiryViewModel.Status.NotProvisioned,
        is CertExpiryViewModel.Status.Ok -> { /* invisible */ }
        is CertExpiryViewModel.Status.Warning -> {
            Surface(
                color = OmegaColors.WarningBg,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Сертификат истекает через ${status.daysLeft} дн.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = OmegaColors.Warning
                    )
                    TextButton(onClick = onRenew) {
                        Text("Продлить", color = OmegaColors.Warning)
                    }
                }
            }
        }
        is CertExpiryViewModel.Status.Critical -> {
            Surface(
                color = OmegaColors.ErrorBg,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (status.expired)
                            "Сертификат ПРОСРОЧЕН! Sync не работает."
                        else
                            "Сертификат истекает через ${status.daysLeft} дн. — продлите сейчас",
                        style = MaterialTheme.typography.bodyMedium,
                        color = OmegaColors.Error
                    )
                    TextButton(onClick = onRenew) {
                        Text("Продлить", color = OmegaColors.Error)
                    }
                }
            }
        }
    }
}

@Composable
private fun UploadInformer(
    pendingCount: Int,
    sendingProgress: Boolean,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = pendingCount > 0 || sendingProgress,
        enter = androidx.compose.animation.fadeIn(),
        exit = androidx.compose.animation.fadeOut()
    ) {
        Surface(
            color = OmegaColors.BlueSoft,
            modifier = modifier
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = if (pendingCount > 0) "Отправка: $pendingCount в очереди" else "Sync активен",
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (pendingCount > 0) OmegaColors.InkSecondary else OmegaColors.Primary
                )
                Icon(
                    imageVector = Icons.Default.Sync,
                    contentDescription = null,
                    tint = OmegaColors.Primary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun ShiftTripInformer(state: SessionFlowViewModel.State) {
    val shift = state.openShift
    val trip = state.openTrip
    // Ничего не открыто — полосу не показываем вовсе. Если открыто и то и другое,
    // приоритет у маршрута (смена в этот момент и так подразумевается открытой).
    if (shift == null && trip == null) return
    val bg = when {
        trip != null -> OmegaColors.SuccessBg
        shift != null -> OmegaColors.WarningBg
        else -> OmegaColors.Background
    }
    val textColor = when {
        trip != null -> OmegaColors.Success
        shift != null -> OmegaColors.Warning
        else -> OmegaColors.InkSecondary
    }
    val msg = when {
        trip != null -> state.informerText?.takeIf { it.startsWith("Маршрут") }
            ?: "Маршрут открыт"
        else -> state.informerText?.takeIf { it.startsWith("Смена открыта") }
            ?: "Смена открыта"
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = bg
    ) {
        Text(
            text = msg,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            color = textColor
        )
    }
}
