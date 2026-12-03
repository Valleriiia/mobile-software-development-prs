package app.energymonitor.ui.charts

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import app.energymonitor.domain.MeterShare
import com.github.mikephil.charting.charts.PieChart
import com.github.mikephil.charting.data.PieData
import com.github.mikephil.charting.data.PieDataSet
import com.github.mikephil.charting.data.PieEntry
import com.github.mikephil.charting.formatter.PercentFormatter
import com.github.mikephil.charting.utils.ColorTemplate

@Composable
fun ShareChart(shares: List<MeterShare>, textColor: Int, modifier: Modifier = Modifier) {
    AndroidView(
        modifier = modifier
            .fillMaxWidth()
            .height(280.dp),
        factory = { context ->
            PieChart(context).apply {
                description.isEnabled = false
                isDrawHoleEnabled = true
                holeRadius = 45f
                setUsePercentValues(true)
                setNoDataText("Немає даних для відображення")
                legend.isWordWrapEnabled = true
            }
        },
        update = { chart ->
            val set = PieDataSet(shares.map { PieEntry(it.powerKw.toFloat(), it.label) }, "").apply {
                colors = ColorTemplate.MATERIAL_COLORS.toList()
                sliceSpace = 2f
                valueTextSize = 12f
                valueTextColor = textColor
            }
            chart.data = PieData(set).apply { setValueFormatter(PercentFormatter(chart)) }
            chart.setEntryLabelColor(textColor)
            chart.legend.textColor = textColor
            chart.invalidate()
        }
    )
}
