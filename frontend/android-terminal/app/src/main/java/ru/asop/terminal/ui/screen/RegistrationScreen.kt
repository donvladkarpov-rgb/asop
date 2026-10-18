package ru.asop.terminal.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import ru.asop.terminal.ui.components.BannerKind
import ru.asop.terminal.ui.components.InfoField
import ru.asop.terminal.ui.components.OmegaButton
import ru.asop.terminal.ui.components.OmegaOutlinedButton
import ru.asop.terminal.ui.components.OmegaSelectorField
import ru.asop.terminal.ui.components.OmegaTextField
import ru.asop.terminal.ui.components.OmegaTopAppBar
import ru.asop.terminal.ui.components.SearchableBottomSheet
import ru.asop.terminal.ui.components.SheetOption
import ru.asop.terminal.ui.components.StatusBanner
import ru.asop.terminal.ui.components.StepHeader
import ru.asop.terminal.ui.theme.OmegaColors
import java.util.TimeZone

private val COMMON_TIMEZONES = listOf(
    "Europe/Kaliningrad", "Europe/Moscow", "Europe/Simferopol", "Europe/Kirov",
    "Europe/Volgograd", "Europe/Astrakhan", "Europe/Samara", "Europe/Saratov",
    "Europe/Ulyanovsk", "Asia/Yekaterinburg", "Asia/Omsk", "Asia/Barnaul",
    "Asia/Novosibirsk", "Asia/Tomsk", "Asia/Krasnoyarsk", "Asia/Novokuznetsk",
    "Asia/Irkutsk", "Asia/Ulan-Ude", "Asia/Chita", "Asia/Yakutsk", "Asia/Vladivostok",
    "Asia/Khabarovsk", "Asia/Sakhalin", "Asia/Magadan", "Asia/Srednekolymsk",
    "Asia/Kamchatka", "Asia/Anadyr", "Etc/UTC", "Europe/London", "Europe/Berlin",
    "Europe/Paris", "Europe/Helsinki", "Asia/Almaty", "Asia/Tashkent", "Asia/Baku",
    "Asia/Yerevan", "Asia/Tbilisi", "Asia/Dubai", "Asia/Shanghai", "America/New_York"
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RegistrationScreen(
    onRegistered: () -> Unit,
    viewModel: TerminalViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsState()
    val regions by viewModel.regions.collectAsState()
    val carriers by viewModel.carriers.collectAsState()

    val freshRegistration = viewModel.terminalId.collectAsState().value == null
    var confirmWipe by remember { mutableStateOf(false) }

    var model by remember { mutableStateOf("") }
    var number by remember { mutableStateOf("") }
    var selectedRegionId by remember { mutableStateOf<String?>(null) }
    var selectedCarrierId by remember { mutableStateOf<String?>(null) }
    var regionSheetOpen by remember { mutableStateOf(false) }
    var carrierSheetOpen by remember { mutableStateOf(false) }
    var timezoneExpanded by remember { mutableStateOf(false) }
    var selectedTimezone by remember { mutableStateOf(TimeZone.getDefault().id) }

    val submitRegistration = {
        viewModel.registerTerminal(
            regionId = selectedRegionId,
            carrierId = selectedCarrierId,
            timezone = selectedTimezone,
            model = model.ifBlank { null },
            number = number.ifBlank { null },
            wipeLocalState = true
        )
    }

    if (confirmWipe) {
        AlertDialog(
            onDismissRequest = { confirmWipe = false },
            title = { Text("Сбросить локальные данные?") },
            text = {
                Text(
                    "Повторная регистрация полностью очистит базу терминала: справочники, " +
                        "неотправленные события, смены и ключи АСОП. Все фоновые загрузки будут " +
                        "остановлены, справочники терминал загрузит заново."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmWipe = false
                    submitRegistration()
                }) { Text("Сбросить и зарегистрировать") }
            },
            dismissButton = {
                TextButton(onClick = { confirmWipe = false }) { Text("Отмена") }
            }
        )
    }

    LaunchedEffect(Unit) {
        viewModel.loadReferenceData()
    }

    LaunchedEffect(selectedRegionId) {
        if (selectedRegionId != null) {
            selectedCarrierId = null
            viewModel.loadCarriersForRegion(selectedRegionId!!)
        }
    }

    LaunchedEffect(state) {
        if (state is TerminalViewModel.UiState.Registered) {
            onRegistered()
        }
    }

    Scaffold(
        topBar = { OmegaTopAppBar(title = "Регистрация") },
        containerColor = OmegaColors.Background
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(OmegaColors.Background)
                .padding(padding)
                .padding(horizontal = 20.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            StepHeader(
                step = 2,
                of = 3,
                title = "Регистрация терминала",
                subtitle = "Данные терминала выдаёт перевозчик",
                modifier = Modifier.padding(top = 8.dp)
            )

            InfoField(
                label = "Серийный номер",
                value = viewModel.androidId,
                hint = "определяется автоматически"
            )

            OmegaSelectorField(
                label = "Регион",
                value = regions.find { it.id == selectedRegionId }?.municipalDivision ?: "",
                placeholder = "Выберите регион",
                onClick = { regionSheetOpen = true }
            )

            SearchableBottomSheet(
                title = "Регион",
                options = regions.map { SheetOption(id = it.id, label = it.municipalDivision) },
                selectedId = selectedRegionId,
                show = regionSheetOpen,
                onDismiss = { regionSheetOpen = false },
                onSelect = { opt ->
                    selectedRegionId = opt.id
                    regionSheetOpen = false
                }
            )

            OmegaSelectorField(
                label = "Перевозчик",
                value = carriers.find { it.id == selectedCarrierId }?.carrierName ?: "",
                placeholder = "Выберите перевозчика",
                onClick = { if (selectedRegionId != null) carrierSheetOpen = true },
                enabled = selectedRegionId != null
            )

            SearchableBottomSheet(
                title = "Перевозчик",
                options = carriers.map { SheetOption(id = it.id, label = it.carrierName) },
                selectedId = selectedCarrierId,
                show = carrierSheetOpen,
                onDismiss = { carrierSheetOpen = false },
                onSelect = { opt ->
                    selectedCarrierId = opt.id
                    carrierSheetOpen = false
                }
            )

            ExposedDropdownMenuBox(
                expanded = timezoneExpanded,
                onExpandedChange = { timezoneExpanded = it }
            ) {
                OutlinedTextField(
                    value = selectedTimezone,
                    onValueChange = {},
                    readOnly = true,
                    label = { Text("Часовой пояс", color = OmegaColors.InkSecondary) },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = timezoneExpanded) },
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth().menuAnchor(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = OmegaColors.Primary,
                        unfocusedBorderColor = OmegaColors.InkMuted.copy(alpha = 0.25f),
                        focusedLabelColor = OmegaColors.Primary,
                        unfocusedLabelColor = OmegaColors.InkSecondary
                    )
                )
                ExposedDropdownMenu(
                    expanded = timezoneExpanded,
                    onDismissRequest = { timezoneExpanded = false }
                ) {
                    COMMON_TIMEZONES.forEach { tz ->
                        DropdownMenuItem(
                            text = { Text(tz) },
                            onClick = {
                                selectedTimezone = tz
                                timezoneExpanded = false
                            }
                        )
                    }
                }
            }

            OmegaTextField(
                value = model,
                onValueChange = { model = it },
                label = "Модель",
                singleLine = true
            )

            OmegaTextField(
                value = number,
                onValueChange = { number = it },
                label = "Инвентарный номер",
                placeholder = "Номер с наклейки на корпусе",
                singleLine = true
            )

            val allFilled = number.isNotBlank() && selectedRegionId != null && selectedCarrierId != null

            if (allFilled) {
                StatusBanner(
                    text = "Все данные заполнены. Можно регистрировать",
                    kind = BannerKind.Success
                )
            }

            Spacer(Modifier.height(8.dp))

            OmegaButton(
                text = "Зарегистрировать",
                onClick = {
                    if (freshRegistration) submitRegistration() else confirmWipe = true
                },
                enabled = allFilled && state !is TerminalViewModel.UiState.Registering,
                loading = state is TerminalViewModel.UiState.Registering
            )

            if (state is TerminalViewModel.UiState.Error) {
                Spacer(Modifier.height(8.dp))
                StatusBanner(
                    text = (state as TerminalViewModel.UiState.Error).message,
                    kind = BannerKind.Error
                )
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}
