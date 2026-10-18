package ru.asop.terminal.ui.screen

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.nfc.NfcAdapter
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Nfc
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import ru.asop.terminal.ui.components.OmegaButton
import ru.asop.terminal.ui.components.OmegaOutlinedButton
import ru.asop.terminal.ui.components.OmegaTextField
import ru.asop.terminal.ui.components.StepProgressBar
import ru.asop.terminal.ui.components.PhoneNfcIcon
import ru.asop.terminal.ui.components.SuccessIcon
import ru.asop.terminal.ui.components.TapCardPrompt
import ru.asop.terminal.ui.theme.OmegaColors
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import ru.asop.nfc.AsopCardType
import ru.asop.terminal.nfc.NfcReaderRefCount

/**
 * Экран активации карт АСОП (промпт 005, п.9).
 * Пошаговый flow: root-логин / авторизующая карта → целевая карта → поля →
 * sign+activate+прошивка.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CardActivationScreen(
    type: AsopCardType? = null,
    onBack: () -> Unit,
    onNavigateHome: () -> Unit = {},
    viewModel: CardActivationViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsState()
    val nfcAdapter = remember { viewModel.nfcAdapter }
    val context = LocalContext.current
    val activity = remember { context.findHostActivity() }

    // Reader mode держим включённым на всех шагах, где может понадобиться NFC:
    // авторизация картой, прикладывание целевой карты, прошивка.
    // В Step.Success — отключаем NFC-reader, чтобы любое новое прикладывание
    // карты не обрабатывалось (активация уже завершена).
    val needsNfc = state.step == CardActivationViewModel.Step.AuthForm ||
        state.step == CardActivationViewModel.Step.TargetCard ||
        state.step == CardActivationViewModel.Step.ReferenceForm ||
        state.step == CardActivationViewModel.Step.Busy
    val activeAdapter = nfcAdapter

    DisposableEffect(activeAdapter, activity, needsNfc) {
        var didAcquire = false
        if (activeAdapter != null && activity != null && activeAdapter.isEnabled && needsNfc) {
            activeAdapter.enableReaderMode(
                activity,
                { tag -> viewModel.onTagDiscovered(tag) },
                NfcAdapter.FLAG_READER_NFC_A or
                    NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK or
                    NfcAdapter.FLAG_READER_NO_PLATFORM_SOUNDS,
                null
            )
            // Промпт 014: общий рефкаунт всех NFC-экранов. Поздний onDispose этого
            // экрана (или SessionFlow/CardRead) не должен убивать чужой reader.
            NfcReaderRefCount.acquire()
            didAcquire = true
        } else if (activeAdapter != null && activity != null && !needsNfc) {
            // Step.Success / другие шаги без NFC. НЕ дизейблим напрямую: если другой
            // экран (например SessionFlowScreen в стеке) держит reader — оставляем его.
            if (NfcReaderRefCount.activeCount() == 0) {
                activeAdapter.disableReaderMode(activity)
            }
        }
        onDispose {
            // Промпт 014: physical disable только когда НИКТО больше не держит reader
            // (иначе late onDispose активации убивал reader «Открыть смену»).
            // release делаем ТОЛЬКО если этот инстанс сам армил (didAcquire) — иначе
            // невинное onDispose экрана без NFC уведёт счётчик в минус и убьёт чужой reader.
            if (activeAdapter != null && activity != null && didAcquire &&
                NfcReaderRefCount.releaseAndShouldDisable()
            ) {
                activeAdapter.disableReaderMode(activity)
            }
        }
    }

    Scaffold(
        topBar = {
            ru.asop.terminal.ui.components.OmegaTopAppBar(
                title = "Активация карты",
                onBackClick = {
                    viewModel.reset()
                    onBack()
                }
            )
        },
        containerColor = OmegaColors.Background
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(OmegaColors.Background)
                .padding(padding)
                .padding(horizontal = 20.dp)
                .verticalScroll(rememberScrollState())
        ) {
            val stepNumber = when {
                state.cardType == null -> 1
                state.step == CardActivationViewModel.Step.RootForm ||
                    state.step == CardActivationViewModel.Step.AuthForm -> 2
                state.step == CardActivationViewModel.Step.TargetCard ||
                    state.step == CardActivationViewModel.Step.NetworkCheck -> 3
                state.step == CardActivationViewModel.Step.ReferenceForm -> 4
                else -> null
            }
            if (stepNumber != null) {
                ru.asop.terminal.ui.components.StepHeader(
                    step = stepNumber,
                    of = 4,
                    title = when (stepNumber) {
                        1 -> "Выберите тип карты"
                        2 -> "Авторизация"
                        3 -> "Приложите карту"
                        4 -> "Заполните данные"
                        else -> ""
                    },
                    modifier = Modifier.padding(vertical = 8.dp)
                )
            }
            if (state.cardType == null) {
                TypeList(
                    onSelect = viewModel::onCardTypeSelected,
                    selected = type
                )
            } else {
                // Показываем выбранный тип и текущий шаг.
                when (state.step) {
                    CardActivationViewModel.Step.RootForm -> RootCallForm(state, viewModel)
                    CardActivationViewModel.Step.AuthForm,
                    CardActivationViewModel.Step.TargetCard,
                    CardActivationViewModel.Step.NetworkCheck -> NfcListeningCard(state, viewModel)
                    CardActivationViewModel.Step.ReferenceForm -> ReferenceForm(state, viewModel)
                    CardActivationViewModel.Step.Busy -> BusyCard(state)
                    CardActivationViewModel.Step.Error -> ErrorCard(state, viewModel)
                    CardActivationViewModel.Step.Done -> DoneCard(state, viewModel)
                    CardActivationViewModel.Step.Success -> SuccessCard(state, viewModel, onNavigateHome)
                }
            }
        }
    }
}

@Composable
private fun TypeList(
    selected: AsopCardType?,
    onSelect: (AsopCardType) -> Unit
) {
    var pending by remember { mutableStateOf(selected) }
    var query by remember { mutableStateOf("") }
    fun matches(type: AsopCardType) = query.isBlank() ||
        type.label.contains(query, ignoreCase = true) ||
        type.role.contains(query, ignoreCase = true)

    OmegaTextField(
        value = query,
        onValueChange = { query = it },
        placeholder = "Поиск роли",
        singleLine = true,
        modifier = Modifier.padding(bottom = 8.dp)
    )
    val staff = AsopCardType.STAFF.filter { matches(it) }
    if (staff.isNotEmpty()) {
        Text(
            "Персонал АСОП",
            style = MaterialTheme.typography.titleMedium,
            color = OmegaColors.Ink,
            modifier = Modifier.padding(vertical = 8.dp)
        )
        staff.forEach { type ->
            RoleRow(type = type, checked = pending == type, onCheck = { pending = type })
        }
    }
    val passengers = AsopCardType.PASSENGERS.filter { matches(it) }
    if (passengers.isNotEmpty()) {
        Spacer(Modifier.height(8.dp))
        Text(
            "Пассажиры",
            style = MaterialTheme.typography.titleMedium,
            color = OmegaColors.Ink,
            modifier = Modifier.padding(vertical = 8.dp)
        )
        passengers.forEach { type ->
            RoleRow(type = type, checked = pending == type, onCheck = { pending = type })
        }
    }

    if (pending != null) {
        Spacer(Modifier.height(20.dp))
        OmegaButton(text = "Продолжить", onClick = { onSelect(pending!!) })
    }
}

@Composable
private fun RoleRow(type: AsopCardType, checked: Boolean, onCheck: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheck() }
            .background(
                if (checked) OmegaColors.BlueSoft else OmegaColors.Surface,
                MaterialTheme.shapes.medium
            )
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                type.label,
                style = MaterialTheme.typography.titleMedium,
                color = OmegaColors.Ink
            )
            Text(
                type.role,
                style = MaterialTheme.typography.bodyMedium,
                color = OmegaColors.InkSecondary
            )
        }
        RadioButton(
            selected = checked,
            onClick = onCheck,
            colors = RadioButtonDefaults.colors(selectedColor = OmegaColors.Primary)
        )
    }
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun RootCallForm(
    state: CardActivationViewModel.UiState,
    viewModel: CardActivationViewModel
) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        OmegaTextField(
            value = state.rootUsername,
            onValueChange = viewModel::onRootUsername,
            label = "Логин",
            singleLine = true
        )
        OmegaTextField(
            value = state.rootPassword,
            onValueChange = viewModel::onRootPassword,
            label = "Пароль",
            singleLine = true,
            visualTransformation = PasswordVisualTransformation()
        )
        state.validatedError?.let {
            ru.asop.terminal.ui.components.StatusBanner(
                text = it,
                kind = ru.asop.terminal.ui.components.BannerKind.Error
            )
        }
        OmegaButton(
            text = "Войти и продолжить",
            onClick = viewModel::rootLogin,
            enabled = !state.busy,
            loading = state.busy
        )
        state.message.takeIf { it.isNotBlank() }?.let {
            Text(it, color = OmegaColors.InkSecondary, style = MaterialTheme.typography.bodyMedium)
        }
        Spacer(Modifier.height(8.dp))
        ru.asop.terminal.ui.components.OmegaCard {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                PhoneNfcIcon(size = 160)
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "Приложите карту авторизации",
                    style = MaterialTheme.typography.titleMedium,
                    color = OmegaColors.Ink,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Администратор или диспетчер",
                    style = MaterialTheme.typography.bodyMedium,
                    color = OmegaColors.InkSecondary,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@Composable
private fun NfcListeningCard(
    state: CardActivationViewModel.UiState,
    viewModel: CardActivationViewModel
) {
    if (state.step == CardActivationViewModel.Step.NetworkCheck) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            CircularProgressIndicator(color = OmegaColors.Primary)
            Spacer(Modifier.height(16.dp))
            Text("Проверка сети…", style = MaterialTheme.typography.bodyLarge, color = OmegaColors.InkSecondary)
        }
    } else {
        val prompt = when (state.step) {
            CardActivationViewModel.Step.AuthForm -> "Приложите карту авторизации"
            else -> "Теперь приложите целевую карту"
        }
        val isRootFlow = state.cardType == AsopCardType.SUPER_ADMIN
        TapCardPrompt(
            title = prompt,
            subtitle = state.message.takeIf { it.isNotBlank() && it != prompt },
            icon = {
                if (isRootFlow) PhoneNfcIcon(size = 160)
                else PhoneNfcIcon(size = 140)
            }
        )
    }
}

@Composable
private fun ReferenceForm(
    state: CardActivationViewModel.UiState,
    viewModel: CardActivationViewModel
) {
    val needsCarrierRole = state.cardType?.needsCarrier == true
    var regionSheetOpen by remember { mutableStateOf(false) }
    var organizerSheetOpen by remember { mutableStateOf(false) }
    var distributorSheetOpen by remember { mutableStateOf(false) }
    var auditSheetOpen by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text = "Карта UID ${state.targetCardUid ?: "?"}" +
                (if (state.targetCardMode == "existing") " (обновление)" else " (новая)"),
            style = MaterialTheme.typography.bodyLarge,
            color = OmegaColors.InkSecondary
        )

        if (needsCarrierRole) {
            val regionLabel = state.regions.firstOrNull { it.id == state.selectedRegionId }?.label
            val carrierLabel = state.carriers.firstOrNull { it.id == state.selectedCarrierId }?.label
            ru.asop.terminal.ui.components.InfoField("Регион (терминал)", regionLabel ?: "не определён")
            ru.asop.terminal.ui.components.InfoField("Перевозчик (терминал)", carrierLabel ?: "терминал не привязан — зарегистрируйте")
        } else {
            ru.asop.terminal.ui.components.OmegaSelectorField(
                label = "Регион",
                value = state.regions.firstOrNull { it.id == state.selectedRegionId }?.label ?: "",
                placeholder = "Выберите регион",
                onClick = { regionSheetOpen = true }
            )
            ru.asop.terminal.ui.components.SearchableBottomSheet(
                title = "Регион",
                options = state.regions.map { ru.asop.terminal.ui.components.SheetOption(id = it.id, label = it.label) },
                selectedId = state.selectedRegionId,
                show = regionSheetOpen,
                onDismiss = { regionSheetOpen = false },
                onSelect = { viewModel.selectRegion(it.id) }
            )

            if (state.cardType?.needsOrganizer == true) {
                val organizers = viewModel.filteredOrganizers()
                ru.asop.terminal.ui.components.OmegaSelectorField(
                    label = "Организатор",
                    value = organizers.firstOrNull { it.id == state.selectedOrganizerId }?.label ?: "",
                    placeholder = "Выберите организатора",
                    onClick = { if (organizers.isNotEmpty()) organizerSheetOpen = true }
                )
                ru.asop.terminal.ui.components.SearchableBottomSheet(
                    title = "Организатор",
                    options = organizers.map { ru.asop.terminal.ui.components.SheetOption(id = it.id, label = it.label) },
                    selectedId = state.selectedOrganizerId,
                    show = organizerSheetOpen,
                    onDismiss = { organizerSheetOpen = false },
                    onSelect = { viewModel.selectOrganizer(it.id) }
                )
            }
            if (state.cardType?.needsDistributor == true) {
                val distributors = viewModel.filteredDistributors()
                ru.asop.terminal.ui.components.OmegaSelectorField(
                    label = "Дистрибьютор",
                    value = distributors.firstOrNull { it.id == state.selectedDistributorId }?.label ?: "",
                    placeholder = "Выберите дистрибьютора",
                    onClick = { if (distributors.isNotEmpty()) distributorSheetOpen = true }
                )
                ru.asop.terminal.ui.components.SearchableBottomSheet(
                    title = "Дистрибьютор",
                    options = distributors.map { ru.asop.terminal.ui.components.SheetOption(id = it.id, label = it.label) },
                    selectedId = state.selectedDistributorId,
                    show = distributorSheetOpen,
                    onDismiss = { distributorSheetOpen = false },
                    onSelect = { viewModel.selectDistributor(it.id) }
                )
            }
            if (state.cardType?.needsAuditService == true) {
                val audits = viewModel.filteredAuditServices()
                ru.asop.terminal.ui.components.OmegaSelectorField(
                    label = "КРС",
                    value = audits.firstOrNull { it.id == state.selectedAuditServiceId }?.label ?: "",
                    placeholder = "Выберите КРС",
                    onClick = { if (audits.isNotEmpty()) auditSheetOpen = true }
                )
                ru.asop.terminal.ui.components.SearchableBottomSheet(
                    title = "КРС",
                    options = audits.map { ru.asop.terminal.ui.components.SheetOption(id = it.id, label = it.label) },
                    selectedId = state.selectedAuditServiceId,
                    show = auditSheetOpen,
                    onDismiss = { auditSheetOpen = false },
                    onSelect = { viewModel.selectAuditService(it.id) }
                )
            }
        }

        if (state.cardType?.needsUser == true || state.cardType == AsopCardType.SUPER_ADMIN) {
            UserSearchField(state, viewModel)
        }

        state.message.takeIf { it.isNotBlank() }?.let {
            Text(it, color = OmegaColors.InkSecondary, style = MaterialTheme.typography.bodyMedium)
        }

        val isAnonymousPassenger = state.cardType == AsopCardType.PASSENGER_ANONYMOUS
        val requiresUserId = !isAnonymousPassenger
        val userSelected = !state.selectedUserId.isNullOrBlank()
        val canActivate = !state.busy && (isAnonymousPassenger || userSelected)

        Spacer(Modifier.height(8.dp))
        OmegaButton(
            text = if (state.targetCardMode == "existing") "Перезаписать карту" else "Активировать карту",
            onClick = viewModel::runActivation,
            enabled = canActivate,
            loading = state.busy
        )
        if (requiresUserId && !userSelected) {
            ru.asop.terminal.ui.components.StatusBanner(
                text = "Выберите сотрудника — обязательное поле для роли ${state.cardType?.role ?: "?"}",
                kind = ru.asop.terminal.ui.components.BannerKind.Warning
            )
        }
    }
}

@Composable
private fun UserSearchField(
    state: CardActivationViewModel.UiState,
    viewModel: CardActivationViewModel
) {
    val focusManager = LocalFocusManager.current
    val allUsers = viewModel.filteredUsers()
    val selected = allUsers.firstOrNull { it.id == state.selectedUserId }

    Column {
        if (selected != null) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AssistChip(
                    onClick = {},
                    label = { Text(selected.label, color = OmegaColors.Ink) },
                    leadingIcon = { Icon(Icons.Default.Check, contentDescription = null, tint = OmegaColors.Primary) },
                    modifier = Modifier.weight(1f, fill = false),
                    colors = AssistChipDefaults.assistChipColors(containerColor = OmegaColors.BlueSoft)
                )
                IconButton(onClick = { viewModel.selectUser("") }) {
                    Icon(Icons.Default.Close, contentDescription = "Сбросить выбор", tint = OmegaColors.InkMuted)
                }
            }
        }
        OmegaTextField(
            value = state.userQuery,
            onValueChange = viewModel::onUserQueryChanged,
            label = "Поиск пользователя по ФИО",
            singleLine = true
        )
        val filtered = allUsers.filter {
            state.userQuery.isBlank() || it.label.contains(state.userQuery, ignoreCase = true)
        }.take(15)
        if (filtered.isNotEmpty()) {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                items(filtered.size) { i ->
                    val user = filtered[i]
                    val isSelected = user.id == state.selectedUserId
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                viewModel.selectUser(user.id)
                                focusManager.clearFocus()
                            },
                        shape = MaterialTheme.shapes.medium,
                        colors = if (isSelected) CardDefaults.cardColors(containerColor = OmegaColors.BlueSoft)
                        else CardDefaults.cardColors(containerColor = OmegaColors.Surface)
                    ) {
                        ListItem(
                            headlineContent = { Text(user.label, color = OmegaColors.Ink) },
                            trailingContent = {
                                RadioButton(
                                    selected = isSelected,
                                    onClick = { viewModel.selectUser(user.id) },
                                    colors = RadioButtonDefaults.colors(selectedColor = OmegaColors.Primary)
                                )
                            },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent)
                        )
                    }
                }
            }
        } else {
            val needsCarrier = state.cardType?.needsCarrier == true
            val carrierMissing = needsCarrier && state.selectedCarrierId.isNullOrBlank()
            val msg = if (carrierMissing) {
                "Терминал не привязан к перевозчику — зарегистрируйте терминал"
            } else if (needsCarrier) {
                "Нет пользователей, привязанных к перевозчику в панели администрирования"
            } else if (state.selectedCarrierId != null && state.selectedCarrierId.isNotBlank()) {
                "Нет пользователей, привязанных к этому перевозчику"
            } else {
                "Нет пользователей по запросу «${state.userQuery}»"
            }
            Text(
                msg,
                style = MaterialTheme.typography.bodyMedium,
                color = OmegaColors.Error,
                modifier = Modifier.padding(top = 8.dp)
            )
        }
    }
}

@Composable
private fun BusyCard(state: CardActivationViewModel.UiState) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        CircularProgressIndicator(color = OmegaColors.Primary, modifier = Modifier.size(48.dp))
        Spacer(Modifier.height(16.dp))
        Text(state.message, style = MaterialTheme.typography.bodyLarge, color = OmegaColors.InkSecondary)
    }
}

@Composable
private fun DoneCard(state: CardActivationViewModel.UiState, viewModel: CardActivationViewModel) {
    ru.asop.terminal.ui.components.OmegaCard {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                if (state.finalOk) "Готово" else "Проблема",
                style = MaterialTheme.typography.headlineSmall,
                color = if (state.finalOk) OmegaColors.Success else OmegaColors.Error
            )
            Spacer(Modifier.height(8.dp))
            Text(
                state.finalResult ?: "",
                style = MaterialTheme.typography.bodyLarge,
                color = OmegaColors.InkSecondary,
                textAlign = TextAlign.Center
            )
            if (state.serverRegistered && !state.cardWritten) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "Карта зарегистрирована на сервере, но не прошита. Приложите карту повторно.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = OmegaColors.Warning
                )
            }
            Spacer(Modifier.height(16.dp))
            OmegaButton(text = "Активировать другую карту", onClick = viewModel::reset)
        }
    }
}

@Composable
private fun ErrorCard(state: CardActivationViewModel.UiState, viewModel: CardActivationViewModel) {
    ru.asop.terminal.ui.components.OmegaCard {
        Column(modifier = Modifier.fillMaxWidth()) {
            val cause: String = state.finalResult?.takeIf { it.isNotBlank() }
                ?: state.receiptEntries.lastOrNull()?.text?.takeIf { it.startsWith("Ошибка") }
                ?: state.message.takeIf { it.isNotBlank() }
                ?: "Неизвестная ошибка"
            ru.asop.terminal.ui.components.StatusBanner(
                text = cause,
                kind = ru.asop.terminal.ui.components.BannerKind.Error
            )
            Spacer(Modifier.height(12.dp))
            var showDetails by remember { mutableStateOf(false) }
            Text(
                text = if (showDetails) "Скрыть подробности" else "Подробности для поддержки",
                style = MaterialTheme.typography.bodyLarge,
                color = OmegaColors.Primary,
                modifier = Modifier.clickable { showDetails = !showDetails }
            )
            if (showDetails) {
                Spacer(Modifier.height(8.dp))
                state.receiptEntries.takeLast(5).forEach { entry ->
                    Text(
                        "• ${entry.text}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = OmegaColors.InkMuted
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            OmegaButton(text = "Выбрать другую карту", onClick = viewModel::reset)
        }
    }
}

@Composable
private fun SuccessCard(
    state: CardActivationViewModel.UiState,
    viewModel: CardActivationViewModel,
    onNavigateHome: () -> Unit = {}
) {
    val regionLabel = state.regions.firstOrNull { it.id == state.selectedRegionId }?.label
    val ownerName = viewModel.filteredUsers().firstOrNull { it.id == state.selectedUserId }?.label

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        SuccessIcon(size = 120)
        Spacer(Modifier.height(20.dp))
        Text(
            "Карта активирована",
            style = MaterialTheme.typography.headlineMedium,
            color = OmegaColors.Ink
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = if (ownerName != null)
                "$ownerName теперь может входить в терминал по карте"
            else
                "Теперь может входить в терминал по карте",
            style = MaterialTheme.typography.bodyLarge,
            color = OmegaColors.InkSecondary,
            textAlign = TextAlign.Center
        )

        Spacer(Modifier.height(24.dp))
        ru.asop.terminal.ui.components.OmegaCard {
            Column {
                state.cardType?.let { type ->
                    ru.asop.terminal.ui.components.InfoField("Роль", type.label)
                }
                state.targetCardUid?.let { uid ->
                    ru.asop.terminal.ui.components.InfoField("UID карты", uid)
                }
                regionLabel?.let { region ->
                    ru.asop.terminal.ui.components.InfoField("Регион", region)
                }
            }
        }

        if (state.receiptEntries.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            ReceiptCard(state.receiptEntries)
        }

        Spacer(Modifier.height(24.dp))
        OmegaButton(text = "Активировать ещё одну карту", onClick = viewModel::reset)
        Spacer(Modifier.height(10.dp))
        OmegaOutlinedButton(text = "На главную", onClick = onNavigateHome)
    }
}

@Composable
private fun ReceiptCard(entries: List<CardActivationViewModel.ReceiptEntry>) {
    var expanded by remember { mutableStateOf(false) }
    ru.asop.terminal.ui.components.OmegaCard {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = null,
                        tint = OmegaColors.Success,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(
                            "Журнал операций",
                            style = MaterialTheme.typography.titleMedium,
                            color = OmegaColors.Ink
                        )
                        Text(
                            text = "${entries.size} событий · ${entries.first().time}–${entries.last().time}",
                            style = MaterialTheme.typography.bodySmall,
                            color = OmegaColors.InkMuted
                        )
                    }
                }
                Text(
                    text = if (expanded) "▲" else "▶",
                    style = MaterialTheme.typography.bodyMedium,
                    color = OmegaColors.InkMuted
                )
            }
            if (expanded) {
                Spacer(Modifier.height(10.dp))
                entries.forEach { entry ->
                    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                        Text(
                            entry.time,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                            color = OmegaColors.InkMuted
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            entry.text,
                            style = MaterialTheme.typography.bodyMedium,
                            color = OmegaColors.Ink
                        )
                    }
                }
            }
        }
    }
}

/** Ищем Activity для enableReaderMode (нет коллизии с CardReadScreen.findActivity). */
internal fun Context.findHostActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findHostActivity()
    else -> null
}