package app.energymonitor.ui.profile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.energymonitor.data.AppInfo
import app.energymonitor.domain.CertificateFingerprint

@Composable
fun AboutCard(info: AppInfo, modifier: Modifier = Modifier) {
    Card(modifier = modifier.fillMaxWidth().testTag("aboutCard")) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Про застосунок", style = MaterialTheme.typography.titleSmall)
            Text("Версія ${info.versionName} (збірка ${info.versionCode})", style = MaterialTheme.typography.bodyMedium)
            Text("Тип збірки: ${info.buildType}", style = MaterialTheme.typography.bodyMedium)
            Text(
                text = "Підпис SHA-256: " + (info.signatureSha256?.let { CertificateFingerprint.short(it) } ?: "недоступний"),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "${info.device} · Android ${info.androidRelease} (API ${info.apiLevel})",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
