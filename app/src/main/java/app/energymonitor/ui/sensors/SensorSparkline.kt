package app.energymonitor.ui.sensors

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.unit.dp
import app.energymonitor.domain.SensorAccumulator
import app.energymonitor.domain.ThresholdRule

/**
 * Мініатюрний графік історії показника. Межі порогів малюються пунктиром і входять
 * у масштаб осі, щоб було видно, як близько значення до порушення.
 */
@Composable
fun SensorSparkline(
    values: List<Double>,
    rule: ThresholdRule,
    lineColor: Color,
    limitColor: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.fillMaxWidth().height(56.dp)) {
        if (values.size < 2) return@Canvas
        val candidates = values + listOfNotNull(rule.min, rule.max)
        val low = candidates.min()
        val high = candidates.max()
        val span = (high - low).takeIf { it > 1e-9 } ?: 1.0
        fun y(value: Double) = size.height - ((value - low) / span * size.height).toFloat()

        listOfNotNull(rule.min, rule.max).forEach { limit ->
            drawLine(
                color = limitColor,
                start = Offset(0f, y(limit)),
                end = Offset(size.width, y(limit)),
                strokeWidth = 2f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))
            )
        }

        val step = size.width / (SensorAccumulator.HISTORY_SIZE - 1)
        val offset = SensorAccumulator.HISTORY_SIZE - values.size
        for (i in 1 until values.size) {
            drawLine(
                color = lineColor,
                start = Offset((offset + i - 1) * step, y(values[i - 1])),
                end = Offset((offset + i) * step, y(values[i])),
                strokeWidth = 4f
            )
        }
    }
}
