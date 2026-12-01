package app.energymonitor.ui.alerts

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import app.energymonitor.domain.AlertStatus
import app.energymonitor.ui.nav.ScreenHeader
import app.energymonitor.ui.reading.ChipRow
import app.energymonitor.viewmodel.AlertsViewModel

@Composable
fun AlertsScreen(
    viewModel: AlertsViewModel,
    canUseDevTools: Boolean,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.state.collectAsState()
    val context = LocalContext.current
    var notificationsEnabled by remember { mutableStateOf(NotificationManagerCompat.from(context).areNotificationsEnabled()) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        notificationsEnabled = NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    val statusOptions: List<AlertStatus?> = listOf<AlertStatus?>(null) + AlertStatus.values().toList()

    LazyColumn(
        modifier = modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item { ScreenHeader(title = "Сповіщення", onBack = onBack) }

        if (!notificationsEnabled) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("Системні сповіщення вимкнені: порушення будуть лише в цьому списку.")
                        Button(onClick = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                openNotificationSettings(context)
                            }
                        }) { Text("Дозволити сповіщення") }
                    }
                }
            }
        }

        item {
            SwitchRow(
                title = "Стежити за порогами",
                description = "Сенсори опитуються, а порушення стають сповіщеннями",
                checked = state.monitoring,
                onCheckedChange = viewModel::setMonitoring
            )
        }
        item {
            SwitchRow(
                title = "Поточні показники у шторці",
                description = "Постійне сповіщення з актуальними значеннями",
                checked = state.liveNotification,
                onCheckedChange = viewModel::setLiveNotification
            )
        }

        item {
            ChipRow(
                options = statusOptions,
                selected = state.statusFilter,
                label = { it?.title ?: "Усі" },
                onSelect = viewModel::setStatusFilter
            )
        }

        if (state.alerts.isEmpty()) {
            item {
                Text(
                    text = if (state.totalCount == 0) "Порушень поки немає." else "За вибраним станом сповіщень немає.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        items(state.alerts, key = { it.id }) { alert ->
            AlertCard(
                alert = alert,
                onAcknowledge = { viewModel.acknowledge(alert.id) },
                onSnooze = { viewModel.snooze(alert.id) },
                onDismiss = { viewModel.dismiss(alert.id) }
            )
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = viewModel::clearResolved) { Text("Очистити вирішені") }
                OutlinedButton(onClick = { openNotificationSettings(context) }) { Text("Канали") }
            }
        }
        if (canUseDevTools) {
            item {
                Button(onClick = viewModel::simulatePush, modifier = Modifier.fillMaxWidth()) {
                    Text("Імітувати push від сервера")
                }
            }
        }
        item { Spacer(modifier = Modifier.height(16.dp)) }
    }
}

@Composable
private fun SwitchRow(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(
                description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

private fun openNotificationSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    context.startActivity(intent)
}
