package app.energymonitor.ui.journal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.energymonitor.domain.JournalSort
import app.energymonitor.domain.MeterType
import app.energymonitor.domain.PeriodPreset
import app.energymonitor.ui.reading.ChipRow
import app.energymonitor.ui.reading.FormMessage
import app.energymonitor.ui.reading.LabeledField
import app.energymonitor.ui.reading.MultiChipRow
import app.energymonitor.ui.reading.SelectableChip
import app.energymonitor.ui.reading.SubmitButton
import app.energymonitor.viewmodel.FileJournalUiState
import app.energymonitor.viewmodel.JournalForm

@Composable
fun JournalFormCard(
    state: FileJournalUiState,
    onChange: ((JournalForm) -> JournalForm) -> Unit,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier
) {
    val form = state.form
    Card(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Новий запис", style = MaterialTheme.typography.titleMedium)
            LabeledField(
                value = form.label,
                onValueChange = { text -> onChange { it.copy(label = text) } },
                label = "Назва станції",
                hint = "Наприклад, Серверна або Щит №2"
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumberField(form.voltage, "Напруга, В", { text -> onChange { it.copy(voltage = text) } }, Modifier.weight(1f))
                NumberField(form.current, "Струм, А", { text -> onChange { it.copy(current = text) } }, Modifier.weight(1f))
                NumberField(form.powerFactor, "cos φ", { text -> onChange { it.copy(powerFactor = text) } }, Modifier.weight(1f))
            }
            Text("Тип станції", style = MaterialTheme.typography.labelLarge)
            ChipRow(
                options = MeterType.values().toList(),
                selected = form.type,
                label = { it.title },
                onSelect = { type -> onChange { it.copy(type = type) } }
            )
            form.error?.let { FormMessage(message = it, isError = true) }
            state.notice?.let { FormMessage(message = it.text, isError = it.isError) }
            SubmitButton(
                text = "Зберегти у файл",
                enabled = !state.saving,
                onClick = onSubmit,
                modifier = Modifier.testTag("journalSubmit")
            )
        }
    }
}

@Composable
private fun NumberField(value: String, label: String, onChange: (String) -> Unit, modifier: Modifier) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = modifier
    )
}

/** Вибір періоду, типів станцій та сортування; усі зміни діють на вже прочитані дані. */
@Composable
fun JournalFilters(
    state: FileJournalUiState,
    onPreset: (PeriodPreset) -> Unit,
    onCustomRange: (String, String) -> Unit,
    onToggleType: (MeterType) -> Unit,
    onClearTypes: () -> Unit,
    onSort: (JournalSort) -> Unit,
    onToggleDirection: () -> Unit,
    modifier: Modifier = Modifier
) {
    val periodOptions: List<PeriodPreset?> = PeriodPreset.values().toList() + null
    val typeOptions: List<MeterType?> = listOf<MeterType?>(null) + MeterType.values().toList()

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Період", style = MaterialTheme.typography.labelLarge)
        ChipRow(
            options = periodOptions,
            selected = state.preset,
            label = { it?.title ?: "Свій" },
            onSelect = { preset ->
                if (preset != null) onPreset(preset) else onCustomRange(state.fromText, state.toText)
            }
        )
        if (state.preset == null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DateField(state.fromText, "Від (дд.мм.рррр)", { onCustomRange(it, state.toText) }, Modifier.weight(1f))
                DateField(state.toText, "До (дд.мм.рррр)", { onCustomRange(state.fromText, it) }, Modifier.weight(1f))
            }
            state.rangeError?.let { FormMessage(message = it, isError = true) }
        }

        Text("Тип станції", style = MaterialTheme.typography.labelLarge)
        MultiChipRow(
            options = typeOptions,
            selected = if (state.types.isEmpty()) setOf(null) else state.types,
            label = { it?.title ?: "Усі" },
            onToggle = { type -> if (type == null) onClearTypes() else onToggleType(type) }
        )

        Text("Сортування", style = MaterialTheme.typography.labelLarge)
        ChipRow(
            options = JournalSort.values().toList(),
            selected = state.sort,
            label = { it.title },
            onSelect = onSort
        )
        ChipRow(
            options = listOf(true, false),
            selected = state.descending,
            label = { if (it) "↓ Спадання" else "↑ Зростання" },
            onSelect = { descending -> if (descending != state.descending) onToggleDirection() }
        )
    }
}

@Composable
private fun DateField(value: String, label: String, onChange: (String) -> Unit, modifier: Modifier) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = modifier
    )
}
