package app.energymonitor.ui.sensors

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.energymonitor.domain.SensorCard
import app.energymonitor.domain.ThresholdRule
import app.energymonitor.domain.ThresholdState
import app.energymonitor.domain.fmt
import app.energymonitor.ui.theme.LoadNormal
import app.energymonitor.ui.theme.LoadOverload

@Composable
fun SensorCardView(card: SensorCard, onEditThresholds: () -> Unit, modifier: Modifier = Modifier) {
    val stateColor = when (card.state) {
        ThresholdState.NORMAL -> LoadNormal
        ThresholdState.BELOW, ThresholdState.ABOVE -> LoadOverload
    }
    val stateText = when {
        !card.available -> "Недоступний"
        card.value == null -> "Очікуємо дані"
        card.state == ThresholdState.NORMAL -> "У нормі"
        card.state == ThresholdState.BELOW -> "Нижче мінімуму"
        else -> "Вище максимуму"
    }

    Card(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(card.type.title, style = MaterialTheme.typography.titleMedium)
                    Text(
                        "${card.type.kind.title} · ${card.type.origin.title}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    text = stateText,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (card.available) stateColor else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = card.value?.let { card.type.format(it) } ?: "—",
                style = MaterialTheme.typography.headlineSmall,
                color = if (card.state == ThresholdState.NORMAL) MaterialTheme.colorScheme.onSurface else stateColor
            )
            SensorSparkline(
                values = card.history,
                rule = card.rule,
                lineColor = MaterialTheme.colorScheme.primary,
                limitColor = LoadOverload
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = describe(card.rule, card),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onEditThresholds) { Text("Пороги") }
            }
        }
    }
}

private fun describe(rule: ThresholdRule, card: SensorCard): String {
    val decimals = card.type.decimals
    val parts = listOfNotNull(
        rule.min?.let { "від ${it.fmt(decimals)}" },
        rule.max?.let { "до ${it.fmt(decimals)}" }
    )
    return if (parts.isEmpty()) "Пороги не задано" else "Норма: ${parts.joinToString(" ")} ${card.type.unit}"
}
