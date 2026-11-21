package app.energymonitor.ui.meters

import androidx.compose.foundation.layout.Arrangement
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
import app.energymonitor.domain.LocationState
import app.energymonitor.domain.fmt

@Composable
fun LocationBanner(
    location: LocationState,
    onRequestPermission: () -> Unit,
    onSortByDistance: () -> Unit,
    modifier: Modifier = Modifier
) {
    val (text, actionLabel, action) = when (location) {
        LocationState.PermissionDenied ->
            Triple("Геолокацію вимкнено: мапа працює без вашої позиції", "Дозволити", onRequestPermission)
        LocationState.Searching ->
            Triple("Визначаємо вашу позицію…", null, null)
        is LocationState.Fix ->
            Triple(
                "Ви тут: ${location.point.latitude.fmt(5)}, ${location.point.longitude.fmt(5)}",
                "Найближчі",
                onSortByDistance
            )
        is LocationState.Failed ->
            Triple("Позицію не визначено: ${location.message}", "Повторити", onRequestPermission)
    }

    Card(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f)
            )
            if (actionLabel != null && action != null) {
                TextButton(onClick = action) { Text(actionLabel) }
            }
        }
    }
}
