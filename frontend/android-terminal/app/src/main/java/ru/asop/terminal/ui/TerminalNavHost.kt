package ru.asop.terminal.ui

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ListAlt
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.AddCard
import androidx.compose.material.icons.filled.Assignment
import androidx.compose.material.icons.filled.CardMembership
import androidx.compose.material.icons.filled.ConfirmationNumber
import androidx.compose.material.icons.filled.Contactless
import androidx.compose.material.icons.filled.DirectionsBus
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.PauseCircle
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Receipt
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import kotlinx.coroutines.launch
import ru.asop.terminal.ui.screen.CardActivationScreen
import ru.asop.terminal.ui.screen.TopUpScreen
import ru.asop.terminal.ui.screen.CardReadScreen
import ru.asop.terminal.ui.screen.CloseShiftScreen
import ru.asop.terminal.ui.screen.CloseTripScreen
import ru.asop.terminal.ui.screen.KrsHandoverScreen
import ru.asop.terminal.ui.screen.MainScreen
import ru.asop.terminal.ui.screen.SessionFlowViewModel
import ru.asop.terminal.ui.screen.OpenShiftScreen
import ru.asop.terminal.ui.screen.OpenTripScreen
import ru.asop.terminal.ui.screen.ProvisioningScreen
import ru.asop.terminal.ui.screen.ReferenceSyncViewModel
import ru.asop.terminal.ui.screen.RegistrationScreen
import ru.asop.terminal.ui.screen.TerminalViewModel
import ru.asop.terminal.ui.theme.OmegaColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TerminalNavHost() {
    val navController = rememberNavController()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    val terminalViewModel: TerminalViewModel = hiltViewModel()
    val terminalId by terminalViewModel.terminalId.collectAsState()
    val terminalInfo by terminalViewModel.terminalInfo.collectAsState()

    // Состояние смены/маршрута для state-aware пунктов меню. VM activity-scoped:
    // только наблюдает Room, экраны используют свои экземпляры.
    val sessionHintViewModel: SessionFlowViewModel = hiltViewModel()
    val sessionState by sessionHintViewModel.state.collectAsState()

    val referenceSyncViewModel: ReferenceSyncViewModel = hiltViewModel()
    val pendingDeltaCount by referenceSyncViewModel.pendingDeltaCount.collectAsState()
    val activeReferenceCount by referenceSyncViewModel.activeReferenceCount.collectAsState()
    val deltaJobsEnabled by referenceSyncViewModel.deltaJobsEnabled.collectAsState()

    var showCertDialog by remember { mutableStateOf(false) }
    var showReferencesDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val tid = terminalViewModel.getStoredTerminalId()
        val certReady = terminalViewModel.isCertificateReady()
        if (certReady && tid != null) {
            terminalViewModel.loadTerminal(tid)
        }
    }

    if (showCertDialog) {
        AlertDialog(
            onDismissRequest = { showCertDialog = false },
            title = { Text("Перевыпуск сертификата") },
            text = { Text("Текущий сертификат будет удалён. Продолжить?") },
            confirmButton = {
                TextButton(onClick = {
                    showCertDialog = false
                    terminalViewModel.regenerateCert()
                    navController.navigate("provisioning") {
                        popUpTo(0) { inclusive = true }
                    }
                }) { Text("Да") }
            },
            dismissButton = {
                TextButton(onClick = { showCertDialog = false }) { Text("Отмена") }
            }
        )
    }

    if (showReferencesDialog) {
        AlertDialog(
            onDismissRequest = { showReferencesDialog = false },
            title = { Text("Справочники") },
            text = {
                Text(
                    "Строк в локальных справочниках: $activeReferenceCount\n" +
                        "Активных задач загрузки: $pendingDeltaCount"
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showReferencesDialog = false
                    referenceSyncViewModel.requestFullSync()
                }) { Text("Полная выкачка") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showReferencesDialog = false
                    referenceSyncViewModel.requestDeltaSync()
                }) { Text("Инкрементальная загрузка сейчас") }
            }
        )
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = OmegaColors.Surface
            ) {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Spacer(Modifier.height(20.dp))
                    Text(
                        text = "АСОП Терминал",
                        style = MaterialTheme.typography.titleLarge,
                        color = OmegaColors.Ink,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                    )
                    Text(
                        text = "ID: ${terminalInfo?.id ?: terminalId ?: "—"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = OmegaColors.InkMuted,
                        modifier = Modifier.padding(horizontal = 20.dp)
                    )
                    Text(
                        text = "Серийный: ${terminalViewModel.androidId}",
                        style = MaterialTheme.typography.bodySmall,
                        color = OmegaColors.InkMuted,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp)
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 12.dp, horizontal = 20.dp),
                        color = OmegaColors.Background
                    )

                    DrawerGroup("Терминал") {
                        DrawerItem(
                            icon = Icons.Default.Settings,
                            label = "Сертификат",
                            onClick = {
                                scope.launch { drawerState.close() }
                                showCertDialog = true
                            }
                        )
                        DrawerItem(
                            icon = Icons.Default.Assignment,
                            label = "Регистрация терминала",
                            onClick = {
                                scope.launch { drawerState.close() }
                                if (terminalId == null) navController.navigate("provisioning")
                                else navController.navigate("registration")
                            }
                        )
                    }

                    DrawerGroup("Карты") {
                        DrawerItem(
                            icon = Icons.Default.Contactless,
                            label = "Прочитать карту",
                            onClick = {
                                scope.launch { drawerState.close() }
                                navController.navigate("card-read")
                            }
                        )
                        DrawerItem(
                            icon = Icons.Default.AddCard,
                            label = "Активация карт",
                            onClick = {
                                scope.launch { drawerState.close() }
                                navController.navigate("card-activation")
                            }
                        )
                        DrawerItem(
                            icon = Icons.Default.CardMembership,
                            label = "Пополнить карту",
                            onClick = {
                                scope.launch { drawerState.close() }
                                navController.navigate("top-up")
                            }
                        )
                    }

                    DrawerGroup("Смена и маршрут") {
                        // Пункты зависят от реального состояния: закрыта смена →
                        // только «Открыть смену»; открыта → «Открыть маршрут» и
                        // «Закрыть смену»; открыт маршрут → «Перейти к маршруту» +
                        // «Закрыть смену» (маршрут закроется вместе с ней).
                        val shift = sessionState.openShift
                        val trip = sessionState.openTrip

                        if (shift == null) {
                            DrawerItem(
                                icon = Icons.Default.PlayCircle,
                                label = "Открыть смену",
                                onClick = {
                                    scope.launch { drawerState.close() }
                                    navController.navigate("open-shift")
                                }
                            )
                        } else {
                            DrawerItem(
                                icon = Icons.Default.DirectionsBus,
                                label = if (trip != null) "Перейти к маршруту" else "Открыть маршрут",
                                onClick = {
                                    scope.launch { drawerState.close() }
                                    navController.navigate("open-trip")
                                }
                            )
                            DrawerItem(
                                icon = Icons.AutoMirrored.Filled.Logout,
                                label = "Закрыть смену",
                                onClick = {
                                    scope.launch { drawerState.close() }
                                    navController.navigate("close-shift")
                                }
                            )
                        }
                        DrawerItem(
                            icon = Icons.Default.Assignment,
                            label = "Передать данные КРС",
                            onClick = {
                                scope.launch { drawerState.close() }
                                navController.navigate("krs-handover")
                            }
                        )
                    }

                    DrawerGroup("Справочники") {
                        DrawerItem(
                            icon = Icons.Default.Download,
                            label = "Загрузить справочники",
                            onClick = {
                                scope.launch { drawerState.close() }
                                showReferencesDialog = true
                            }
                        )
                        DrawerItem(
                            icon = if (deltaJobsEnabled) Icons.Default.PauseCircle else Icons.Default.PlayCircle,
                            label = if (deltaJobsEnabled) "Остановить инкрементальную загрузку" else "Запустить инкрементальную загрузку",
                            onClick = {
                                scope.launch { drawerState.close() }
                                referenceSyncViewModel.toggleDeltaJobs()
                            }
                        )
                    }
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    ) {
        // Сценарии «Сияние Pro» (открытие/закрытие маршрута) — полноэкранные:
        // системный топ-бар и отступы под него убираем, у экрана своя шапка «Назад».
        val backStackEntry = navController.currentBackStackEntryAsState().value
        val currentRoute = backStackEntry?.destination?.route
        val immersiveRoute = currentRoute == "open-trip" || currentRoute == "close-trip"

        Scaffold(
            topBar = {
                if (!immersiveRoute) {
                    TopAppBar(
                        title = { Text("АСОП Терминал", style = MaterialTheme.typography.titleLarge) },
                        navigationIcon = {
                            IconButton(onClick = { scope.launch { drawerState.open() } }) {
                                Icon(Icons.Default.Menu, contentDescription = "Меню", tint = OmegaColors.Ink)
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = OmegaColors.Surface)
                    )
                }
            },
            containerColor = OmegaColors.Background
        ) { paddingValues ->
            NavHost(
                navController = navController,
                startDestination = "welcome",
                modifier = Modifier.padding(if (immersiveRoute) androidx.compose.foundation.layout.PaddingValues(0.dp) else paddingValues)
            ) {
                composable("welcome") {
                    val isRegistered = terminalId != null
                    WelcomeScreen(
                        terminalRegistered = isRegistered,
                        onNavigateToMain = {
                            navController.navigate("main") {
                                popUpTo(0) { inclusive = true }
                            }
                        },
                        onNavigateToCertificate = {
                            navController.navigate("provisioning") {
                                popUpTo("welcome") { inclusive = true }
                            }
                        }
                    )
                }
                composable("provisioning") {
                    ProvisioningScreen(
                        onProvisioned = { navController.navigate("registration") }
                    )
                }
                composable("registration") {
                    RegistrationScreen(
                        onRegistered = { navController.navigate("main") }
                    )
                }
                composable("main") {
                    MainScreen(
                        onOpenShift = { navController.navigate("open-shift") },
                        onOpenTrip = { navController.navigate("open-trip") },
                        onCloseShift = { navController.navigate("close-shift") }
                    )
                }
                composable("card-read") {
                    CardReadScreen(
                        onBack = { navController.popBackStack() }
                    )
                }
                composable("card-activation") {
                    // Активация (регистрация) карты — единственная операция, которой
                    // интернет обязателен: сервер подписывает identity и регистрирует карту,
                    // только потом данные доезжают до терминала дельтой.
                    val online = rememberIsOnline()
                    RequireTerminalRegistration(
                        isRegistered = terminalId != null && online,
                        onNavigateToCertificate = if (terminalId == null) {
                            {
                                navController.navigate("provisioning") {
                                    popUpTo(0) { inclusive = true }
                                }
                            }
                        } else null,
                        title = if (terminalId == null) "Терминал не зарегистрирован"
                                else "Нет подключения к интернету",
                        message = if (terminalId == null)
                            "Для выполнения этой операции необходимо зарегистрировать терминал.\n\nНажмите кнопку ниже, чтобы перейти к настройке сертификата и пройти регистрацию."
                        else
                            "Активация карты возможна только при подключении к интернету.\n\nПодключите Wi-Fi — экран откроется автоматически."
                    ) {
                        CardActivationScreen(
                            onBack = { navController.popBackStack() },
                            onNavigateHome = {
                                navController.navigate("main") {
                                    popUpTo(0) { inclusive = true }
                                }
                            }
                        )
                    }
                }
                composable("top-up") {
                    RequireTerminalRegistration(
                        isRegistered = terminalId != null,
                        onNavigateToCertificate = {
                            navController.navigate("provisioning") {
                                popUpTo(0) { inclusive = true }
                            }
                        }
                    ) {
                        TopUpScreen(
                            onBack = { navController.popBackStack() }
                        )
                    }
                }
                composable("open-shift") {
                    // Зарегистрированный терминал открывает смену ОФЛАЙН (без Wi-Fi):
                    // интернет нужен только для первичной регистрации и активации карт.
                    // Накопленные события и дельту догонит NetworkMonitor/SyncWorker, когда
                    // сеть появится.
                    RequireTerminalRegistration(
                        isRegistered = terminalId != null,
                        onNavigateToCertificate = {
                            navController.navigate("provisioning") {
                                popUpTo(0) { inclusive = true }
                            }
                        },
                        title = "Терминал не зарегистрирован",
                        message = "Для открытия смены необходимо зарегистрировать терминал.\n\nНажмите кнопку ниже, чтобы перейти к настройке сертификата и пройти регистрацию."
                    ) {
                        OpenShiftScreen(onConfirmed = { navController.popBackStack() })
                    }
                }
                composable("close-shift") {
                    CloseShiftScreen(onConfirmed = { navController.popBackStack() })
                }
                composable("open-trip") {
                    OpenTripScreen(onConfirmed = { navController.popBackStack() })
                }
                composable("close-trip") {
                    CloseTripScreen(onConfirmed = { navController.popBackStack() })
                }
                composable("krs-handover") {
                    KrsHandoverScreen(onFinished = { navController.popBackStack() })
                }
            }
        }
    }
}

@Composable
private fun DrawerGroup(
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    Column {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = OmegaColors.InkMuted,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
        )
        content()
        Spacer(Modifier.height(4.dp))
    }
}

@Composable
private fun DrawerItem(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit
) {
    NavigationDrawerItem(
        icon = { Icon(icon, contentDescription = null, tint = OmegaColors.Ink) },
        label = { Text(label, color = OmegaColors.Ink) },
        selected = false,
        onClick = onClick,
        modifier = Modifier.padding(horizontal = 12.dp),
        colors = NavigationDrawerItemDefaults.colors(
            unselectedContainerColor = OmegaColors.Surface,
            unselectedTextColor = OmegaColors.Ink,
            unselectedIconColor = OmegaColors.Ink
        )
    )
}

/**
 * Реактивное состояние «есть интернет» (NET_CAPABILITY_INTERNET у активной сети).
 * Используется для гейтов, которым сеть действительно нужна (активация карт);
 * смена/маршрут/оплата работают офлайн.
 */
@Composable
private fun rememberIsOnline(): Boolean {
    val context = LocalContext.current
    val cm = remember(context) {
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    }
    fun now(): Boolean {
        val caps = cm.activeNetwork?.let { cm.getNetworkCapabilities(it) } ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }
    val online = remember { mutableStateOf(now()) }
    DisposableEffect(cm) {
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: android.net.Network) { online.value = now() }
            override fun onLost(network: android.net.Network) { online.value = now() }
            override fun onCapabilitiesChanged(
                network: android.net.Network,
                caps: NetworkCapabilities
            ) { online.value = now() }
        }
        try { cm.registerDefaultNetworkCallback(cb) } catch (_: Exception) {}
        online.value = now()
        onDispose { try { cm.unregisterNetworkCallback(cb) } catch (_: Exception) {} }
    }
    return online.value
}
