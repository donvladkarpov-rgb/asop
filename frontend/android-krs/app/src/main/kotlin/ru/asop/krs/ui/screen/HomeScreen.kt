package ru.asop.krs.ui.screen

import android.app.Activity
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import ru.asop.krs.R
import ru.asop.krs.MainActivity
import ru.asop.krs.data.AuditTask
import ru.asop.krs.ui.KrsViewModel
import ru.asop.krs.ui.theme.OmegaColors

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    viewModel: KrsViewModel,
    activity: Activity,
    onCheckClick: () -> Unit,
    onTasksClick: () -> Unit,
    onLogout: () -> Unit
) {
    val message by remember { derivedStateOf { viewModel.message } }
    val trip by remember { derivedStateOf { viewModel.currentTrip } }
    val identity by remember { derivedStateOf { viewModel.controllerIdentity } }
    val selectedTask by remember { derivedStateOf { viewModel.selectedTask } }

    LaunchedEffect(Unit) {
        viewModel.loadTasks()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("ASOP КРС") },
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
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (viewModel.state is KrsViewModel.ScreenState.Handover) {
                HandoverInProgress(viewModel.state as KrsViewModel.ScreenState.Handover)
            } else {
                Image(
                    painter = painterResource(id = R.drawable.il_scan),
                    contentDescription = null,
                    modifier = Modifier.size(160.dp)
                )

                Spacer(modifier = Modifier.height(24.dp))

                if (trip != null) {
                    Text(
                        text = "Рейс ${trip!!.trip.routeName}",
                        style = MaterialTheme.typography.titleLarge,
                        color = OmegaColors.Ink
                    )
                    Text(
                        text = "${trip!!.payments.size} оплат получено",
                        style = MaterialTheme.typography.bodyLarge,
                        color = OmegaColors.InkSecondary
                    )
                } else {
                    Text(
                        text = "Нет данных рейса",
                        style = MaterialTheme.typography.titleLarge,
                        color = OmegaColors.Ink
                    )
                    Text(
                        text = "Приложите устройство к терминалу для получения данных",
                        style = MaterialTheme.typography.bodyLarge,
                        color = OmegaColors.InkSecondary,
                        textAlign = TextAlign.Center
                    )
                }

                Spacer(modifier = Modifier.height(24.dp))

                // Identity status
                if (identity != null) {
                    Text(
                        text = "Контролёр: ${identity!!.userId.take(8)}…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = OmegaColors.Success
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Task selector
                TaskSelector(
                    tasks = viewModel.tasks,
                    selected = selectedTask,
                    onSelect = { viewModel.selectTask(it) }
                )

                Spacer(modifier = Modifier.height(16.dp))

                Button(
                    onClick = {
                        if (activity is MainActivity) {
                            activity.requestBluetoothPermission { granted ->
                                if (granted) viewModel.startHandover(activity)
                                else viewModel.showMessage("Нет разрешения на Bluetooth")
                            }
                        } else {
                            viewModel.startHandover(activity)
                        }
                    },
                    enabled = identity != null && selectedTask != null,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = OmegaColors.Primary)
                ) {
                    Text("Получить данные с терминала")
                }

                Spacer(modifier = Modifier.height(12.dp))

                Button(
                    onClick = onCheckClick,
                    enabled = trip != null && selectedTask != null,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = OmegaColors.Success)
                ) {
                    Text("Проверить пассажира")
                }

                Spacer(modifier = Modifier.height(12.dp))

                OutlinedButton(
                    onClick = onTasksClick,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Задания")
                }

                Spacer(modifier = Modifier.height(12.dp))

                OutlinedButton(
                    onClick = { viewModel.syncChecks() },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Синхронизировать проверки")
                }

                Spacer(modifier = Modifier.height(12.dp))

                TextButton(
                    onClick = onLogout,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Выйти (сменить карту)", color = OmegaColors.Error)
                }

                if (message.isNotBlank()) {
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (message.startsWith("Ошибка")) OmegaColors.Error else OmegaColors.Success,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TaskSelector(
    tasks: List<AuditTask>,
    selected: AuditTask?,
    onSelect: (AuditTask) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = !expanded }
    ) {
        OutlinedTextField(
            value = selected?.let { "${it.taskNumber} (${it.status})" } ?: "Выберите задание",
            onValueChange = {},
            readOnly = true,
            label = { Text("Задание КРС") },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor()
        )
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            tasks.forEach { task ->
                DropdownMenuItem(
                    text = { Text("${task.taskNumber} — ${task.description ?: "без описания"}") },
                    onClick = {
                        onSelect(task)
                        expanded = false
                    }
                )
            }
        }
    }
}

@Composable
private fun HandoverInProgress(state: KrsViewModel.ScreenState.Handover) {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        CircularProgressIndicator(color = OmegaColors.Primary)
        Spacer(modifier = Modifier.height(24.dp))
        Text(
            text = state.status,
            style = MaterialTheme.typography.headlineSmall,
            color = OmegaColors.Ink,
            textAlign = TextAlign.Center
        )
    }
}
