package app.energymonitor.ui.animated

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.energymonitor.domain.EnergyCalculator
import app.energymonitor.domain.Indicator
import app.energymonitor.domain.IndicatorStatus
import app.energymonitor.domain.fmt
import app.energymonitor.ui.theme.LoadNormal
import app.energymonitor.ui.theme.LoadOverload
import app.energymonitor.ui.theme.LoadWarning

private const val START_ANGLE = 135f
private const val SWEEP_ANGLE = 270f

/**
 * Дугова шкала активної потужності з кольоровими зонами норми, уваги й
 * перевантаження. Три анімації працюють незалежно, кожна своїм API:
 *  - дуга рухається пружиною (animateFloatAsState + spring), тож різка зміна
 *    потужності дає невеликий "перельот", як у стрілкового приладу;
 *  - колір дуги й підпису змінюється плавним переходом (animateColorAsState);
 *  - у критичному стані навколо дуги пульсує ореол (rememberInfiniteTransition).
 *    Прозорість ореолу читається лише на цій гілці малювання, тому поза критичним
 *    станом його кадри не викликають перемальовування полотна.
 */
@Composable
fun PowerGauge(
    powerKw: Double,
    status: IndicatorStatus,
    loadPercent: Double,
    modifier: Modifier = Modifier
) {
    val arc by animateFloatAsState(
        targetValue = Indicator.POWER.fraction(powerKw).toFloat(),
        animationSpec = spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessLow),
        label = "gaugeArc"
    )
    val shownPower by animateFloatAsState(powerKw.toFloat(), tween(500), label = "gaugeValue")
    val color by animateColorAsState(status.color(), tween(500), label = "gaugeColor")
    val halo by rememberInfiniteTransition(label = "gaugeHalo").animateFloat(
        initialValue = 0.10f,
        targetValue = 0.45f,
        animationSpec = infiniteRepeatable(tween(700), RepeatMode.Reverse),
        label = "gaugeHaloAlpha"
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(220.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val stroke = 22.dp.toPx()
            val diameter = minOf(size.width, size.height) - stroke
            val topLeft = Offset((size.width - diameter) / 2f, (size.height - diameter) / 2f)
            val arcSize = Size(diameter, diameter)

            // Зони лежать на шкалі потужності там само, де їх бачить Indicator.status.
            val warningFrom = Indicator.POWER.fraction(EnergyCalculator.CONTRACT_POWER_KW * 0.75).toFloat()
            val criticalFrom = Indicator.POWER.fraction(EnergyCalculator.CONTRACT_POWER_KW).toFloat()
            drawZone(0f, warningFrom, LoadNormal.copy(alpha = 0.25f), topLeft, arcSize, stroke)
            drawZone(warningFrom, criticalFrom, LoadWarning.copy(alpha = 0.25f), topLeft, arcSize, stroke)
            drawZone(criticalFrom, 1f, LoadOverload.copy(alpha = 0.25f), topLeft, arcSize, stroke)

            if (status == IndicatorStatus.CRITICAL) {
                drawArc(
                    color = color.copy(alpha = halo),
                    startAngle = START_ANGLE,
                    sweepAngle = SWEEP_ANGLE * arc.coerceIn(0f, 1f),
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = stroke * 1.7f, cap = StrokeCap.Round)
                )
            }
            drawArc(
                color = color,
                startAngle = START_ANGLE,
                sweepAngle = SWEEP_ANGLE * arc.coerceIn(0f, 1f),
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = stroke * 0.55f, cap = StrokeCap.Round)
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = shownPower.toDouble().fmt(2),
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Bold,
                color = color
            )
            Text("кВт", style = MaterialTheme.typography.titleMedium)
            Text(
                text = "${loadPercent.fmt(0)} % від договірної · ${status.title}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun DrawScope.drawZone(
    from: Float,
    to: Float,
    color: Color,
    topLeft: Offset,
    arcSize: Size,
    stroke: Float
) {
    if (to <= from) return
    drawArc(
        color = color,
        startAngle = START_ANGLE + SWEEP_ANGLE * from,
        sweepAngle = SWEEP_ANGLE * (to - from),
        useCenter = false,
        topLeft = topLeft,
        size = arcSize,
        style = Stroke(width = stroke)
    )
}
