package app.energymonitor.ui.charts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import app.energymonitor.domain.ChartRange
import app.energymonitor.domain.fmt
import app.energymonitor.ui.nav.ScreenHeader
import app.energymonitor.ui.reading.ChipRow
import app.energymonitor.ui.reading.SelectableChip
import app.energymonitor.ui.reading.StatCard
import app.energymonitor.ui.theme.LoadNormal
import app.energymonitor.ui.theme.LoadOverload
import app.energymonitor.viewmodel.ChartMode
import app.energymonitor.viewmodel.ConsumptionChartViewModel

@Composable
fun ConsumptionChartScreen(
    viewModel: ConsumptionChartViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.state.collectAsState()
    val controller = remember { ChartZoomController() }
    val scheme = MaterialTheme.colorScheme
    val palette = ChartColors(
        bar = scheme.primary.toArgb(),
        peak = LoadOverload.toArgb(),
        line = scheme.tertiary.toArgb(),
        average = LoadNormal.toArgb(),
        text = scheme.onSurface.toArgb(),
        grid = scheme.outlineVariant.toArgb()
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        ScreenHeader(title = "Графіки споживання", onBack = onBack)

        ChipRow(
            options = ChartMode.values().toList(),
            selected = state.mode,
            label = { it.title },
            onSelect = viewModel::setMode
        )

        if (state.mode == ChartMode.TIMELINE) {
            ChipRow(
                options = ChartRange.values().toList(),
                selected = state.range,
                label = { it.title },
                onSelect = viewModel::setRange
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SelectableChip("Стовпчики", state.showBars, viewModel::toggleBars)
                SelectableChip("Лінія", state.showLine, viewModel::toggleLine)
            }

            state.series?.stats?.let { stats ->
                val peakLabel = state.series?.labels?.getOrNull(stats.peakIndex).orEmpty()
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatCard("Всього", "${stats.totalKwh.fmt(0)} кВт·год", Modifier.weight(1f))
                    StatCard("Середнє на інтервал", "${stats.averageKwh.fmt(1)} кВт·год", Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatCard("Пік", "${stats.peakKwh.fmt(1)} кВт·год · $peakLabel", Modifier.weight(1f))
                    StatCard("Мінімум", "${stats.minKwh.fmt(1)} кВт·год", Modifier.weight(1f))
                }
            }

            state.series?.let { series ->
                ConsumptionCombinedChart(
                    series = series,
                    showBars = state.showBars,
                    showLine = state.showLine,
                    palette = palette,
                    controller = controller,
                    onSelect = viewModel::select
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = controller::zoomIn) { Text("＋") }
                OutlinedButton(onClick = controller::zoomOut) { Text("－") }
                OutlinedButton(onClick = controller::reset) { Text("Скинути масштаб") }
            }
            Text(
                text = "Щипок або подвійний дотик наближає графік, перетягування прокручує його",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant
            )

            Card(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = state.selectionText ?: "Торкніться стовпчика, щоб побачити подробиці",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(12.dp)
                )
            }
        } else {
            ShareChart(shares = state.shares, textColor = palette.text)
            state.shares.forEach { share ->
                Text(
                    text = "${share.label}: ${share.powerKw.fmt(2)} кВт (${share.percent.fmt(0)}%)",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
    }
}
