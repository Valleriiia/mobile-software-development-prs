package app.energymonitor.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.energymonitor.domain.DialConfig
import app.energymonitor.domain.DialPalette
import app.energymonitor.domain.fmt
import app.energymonitor.ui.reading.ChipRow
import app.energymonitor.viewmodel.MotionViewModel

@Composable
fun MotionSettings(config: DialConfig, viewModel: MotionViewModel, modifier: Modifier = Modifier) {
    Card(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Налаштування компонента", style = MaterialTheme.typography.titleMedium)

            Text("Колір акселерометра", style = MaterialTheme.typography.labelMedium)
            ChipRow(
                options = DialPalette.values().toList(),
                selected = config.accelerationColor,
                label = { it.title },
                onSelect = viewModel::setAccelerationColor
            )
            Text("Колір гіроскопа", style = MaterialTheme.typography.labelMedium)
            ChipRow(
                options = DialPalette.values().toList(),
                selected = config.rotationColor,
                label = { it.title },
                onSelect = viewModel::setRotationColor
            )

            LabeledSlider(
                title = "Шкала прискорення: ${config.accelerationScale.fmt(0)} м/с²",
                value = config.accelerationScale,
                range = 2.0..20.0,
                onChange = viewModel::setAccelerationScale
            )
            LabeledSlider(
                title = "Шкала обертання: ${config.rotationScale.fmt(1)} рад/с",
                value = config.rotationScale,
                range = 0.5..10.0,
                onChange = viewModel::setRotationScale
            )
            LabeledSlider(
                title = "Згладжування: ${(config.smoothing * 100).fmt(0)}%",
                value = config.smoothing,
                range = 0.05..1.0,
                onChange = viewModel::setSmoothing
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Сітка циферблата", style = MaterialTheme.typography.bodyMedium)
                Switch(checked = config.showGrid, onCheckedChange = viewModel::setShowGrid)
            }
            OutlinedButton(onClick = viewModel::resetConfig) { Text("Типові налаштування") }
        }
    }
}

@Composable
private fun LabeledSlider(title: String, value: Double, range: ClosedFloatingPointRange<Double>, onChange: (Double) -> Unit) {
    Column {
        Text(title, style = MaterialTheme.typography.labelMedium)
        Slider(
            value = value.toFloat(),
            onValueChange = { onChange(it.toDouble()) },
            valueRange = range.start.toFloat()..range.endInclusive.toFloat()
        )
    }
}
