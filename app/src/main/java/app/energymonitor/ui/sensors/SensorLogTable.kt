package app.energymonitor.ui.sensors

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.energymonitor.domain.SensorLogRow
import app.energymonitor.domain.ThresholdState
import app.energymonitor.domain.asTimeLabel
import app.energymonitor.ui.theme.LoadNormal
import app.energymonitor.ui.theme.LoadOverload

@Composable
fun SensorLogHeader(modifier: Modifier = Modifier) {
    Row(modifier = modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Час", Modifier.weight(0.8f), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
        Text("Сенсор", Modifier.weight(1.6f), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
        Text("Значення", Modifier.weight(1.1f), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
        Text("Стан", Modifier.weight(0.9f), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
    }
    HorizontalDivider()
}

@Composable
fun SensorLogRowView(row: SensorLogRow, modifier: Modifier = Modifier) {
    val violation = row.state != ThresholdState.NORMAL
    Row(modifier = modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(row.timestampMillis.asTimeLabel(), Modifier.weight(0.8f), style = MaterialTheme.typography.bodySmall)
        Text(row.type.title, Modifier.weight(1.6f), style = MaterialTheme.typography.bodySmall)
        Text(row.type.format(row.value), Modifier.weight(1.1f), style = MaterialTheme.typography.bodySmall)
        Text(
            text = when (row.state) {
                ThresholdState.NORMAL -> "Норма"
                ThresholdState.BELOW -> "Нижче"
                ThresholdState.ABOVE -> "Вище"
            },
            modifier = Modifier.weight(0.9f),
            style = MaterialTheme.typography.bodySmall,
            color = if (violation) LoadOverload else LoadNormal
        )
    }
}
