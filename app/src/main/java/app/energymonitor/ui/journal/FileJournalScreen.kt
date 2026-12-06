package app.energymonitor.ui.journal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.energymonitor.domain.FileFormat
import app.energymonitor.domain.asByteSize
import app.energymonitor.domain.fmt
import app.energymonitor.ui.nav.ScreenHeader
import app.energymonitor.ui.reading.ChipRow
import app.energymonitor.ui.reading.StatCard
import app.energymonitor.viewmodel.FileJournalUiState
import app.energymonitor.viewmodel.FileJournalViewModel

private const val PAGE_SIZE = 40

@Composable
fun FileJournalScreen(
    viewModel: FileJournalViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.state.collectAsState()
    var confirmDelete by remember { mutableStateOf(false) }
    // Скільки рядків списку показано; скидається при зміні вибірки, щоб не лишався
    // довгий "хвіст" від попереднього фільтра.
    var shown by remember(state.visible) { mutableStateOf(PAGE_SIZE) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ScreenHeader(title = "Журнал у файлі", onBack = onBack)

        ChipRow(
            options = FileFormat.values().toList(),
            selected = state.format,
            label = { it.title },
            onSelect = viewModel::setFormat
        )
        Text(
            text = fileDescription(state),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag("fileInfo")
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = viewModel::reload) { Text("Оновити") }
            OutlinedButton(
                onClick = viewModel::loadDemo,
                enabled = state.total == 0 && state.issues.isEmpty() && state.loadError == null
            ) { Text("Демо-дані") }
            OutlinedButton(
                onClick = { confirmDelete = true },
                enabled = state.fileSizeBytes != null || state.loadError != null
            ) { Text("Видалити файл") }
        }

        state.loadError?.let { error ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "Файл не прочитано: $error",
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }
        if (state.issues.isNotEmpty()) {
            IssuesCard(state, onRepair = viewModel::repairFile)
        }

        JournalFormCard(
            state = state,
            onChange = viewModel::updateForm,
            onSubmit = viewModel::addEntry
        )

        JournalFilters(
            state = state,
            onPreset = viewModel::setPreset,
            onCustomRange = viewModel::setRangeText,
            onToggleType = viewModel::toggleType,
            onClearTypes = viewModel::clearTypes,
            onSort = viewModel::setSort,
            onToggleDirection = viewModel::toggleDirection
        )

        state.summary?.let { summary ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatCard("Записів", "${summary.count} з ${state.total}", Modifier.weight(1f))
                StatCard("Середня", "${summary.averageKw.fmt(2)} кВт", Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatCard("Пік", "${summary.peakKw.fmt(2)} кВт · ${summary.peakLabel}", Modifier.weight(1f))
                StatCard("Мінімум", "${summary.minKw.fmt(2)} кВт", Modifier.weight(1f))
            }
            DailyPowerChart(days = state.days)
            state.byType.forEach { stat ->
                Text(
                    text = "${stat.type.title}: ${stat.averageKw.fmt(2)} кВт у середньому (${stat.count})",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        } ?: Text(
            text = if (state.total == 0) "Журнал порожній: додайте запис або завантажте демо-дані"
            else "За вибраними умовами записів немає",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.testTag("emptyHint")
        )

        state.visible.take(shown).forEach { JournalEntryRow(it) }
        if (state.visible.size > shown) {
            OutlinedButton(onClick = { shown += PAGE_SIZE }, modifier = Modifier.fillMaxWidth()) {
                Text("Показати ще (${state.visible.size - shown})")
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Видалити файл?") },
            text = { Text("Усі записи файлу ${state.format.title} буде втрачено.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    viewModel.deleteFile()
                }) { Text("Видалити") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Скасувати") } }
        )
    }
}

private fun fileDescription(state: FileJournalUiState): String = when {
    state.loading -> "Читання файлу…"
    state.fileSizeBytes == null && state.loadError == null -> "Файлу ще немає: він з'явиться після першого запису"
    state.fileSizeBytes == null -> "Файл пошкоджено"
    else -> "energy_journal.${state.format.extension} · ${state.fileSizeBytes.asByteSize()} · записів: ${state.total}"
}

@Composable
private fun IssuesCard(state: FileJournalUiState, onRepair: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "Пропущено пошкоджених записів: ${state.issues.size}",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.error
            )
            state.issues.take(5).forEach { issue ->
                Text("№${issue.position}: ${issue.message}", style = MaterialTheme.typography.bodySmall)
            }
            if (state.issues.size > 5) {
                Text("…і ще ${state.issues.size - 5}", style = MaterialTheme.typography.bodySmall)
            }
            OutlinedButton(onClick = onRepair, enabled = !state.saving) {
                Text("Видалити пошкоджені з файлу")
            }
        }
    }
}
