package app.energymonitor.ui.animated

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.energymonitor.domain.DashboardState
import app.energymonitor.domain.Indicator
import app.energymonitor.domain.fmt

/**
 * Картка подробиць вибраного показника: стан, тренд, мінімум, середнє й
 * максимум за вікно історії, міні-графік. Картка змінює висоту разом зі змістом
 * через animateContentSize, тож поява й зникання рядків не стрибає.
 */
@Composable
fun IndicatorDetails(indicator: Indicator, state: DashboardState, modifier: Modifier = Modifier) {
    val status = state.status(indicator)
    val trend = state.trend(indicator)
    val stats = state.stats(indicator)
    val series = state.history[indicator].orEmpty()

    Card(modifier = modifier.fillMaxWidth().animateContentSize().testTag("details_${indicator.name}")) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Text(indicator.title, style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "${status.title} · ${trend.title}",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = status.color()
                )
            }
            Text(
                text = "Зараз: ${indicator.format(state.value(indicator))}",
                style = MaterialTheme.typography.bodyMedium
            )
            if (stats != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text("мін ${indicator.format(stats.min)}", style = MaterialTheme.typography.bodySmall)
                    Text("середнє ${indicator.format(stats.average)}", style = MaterialTheme.typography.bodySmall)
                    Text("макс ${indicator.format(stats.max)}", style = MaterialTheme.typography.bodySmall)
                }
            }
            Text(
                text = "Останні ${series.size} значень",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Sparkline(values = series, color = status.color(), minSpan = indicator.step * 5)
            Text(
                text = formula(indicator, state),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** Пояснення, від чого залежить показник: числа підставляються з поточного стану. */
internal fun formula(indicator: Indicator, state: DashboardState): String {
    val p = state.params
    return when (indicator) {
        Indicator.POWER ->
            "P = U · I · cos φ = ${p.voltage.fmt(0)} · ${p.current.fmt(1)} · ${p.powerFactor.fmt(2)} = ${p.powerKw.fmt(2)} кВт"
        Indicator.CURRENT -> "Зміна струму одразу змінює потужність: P = ${p.voltage.fmt(0)} В · I · ${p.powerFactor.fmt(2)}"
        Indicator.VOLTAGE -> "Напруга впливає на потужність при незмінному струмі: P = U · ${p.current.fmt(1)} А · ${p.powerFactor.fmt(2)}"
        Indicator.POWER_FACTOR -> "Менший cos φ означає меншу активну потужність при тих самих U та I"
    }
}

/**
 * Лінія історії значень з заливкою під нею. Вертикальна шкала підлаштовується
 * під дані, але не вужча за [minSpan]: інакше шум датчика в соті частки виглядав
 * би як різкі коливання. Останню точку обводить пульсуюче кільце, щоб було видно,
 * де зараз "тепер".
 */
@Composable
fun Sparkline(values: List<Double>, color: Color, minSpan: Double, modifier: Modifier = Modifier) {
    val pulse by rememberInfiniteTransition(label = "sparkPulse").animateFloat(
        initialValue = 0.4f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "sparkPulseScale"
    )
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(72.dp)
    ) {
        if (values.isEmpty()) return@Canvas
        val low = values.min()
        val high = values.max()
        val span = maxOf(high - low, minSpan)
        // Дані центруються у вікні, якщо їхній розкид менший за мінімальний.
        val base = low - (span - (high - low)) / 2.0
        val pad = 6.dp.toPx()
        val stepX = if (values.size > 1) (size.width - 2 * pad) / (values.size - 1) else 0f

        fun point(index: Int): Offset {
            val y = size.height - pad - ((values[index] - base) / span).toFloat() * (size.height - 2 * pad)
            return Offset(pad + index * stepX, y)
        }

        val line = Path().apply {
            moveTo(point(0).x, point(0).y)
            for (i in 1 until values.size) lineTo(point(i).x, point(i).y)
        }
        val area = Path().apply {
            addPath(line)
            lineTo(point(values.size - 1).x, size.height)
            lineTo(point(0).x, size.height)
            close()
        }
        drawPath(area, color.copy(alpha = 0.12f))
        drawPath(line, color, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))

        val last = point(values.size - 1)
        drawCircle(color.copy(alpha = 0.35f * pulse), radius = 9.dp.toPx() * pulse, center = last)
        drawCircle(color, radius = 4.dp.toPx(), center = last)
    }
}
