package app.energymonitor.ui.charts

import android.graphics.DashPathEffect
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import app.energymonitor.domain.ChartRange
import app.energymonitor.domain.ChartSeries
import com.github.mikephil.charting.charts.CombinedChart
import com.github.mikephil.charting.components.Legend
import com.github.mikephil.charting.components.LegendEntry
import com.github.mikephil.charting.components.LimitLine
import com.github.mikephil.charting.components.XAxis
import com.github.mikephil.charting.data.BarData
import com.github.mikephil.charting.data.BarDataSet
import com.github.mikephil.charting.data.BarEntry
import com.github.mikephil.charting.data.CombinedData
import com.github.mikephil.charting.data.Entry
import com.github.mikephil.charting.data.LineData
import com.github.mikephil.charting.data.LineDataSet
import com.github.mikephil.charting.formatter.IndexAxisValueFormatter
import com.github.mikephil.charting.highlight.Highlight
import com.github.mikephil.charting.listener.OnChartValueSelectedListener

data class ChartColors(val bar: Int, val peak: Int, val line: Int, val average: Int, val text: Int, val grid: Int)

/** Керування масштабом ззовні: графік є View, тому кнопки Compose звертаються до нього через цей об'єкт. */
class ChartZoomController {
    internal var chart: CombinedChart? = null

    fun zoomIn() {
        chart?.zoomIn()
    }

    fun zoomOut() {
        chart?.zoomOut()
    }

    fun reset() {
        chart?.fitScreen()
    }
}

/**
 * Стовпчики енергії по інтервалах і лінія ковзного середнього по тих самих даних.
 * Масштабування щипком, подвійним дотиком і кнопками; середнє показано пунктирною межею,
 * а інтервал із піком виділено кольором.
 */
@Composable
fun ConsumptionCombinedChart(
    series: ChartSeries,
    showBars: Boolean,
    showLine: Boolean,
    palette: ChartColors,
    controller: ChartZoomController,
    onSelect: (Int?) -> Unit,
    modifier: Modifier = Modifier
) {
    val currentOnSelect by rememberUpdatedState(onSelect)

    AndroidView(
        modifier = modifier
            .fillMaxWidth()
            .height(300.dp),
        factory = { context ->
            CombinedChart(context).apply {
                description.isEnabled = false
                drawOrder = arrayOf(CombinedChart.DrawOrder.BAR, CombinedChart.DrawOrder.LINE)
                setTouchEnabled(true)
                setScaleEnabled(true)
                setPinchZoom(true)
                isDoubleTapToZoomEnabled = true
                setNoDataText("Немає даних для відображення")
                axisRight.isEnabled = false
                axisLeft.axisMinimum = 0f
                xAxis.position = XAxis.XAxisPosition.BOTTOM
                xAxis.granularity = 1f
                xAxis.setDrawGridLines(false)
                setOnChartValueSelectedListener(object : OnChartValueSelectedListener {
                    override fun onValueSelected(e: Entry?, h: Highlight?) {
                        currentOnSelect(e?.x?.toInt())
                    }

                    override fun onNothingSelected() {
                        currentOnSelect(null)
                    }
                })
                controller.chart = this
            }
        },
        update = { chart ->
            val buckets = series.buckets
            val peakIndex = series.stats?.peakIndex

            val barSet = BarDataSet(
                buckets.mapIndexed { i, bucket -> BarEntry(i.toFloat(), bucket.energyKwh.toFloat()) },
                "Енергія, кВт·год"
            ).apply {
                setDrawValues(false)
                colors = buckets.indices.map { if (it == peakIndex) palette.peak else palette.bar }
                isVisible = showBars
                isHighlightEnabled = showBars
            }

            val lineSet = LineDataSet(
                series.movingAverage.mapIndexed { i, value -> Entry(i.toFloat(), value.toFloat()) },
                "Ковзне середнє"
            ).apply {
                color = palette.line
                lineWidth = 2.5f
                setDrawCircles(false)
                setDrawValues(false)
                mode = LineDataSet.Mode.CUBIC_BEZIER
                isVisible = showLine
                isHighlightEnabled = showLine && !showBars
            }

            val data = CombinedData()
            data.setData(BarData(barSet).apply { barWidth = 0.8f })
            data.setData(LineData(lineSet))

            chart.xAxis.apply {
                axisMinimum = -0.5f
                axisMaximum = buckets.size - 0.5f
                val weekly = series.range == ChartRange.WEEK
                valueFormatter = IndexAxisValueFormatter(series.labels)
                labelRotationAngle = if (weekly) WEEK_LABEL_ANGLE else 0f
                setLabelCount(minOf(buckets.size, if (weekly) WEEK_X_LABELS else MAX_X_LABELS), false)
                setAvoidFirstLastClipping(true)
                textColor = palette.text
            }
            chart.axisLeft.apply {
                textColor = palette.text
                gridColor = palette.grid
                removeAllLimitLines()
                series.stats?.let { stats ->
                    addLimitLine(
                        LimitLine(stats.averageKwh.toFloat()).apply {
                            lineWidth = 2f
                            lineColor = palette.average
                            enableDashedLine(12f, 8f, 0f)
                        }
                    )
                }
            }
            chart.legend.apply {
                textColor = palette.text
                isWordWrapEnabled = true
                setCustom(
                    buildList {
                        if (showBars) {
                            add(LegendEntry("Енергія, кВт·год", Legend.LegendForm.SQUARE, 10f, 2f, null, palette.bar))
                            add(LegendEntry("Пік", Legend.LegendForm.SQUARE, 10f, 2f, null, palette.peak))
                        }
                        if (showLine) {
                            add(LegendEntry("Ковзне середнє", Legend.LegendForm.LINE, 10f, 2f, null, palette.line))
                        }
                        if (series.stats != null) {
                            add(LegendEntry("Середнє", Legend.LegendForm.LINE, 10f, 2f, DashPathEffect(floatArrayOf(8f, 5f), 0f), palette.average))
                        }
                    }
                )
            }

            if (chart.tag != series.range) {
                chart.fitScreen()
                chart.highlightValues(null)
                chart.tag = series.range
            }
            chart.data = data
            chart.notifyDataSetChanged()
            chart.invalidate()
        }
    )
}

private const val MAX_X_LABELS = 8
private const val WEEK_X_LABELS = 6
private const val WEEK_LABEL_ANGLE = -45f
