package app.energymonitor.ui.report

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.energymonitor.data.pdf.ReportFile
import app.energymonitor.domain.ChartRange
import app.energymonitor.domain.ReportSection
import app.energymonitor.domain.asByteSize
import app.energymonitor.domain.asFullDateTimeLabel
import app.energymonitor.ui.common.openFile
import app.energymonitor.ui.common.shareFile
import app.energymonitor.ui.nav.ScreenHeader
import app.energymonitor.ui.reading.ChipRow
import app.energymonitor.ui.reading.FormMessage
import app.energymonitor.ui.reading.LabeledField
import app.energymonitor.ui.reading.MultiChipRow
import app.energymonitor.viewmodel.ReportProgress
import app.energymonitor.viewmodel.ReportViewModel

private const val PDF_MIME = "application/pdf"

@Composable
fun ReportScreen(
    viewModel: ReportViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.state.collectAsState()
    val context = LocalContext.current
    val form = state.form

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ScreenHeader(title = "PDF-звіти", onBack = onBack)

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Параметри звіту", style = MaterialTheme.typography.titleMedium)
                LabeledField(
                    value = form.title,
                    onValueChange = { text -> viewModel.update { it.copy(title = text) } },
                    label = "Назва звіту",
                    hint = "Відображається на першій сторінці та в імені файлу"
                )
                LabeledField(
                    value = form.author,
                    onValueChange = { text -> viewModel.update { it.copy(author = text) } },
                    label = "Автор",
                    hint = "Необов'язково"
                )

                Text("Об'єкт", style = MaterialTheme.typography.labelLarge)
                ChipRow(
                    options = listOf<String?>(null) + state.availableLabels,
                    selected = form.objectLabel,
                    label = { it ?: "Усі точки" },
                    onSelect = { value -> viewModel.update { it.copy(objectLabel = value) } }
                )

                Text("Період графіка", style = MaterialTheme.typography.labelLarge)
                ChipRow(
                    options = ChartRange.values().toList(),
                    selected = form.range,
                    label = { it.title },
                    onSelect = { value -> viewModel.update { it.copy(range = value) } }
                )

                Text("Розділи", style = MaterialTheme.typography.labelLarge)
                MultiChipRow(
                    options = ReportSection.values().toList(),
                    selected = form.sections,
                    label = { it.title },
                    onToggle = viewModel::toggleSection
                )

                OutlinedTextField(
                    value = form.notes,
                    onValueChange = { text -> viewModel.update { it.copy(notes = text) } },
                    label = { Text("Висновки (розділ «Висновки»)") },
                    minLines = 3,
                    maxLines = 8,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("reportNotes")
                )

                GenerationControls(
                    progress = state.progress,
                    onGenerate = viewModel::generate,
                    onCancel = viewModel::cancel
                )
                state.message?.let { FormMessage(message = it.text, isError = it.isError) }
            }
        }

        Text("Створені звіти", style = MaterialTheme.typography.titleMedium)
        if (state.reports.isEmpty()) {
            Text(
                "Звітів ще немає",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.testTag("noReports")
            )
        }
        state.reports.forEach { report ->
            ReportRow(
                report = report,
                onOpen = {
                    if (!openFile(context, report.file, PDF_MIME)) {
                        viewModel.showMessage("Немає програми для перегляду PDF", isError = true)
                    }
                },
                onShare = {
                    if (!shareFile(context, report.file, PDF_MIME, "Поділитися звітом")) {
                        viewModel.showMessage("Немає програми для передачі файлу", isError = true)
                    }
                },
                onDelete = { viewModel.delete(report.name) }
            )
        }
    }
}

@Composable
private fun GenerationControls(progress: ReportProgress, onGenerate: () -> Unit, onCancel: () -> Unit) {
    when (progress) {
        ReportProgress.Idle -> Button(
            onClick = onGenerate,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("generateReport")
        ) { Text("Сформувати PDF") }

        else -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val label = when (progress) {
                is ReportProgress.Rendering -> "Сторінка ${progress.done} з ${progress.total}"
                else -> "Готуємо дані…"
            }
            Text(label, style = MaterialTheme.typography.bodyMedium)
            if (progress is ReportProgress.Rendering) {
                LinearProgressIndicator(progress = { progress.fraction }, modifier = Modifier.fillMaxWidth())
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            OutlinedButton(onClick = onCancel, modifier = Modifier.testTag("cancelReport")) { Text("Скасувати") }
        }
    }
}

@Composable
private fun ReportRow(report: ReportFile, onOpen: () -> Unit, onShare: () -> Unit, onDelete: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(report.name, style = MaterialTheme.typography.titleSmall)
            Text(
                text = "${report.sizeBytes.asByteSize()} · ${report.modifiedMillis.asFullDateTimeLabel()}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onOpen) { Text("Відкрити") }
                OutlinedButton(onClick = onShare) { Text("Поділитися") }
                TextButton(onClick = onDelete) { Text("Видалити", color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}
