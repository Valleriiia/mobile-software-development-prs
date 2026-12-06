package app.energymonitor.ui.resources

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.energymonitor.domain.RefreshInterval
import app.energymonitor.domain.ResourceBoard
import app.energymonitor.domain.ResourceReading
import app.energymonitor.domain.ThemeMode
import app.energymonitor.domain.fmt
import app.energymonitor.ui.animated.Sparkline
import app.energymonitor.ui.nav.ScreenHeader
import app.energymonitor.ui.reading.ChipRow
import app.energymonitor.viewmodel.ResourceMonitorViewModel
import app.energymonitor.viewmodel.ResourceUiState
import app.energymonitor.viewmodel.StressState

/**
 * Живий стан пристрою: процесор, пам'ять, батарея, мережа й сховище. Усе
 * інтерактивне: інтервал оновлення й пауза, розгортання картки з графіком
 * історії, штучне навантаження процесора, перемикач теми з пам'яттю вибору.
 */
@Composable
fun ResourceMonitorScreen(
    viewModel: ResourceMonitorViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.state.collectAsState()

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ScreenHeader(title = "Ресурси пристрою", onBack = onBack)

        ThemeCard(state.themeMode, viewModel::setTheme)
        Controls(state, viewModel)

        state.error?.let {
            Text("Показники недоступні: $it", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        if (state.board.readings.isEmpty() && state.error == null) {
            Text("Збираємо перші показники…", style = MaterialTheme.typography.bodyMedium)
        }

        state.board.readings.forEach { reading ->
            ResourceCard(
                reading = reading,
                board = state.board,
                expanded = state.expanded == reading.type,
                onClick = { viewModel.toggleExpanded(reading.type) }
            )
        }

        StressCard(state.stress, viewModel::startStress, viewModel::stopStress)
    }
}

@Composable
private fun ThemeCard(selected: ThemeMode, onSelect: (ThemeMode) -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Тема оформлення", style = MaterialTheme.typography.titleSmall)
            ChipRow(
                options = ThemeMode.values().toList(),
                selected = selected,
                label = { it.title },
                onSelect = onSelect
            )
            Text(
                "Вибір зберігається й діє в усьому застосунку після перезапуску",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun Controls(state: ResourceUiState, viewModel: ResourceMonitorViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Оновлення", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            ChipRow(
                options = RefreshInterval.values().toList(),
                selected = state.interval,
                label = { it.title },
                onSelect = viewModel::setInterval,
                modifier = Modifier.weight(1f)
            )
            OutlinedButton(onClick = viewModel::togglePause, modifier = Modifier.testTag("pauseButton")) {
                Text(if (state.paused) "Продовжити" else "Пауза")
            }
        }
        Text(
            text = if (state.paused) "Оновлення призупинено" else "Вимірювань: ${state.board.sampleCount}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** Картка ресурсу: шкала й підпис зверху, а після торкання ще й графік та статистика. */
@Composable
private fun ResourceCard(reading: ResourceReading, board: ResourceBoard, expanded: Boolean, onClick: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize()
            .clickable(onClick = onClick)
            .testTag("resource_${reading.type.name}")
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                ResourceGauge(reading)
                Column(modifier = Modifier.weight(1f)) {
                    Text(reading.type.title, style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = "${reading.level.title} · ${reading.value.fmt(1)} ${reading.type.unit}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = reading.level.color()
                    )
                    Text(
                        text = reading.caption,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (expanded) {
                board.stats(reading.type)?.let { stats ->
                    Text(
                        text = "За останні ${board.history[reading.type].orEmpty().size} вимірювань: " +
                            "мін ${stats.min.fmt(1)}, середнє ${stats.average.fmt(1)}, макс ${stats.max.fmt(1)} ${reading.type.unit}",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Sparkline(
                    values = board.history[reading.type].orEmpty(),
                    color = reading.level.color(),
                    minSpan = if (reading.type.unit == "%") 10.0 else 4.0
                )
            }
        }
    }
}

@Composable
private fun StressCard(stress: StressState, onStart: () -> Unit, onStop: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Тест навантаження", style = MaterialTheme.typography.titleSmall)
            Text(
                "Кілька потоків завантажують процесор на ${ResourceMonitorViewModel.STRESS_SECONDS} с: шкала процесора має піднятися, а після зупинки впасти.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            when (stress) {
                StressState.Idle -> OutlinedButton(onClick = onStart, modifier = Modifier.testTag("stressStart")) {
                    Text("Навантажити процесор")
                }
                is StressState.Running -> Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(onClick = onStop, modifier = Modifier.testTag("stressStop")) { Text("Зупинити") }
                    Text("Залишилось ${stress.secondsLeft} с", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}
