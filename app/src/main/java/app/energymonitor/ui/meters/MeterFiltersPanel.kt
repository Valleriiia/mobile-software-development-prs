package app.energymonitor.ui.meters

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.energymonitor.domain.LoadLevel
import app.energymonitor.domain.MeterSortKey
import app.energymonitor.domain.MeterStatus
import app.energymonitor.domain.MeterType
import app.energymonitor.domain.fmt
import app.energymonitor.ui.reading.ChipRow
import app.energymonitor.ui.reading.MultiChipRow
import app.energymonitor.viewmodel.MetersUiState
import app.energymonitor.viewmodel.MetersViewModel

/**
 * Панель пошуку, багаторівневої фільтрації та сортування. Пошук і лічильник
 * результатів завжди на виду, а решта умов ховається під кнопку, щоб не
 * займати місце на невеликому екрані. Панель стану не зберігає: усе, що вона
 * показує, береться з MetersUiState, а зміни йдуть у ViewModel.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MeterFiltersPanel(
    state: MetersUiState,
    viewModel: MetersViewModel,
    modifier: Modifier = Modifier
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val query = state.query

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        var searchText by rememberSaveable { mutableStateOf(state.searchInput) }

        OutlinedTextField(
            value = searchText,
            onValueChange = {
                searchText = it
                viewModel.setSearch(it)
            },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text("Пошук: назва, корпус, тип, опис") }
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Знайдено ${state.cards.size} із ${state.totalCount}",
                style = MaterialTheme.typography.bodyMedium
            )
            Row {
                if (query.activeFilterCount > 0) {
                    TextButton(onClick = {
                        searchText = ""
                        viewModel.resetFilters()
                    }) { Text("Скинути (${query.activeFilterCount})") }
                }
                TextButton(onClick = { expanded = !expanded }) {
                    Text(if (expanded) "Сховати ▲" else "Фільтри ▼")
                }
            }
        }

        if (expanded) {
            FilterGroup("Тип") {
                MultiChipRow(
                    options = MeterType.values().toList(),
                    selected = query.types,
                    label = { it.title },
                    onToggle = viewModel::toggleType
                )
            }
            FilterGroup("Рівень навантаження") {
                MultiChipRow(
                    options = LoadLevel.values().toList(),
                    selected = query.levels,
                    label = { it.title },
                    onToggle = viewModel::toggleLevel
                )
            }
            if (state.buildings.size > 1) {
                FilterGroup("Корпус") {
                    MultiChipRow(
                        options = state.buildings,
                        selected = query.buildings,
                        label = { it },
                        onToggle = viewModel::toggleBuilding
                    )
                }
            }
            FilterGroup("Статус") {
                ChipRow(
                    options = MeterStatus.values().toList(),
                    selected = query.status,
                    label = { it.title },
                    onSelect = viewModel::setStatus
                )
            }

            val bound = state.powerBoundKw
            val upper = query.maxPowerKw ?: bound
            FilterGroup("Потужність: ${query.minPowerKw.fmt(1)}–${upper.fmt(1)} кВт") {
                RangeSlider(
                    value = query.minPowerKw.toFloat()..upper.toFloat().coerceAtMost(bound.toFloat()),
                    onValueChange = { range ->
                        viewModel.setPowerRange(range.start.toDouble(), range.endInclusive.toDouble(), bound)
                    },
                    valueRange = 0f..bound.toFloat()
                )
            }

            FilterGroup("Сортування") {
                ChipRow(
                    options = MeterSortKey.values().toList(),
                    selected = query.sortKey,
                    label = { it.title },
                    onSelect = viewModel::setSortKey
                )
            }
            TextButton(onClick = viewModel::toggleSortDirection) {
                Text(if (query.descending) "Порядок: за спаданням ↓" else "Порядок: за зростанням ↑")
            }
        }
    }
}

@Composable
private fun FilterGroup(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        content()
    }
}
