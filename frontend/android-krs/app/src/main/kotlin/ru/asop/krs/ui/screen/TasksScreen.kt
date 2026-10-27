package ru.asop.krs.ui.screen

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ru.asop.krs.data.AuditTask
import ru.asop.krs.ui.KrsViewModel
import ru.asop.krs.ui.theme.OmegaColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TasksScreen(viewModel: KrsViewModel, onBack: () -> Unit) {
    LaunchedEffect(Unit) {
        viewModel.loadTasks()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Задания КРС") },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = OmegaColors.Surface)
            )
        },
        containerColor = OmegaColors.Background
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp)
        ) {
            LazyColumn(modifier = Modifier.weight(1f)) {
                items(viewModel.tasks) { task ->
                    TaskItem(
                        task = task,
                        isSelected = viewModel.selectedTask?.id == task.id,
                        onSelect = { viewModel.selectTask(task) }
                    )
                }
            }

            OutlinedButton(
                onClick = onBack,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Назад")
            }
        }
    }
}

@Composable
private fun TaskItem(task: AuditTask, isSelected: Boolean, onSelect: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) OmegaColors.BlueSoft1 else OmegaColors.Surface
        ),
        onClick = onSelect
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "Задание ${task.taskNumber}",
                style = MaterialTheme.typography.titleMedium,
                color = OmegaColors.Ink
            )
            Text(
                text = "Статус: ${task.status}",
                style = MaterialTheme.typography.bodyMedium,
                color = OmegaColors.InkSecondary
            )
            Text(
                text = task.description ?: "",
                style = MaterialTheme.typography.bodySmall,
                color = OmegaColors.InkSecondary
            )
        }
    }
}
