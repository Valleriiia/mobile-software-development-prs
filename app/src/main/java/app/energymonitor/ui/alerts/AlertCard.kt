package app.energymonitor.ui.alerts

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
import app.energymonitor.domain.Alert
import app.energymonitor.domain.AlertSeverity
import app.energymonitor.domain.AlertSource
import app.energymonitor.domain.AlertStatus
import app.energymonitor.domain.asTimeLabel
import app.energymonitor.ui.theme.LoadNormal
import app.energymonitor.ui.theme.LoadOverload
import app.energymonitor.ui.theme.LoadWarning

@Composable
fun AlertCard(
    alert: Alert,
    onAcknowledge: () -> Unit,
    onSnooze: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val severityColor = if (alert.severity == AlertSeverity.CRITICAL) LoadOverload else LoadWarning
    val statusColor = when (alert.status) {
        AlertStatus.ACTIVE -> severityColor
        AlertStatus.RESOLVED -> LoadNormal
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val statusText = if (alert.status == AlertStatus.SNOOZED && alert.snoozedUntilMillis != null) {
        "${alert.status.title} до ${alert.snoozedUntilMillis.asTimeLabel()}"
    } else {
        alert.status.title
    }

    Card(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Text(alert.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Text(statusText, style = MaterialTheme.typography.labelLarge, color = statusColor)
            }
            if (alert.message.isNotBlank()) {
                Text(alert.message, style = MaterialTheme.typography.bodyMedium)
            }
            Text(
                text = "${alert.severity.title} · ${if (alert.source == AlertSource.SERVER) "сервер" else "сенсор"} · " +
                    alert.raisedAtMillis.asTimeLabel(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (alert.status == AlertStatus.ACTIVE || alert.status == AlertStatus.SNOOZED) {
                    TextButton(onClick = onAcknowledge) { Text("Підтвердити") }
                }
                if (alert.status == AlertStatus.ACTIVE) {
                    TextButton(onClick = onSnooze) { Text("Відкласти") }
                }
                TextButton(onClick = onDismiss) { Text("Прибрати") }
            }
        }
    }
}
