package app.energymonitor.ui.resources

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import app.energymonitor.domain.ResourceLevel
import app.energymonitor.domain.ResourceReading
import app.energymonitor.domain.fmt
import app.energymonitor.ui.theme.LoadNormal
import app.energymonitor.ui.theme.LoadOverload
import app.energymonitor.ui.theme.LoadWarning

fun ResourceLevel.color() = when (this) {
    ResourceLevel.OK -> LoadNormal
    ResourceLevel.ELEVATED -> LoadWarning
    ResourceLevel.CRITICAL -> LoadOverload
}

/**
 * Кільцева шкала одного ресурсу. Дуга й колір анімуються окремо: дуга рухається
 * пружиною, тож різкі стрибки навантаження виглядають як рух стрілки, а колір
 * плавно переходить між "нормою" і "критично" замість миттєвого миготіння на межі.
 */
@Composable
fun ResourceGauge(reading: ResourceReading, modifier: Modifier = Modifier) {
    val sweep by animateFloatAsState(
        targetValue = reading.fraction.toFloat(),
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessLow),
        label = "resourceSweep"
    )
    val color by animateColorAsState(reading.level.color(), tween(400), label = "resourceColor")
    val track = MaterialTheme.colorScheme.surfaceVariant

    Box(modifier = modifier.size(76.dp), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.size(76.dp)) {
            val stroke = 9.dp.toPx()
            val diameter = size.minDimension - stroke
            val topLeft = Offset(stroke / 2f, stroke / 2f)
            val arcSize = Size(diameter, diameter)
            drawArc(track, -90f, 360f, false, topLeft, arcSize, style = Stroke(stroke))
            drawArc(color, -90f, 360f * sweep.coerceIn(0f, 1f), false, topLeft, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
        }
        Text(
            text = valueText(reading),
            style = MaterialTheme.typography.labelLarge,
            color = color
        )
    }
}

/** Відсотки без дробової частини, а мережа в КБ/с з десятковою: там важливі й малі значення. */
fun valueText(reading: ResourceReading): String =
    if (reading.type.unit == "%") "${reading.value.fmt(0)}%" else reading.value.fmt(1)
