package app.energymonitor.ui.sensors

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.energymonitor.domain.SensorKind
import app.energymonitor.domain.SensorSort
import app.energymonitor.ui.reading.ChipRow
import app.energymonitor.ui.reading.MultiChipRow
import app.energymonitor.ui.reading.SelectableChip
import app.energymonitor.viewmodel.SensorPanelUiState
import app.energymonitor.viewmodel.SensorPanelViewModel

@Composable
fun SensorFiltersPanel(
    state: SensorPanelUiState,
    viewModel: SensorPanelViewModel,
    modifier: Modifier = Modifier
) {
    val query = state.query
    var minText by rememberSaveable { mutableStateOf("") }
    var maxText by rememberSaveable { mutableStateOf("") }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Вид величини", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        MultiChipRow(
            options = SensorKind.values().toList(),
            selected = query.kinds,
            label = { it.title },
            onToggle = viewModel::toggleKind
        )

        if (query.rangeApplicable) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = minText,
                    onValueChange = { minText = it; viewModel.setRange(it, maxText) },
                    label = { Text("Від") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = maxText,
                    onValueChange = { maxText = it; viewModel.setRange(minText, it) },
                    label = { Text("До") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f)
                )
            }
        } else {
            Text(
                "Діапазон значень доступний, коли вибрано один вид величини",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SelectableChip(
                text = "Лише порушення",
                selected = query.onlyViolations,
                onClick = { viewModel.setOnlyViolations(!query.onlyViolations) }
            )
        }

        Text("Сортування", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        ChipRow(
            options = SensorSort.values().toList(),
            selected = query.sort,
            label = { it.title },
            onSelect = viewModel::setSort
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            TextButton(onClick = viewModel::toggleDirection) {
                Text(if (query.descending) "За спаданням ↓" else "За зростанням ↑")
            }
            if (query.activeFilterCount > 0) {
                TextButton(onClick = {
                    minText = ""
                    maxText = ""
                    viewModel.resetFilters()
                }) { Text("Скинути (${query.activeFilterCount})") }
            }
        }
    }
}
