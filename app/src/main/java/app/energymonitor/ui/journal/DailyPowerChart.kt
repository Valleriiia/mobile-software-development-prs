package app.energymonitor.ui.journal

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.energymonitor.domain.DayPoint
import app.energymonitor.domain.fmt
import app.energymonitor.ui.theme.LoadWarning
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * Стовпчики середньої добової потужності з позначкою піку за добу. Графік
 * будується з тих самих записів, що й список, тому після зміни періоду чи типу
 * станції перемальовується сам. Дотик до стовпчика показує підсумок доби.
 */
@Composable
fun DailyPowerChart(days: List<DayPoint>, modifier: Modifier = Modifier) {
    if (days.isEmpty()) return
    val zone = remember { TimeZone.getDefault() }
    val dayFormat = remember(zone) { SimpleDateFormat("dd.MM", Locale.US).apply { timeZone = zone } }
    var selected by remember(days) { mutableStateOf<Int?>(null) }
    val barColor = MaterialTheme.colorScheme.primary
    val selectedColor = MaterialTheme.colorScheme.tertiary
    val gridColor = MaterialTheme.colorScheme.outlineVariant

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(160.dp)
                .testTag("dailyChart")
                .pointerInput(days) {
                    detectTapGestures { offset ->
                        val index = (offset.x / size.width * days.size).toInt().coerceIn(0, days.size - 1)
                        selected = if (selected == index) null else index
                    }
                }
        ) {
            val maxKw = days.maxOf { it.peakKw } * 1.1
            val slot = size.width / days.size
            val barWidth = slot * 0.7f
            fun y(kw: Double) = size.height - (kw / maxKw * size.height).toFloat()

            listOf(0.0, 0.5, 1.0).forEach { part ->
                val lineY = size.height - size.height * part.toFloat()
                drawLine(gridColor, Offset(0f, lineY), Offset(size.width, lineY), strokeWidth = 1f)
            }
            days.forEachIndexed { index, day ->
                val left = index * slot + (slot - barWidth) / 2f
                val top = y(day.averageKw)
                drawRoundRect(
                    color = if (index == selected) selectedColor else barColor,
                    topLeft = Offset(left, top),
                    size = Size(barWidth, size.height - top),
                    cornerRadius = CornerRadius(3.dp.toPx())
                )
                drawCircle(LoadWarning, radius = 3.dp.toPx(), center = Offset(left + barWidth / 2f, y(day.peakKw)))
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(dayFormat.format(days.first().dayStartMillis), style = MaterialTheme.typography.bodySmall)
            Text("0 – ${(days.maxOf { it.peakKw } * 1.1).fmt(1)} кВт", style = MaterialTheme.typography.bodySmall)
            Text(dayFormat.format(days.last().dayStartMillis), style = MaterialTheme.typography.bodySmall)
        }
        Text(
            text = selected?.let { days[it] }?.let { day ->
                "${dayFormat.format(day.dayStartMillis)}: середня ${day.averageKw.fmt(2)} кВт, " +
                    "пік ${day.peakKw.fmt(2)} кВт, вимірювань ${day.count}"
            } ?: "Стовпчик — середня потужність за добу, точка — пік. Торкніться стовпчика для подробиць",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
