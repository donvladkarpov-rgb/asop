package ru.asop.terminal.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ru.asop.terminal.ui.theme.OmegaColors

data class SheetOption(
    val id: String,
    val label: String,
    val hint: String? = null
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchableBottomSheet(
    title: String,
    options: List<SheetOption>,
    selectedId: String?,
    show: Boolean,
    onDismiss: () -> Unit,
    onSelect: (SheetOption) -> Unit,
    modifier: Modifier = Modifier
) {
    if (!show) return
    var query by remember { mutableStateOf("") }
    val filtered = options.filter {
        query.isBlank() ||
            it.label.contains(query, ignoreCase = true) ||
            (it.hint?.contains(query, ignoreCase = true) == true)
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = OmegaColors.Surface,
        shape = MaterialTheme.shapes.large,
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                color = OmegaColors.Ink,
                modifier = Modifier.padding(top = 4.dp, bottom = 12.dp)
            )
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Поиск", color = OmegaColors.InkMuted) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = OmegaColors.InkMuted) },
                singleLine = true,
                shape = MaterialTheme.shapes.medium,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = OmegaColors.Primary,
                    unfocusedBorderColor = OmegaColors.InkMuted.copy(alpha = 0.25f)
                ),
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
            )
            LazyColumn(modifier = Modifier.heightIn(max = 440.dp)) {
                items(filtered, key = { it.id }) { opt ->
                    val selected = opt.id == selectedId
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelect(opt); onDismiss() }
                                .padding(vertical = 16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = opt.label,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = if (selected) OmegaColors.Primary else OmegaColors.Ink
                                )
                                if (opt.hint != null) {
                                    Text(
                                        text = opt.hint,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = OmegaColors.InkMuted
                                    )
                                }
                            }
                            if (selected) {
                                Text(
                                    text = "✓",
                                    color = OmegaColors.Primary,
                                    style = MaterialTheme.typography.titleMedium
                                )
                            }
                        }
                        HorizontalDivider(color = OmegaColors.Background)
                    }
                }
                if (filtered.isEmpty()) {
                    item {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                "Ничего не найдено",
                                style = MaterialTheme.typography.bodyLarge,
                                color = OmegaColors.InkMuted
                            )
                        }
                    }
                }
            }
        }
    }
}
