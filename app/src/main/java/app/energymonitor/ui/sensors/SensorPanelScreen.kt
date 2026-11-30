package app.energymonitor.ui.sensors

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.energymonitor.domain.SensorType
import app.energymonitor.ui.nav.ScreenHeader
import app.energymonitor.ui.reading.MultiChipRow
import app.energymonitor.ui.reading.StatCard
import app.energymonitor.viewmodel.SensorPanelViewModel

private const val LOG_ROWS_SHOWN = 40

@Composable
fun SensorPanelScreen(
    viewModel: SensorPanelViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.state.collectAsState()
    var editing by remember { mutableStateOf<SensorType?>(null) }

    LazyColumn(
        modifier = modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item { ScreenHeader(title = "Панель сенсорів", onBack = onBack) }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatCard("Сенсорів увімкнено", state.selectedCount.toString(), Modifier.weight(1f))
                StatCard("Порушень порогів", state.violationCount.toString(), Modifier.weight(1f))
            }
        }

        item {
            Text("Сенсори", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            MultiChipRow(
                options = SensorType.values().toList(),
                selected = state.selected,
                label = { if (it in state.unavailable) "${it.title} (немає)" else it.title },
                onToggle = viewModel::toggleSensor
            )
        }

        item { SensorFiltersPanel(state = state, viewModel = viewModel) }

        if (state.cards.isEmpty()) {
            item {
                Text(
                    text = if (state.selectedCount == 0) "Увімкніть хоча б один сенсор." else "За вибраними умовами сенсорів немає.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        items(state.cards, key = { it.type.name }) { card ->
            SensorCardView(card = card, onEditThresholds = { editing = card.type })
        }

        item {
            Text("Журнал показань", style = MaterialTheme.typography.titleMedium)
            Text(
                "Показано ${minOf(state.log.size, LOG_ROWS_SHOWN)} із ${state.log.size}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            SensorLogHeader()
        }
        items(state.log.take(LOG_ROWS_SHOWN)) { row -> SensorLogRowView(row) }
        item { Spacer(modifier = Modifier.height(16.dp)) }
    }

    editing?.let { type ->
        val card = state.cards.firstOrNull { it.type == type }
        ThresholdDialog(
            type = type,
            rule = card?.rule ?: type.defaultRule,
            onSave = { min, max -> viewModel.saveRule(type, min, max) },
            onReset = { viewModel.resetRule(type) },
            onDismiss = { editing = null }
        )
    }
}
