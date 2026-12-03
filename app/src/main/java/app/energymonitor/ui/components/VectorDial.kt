package app.energymonitor.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import app.energymonitor.domain.MotionMath
import app.energymonitor.domain.Vec3
import app.energymonitor.domain.fmt
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * Круговий індикатор тривісьового вектора. Стрілка від центру показує проєкцію вектора
 * на площину XY у масштабі шкали, а дуга по краю циферблата відображає складову Z
 * (за годинниковою стрілкою для додатних значень). Вихід за шкалу обрізається по колу,
 * тому стрілка не залишає циферблат. Рух стрілки анімується пружиною, щоб сенсорний
 * шум не робив індикатор різким.
 */
@Composable
fun VectorDial(
    vector: Vec3,
    scale: Double,
    unit: String,
    title: String,
    color: Color,
    showGrid: Boolean,
    modifier: Modifier = Modifier
) {
    val (nx, ny) = MotionMath.dialOffset(vector, scale)
    val spec = spring<Float>(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMedium)
    val x by animateFloatAsState(nx.toFloat(), spec, label = "dialX")
    val y by animateFloatAsState(ny.toFloat(), spec, label = "dialY")
    val zFraction by animateFloatAsState((vector.z / scale).coerceIn(-1.0, 1.0).toFloat(), spec, label = "dialZ")

    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val textColor = MaterialTheme.colorScheme.onSurface

    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        Canvas(modifier = Modifier.fillMaxWidth().aspectRatio(1f)) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val radius = size.minDimension / 2f * 0.86f

            if (showGrid) drawGrid(center, radius, gridColor)

            // Дуга складової Z: від верхньої точки, повна шкала відповідає півколу в кожен бік
            drawArc(
                color = color.copy(alpha = 0.35f),
                startAngle = -90f,
                sweepAngle = zFraction * 180f,
                useCenter = false,
                topLeft = Offset(center.x - radius * 1.07f, center.y - radius * 1.07f),
                size = Size(radius * 2.14f, radius * 2.14f),
                style = Stroke(width = radius * 0.08f, cap = StrokeCap.Round)
            )

            // Екранна вісь Y напрямлена вниз, а вісь Y сенсора вгору, тому знак змінюється
            val tip = Offset(center.x + x * radius, center.y - y * radius)
            drawArrow(center, tip, color, radius * 0.04f)
        }
        Text(
            text = "${vector.magnitude.fmt(2)} $unit",
            style = MaterialTheme.typography.bodyMedium,
            color = textColor
        )
        Text(
            text = "X ${vector.x.fmt(2)}  Y ${vector.y.fmt(2)}  Z ${vector.z.fmt(2)}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private fun DrawScope.drawGrid(center: Offset, radius: Float, color: Color) {
    listOf(1f / 3f, 2f / 3f, 1f).forEach { fraction ->
        drawCircle(color = color, radius = radius * fraction, center = center, style = Stroke(width = 2f))
    }
    drawLine(color, Offset(center.x - radius, center.y), Offset(center.x + radius, center.y), strokeWidth = 2f)
    drawLine(color, Offset(center.x, center.y - radius), Offset(center.x, center.y + radius), strokeWidth = 2f)
}

private fun DrawScope.drawArrow(from: Offset, to: Offset, color: Color, width: Float) {
    drawLine(color = color, start = from, end = to, strokeWidth = width, cap = StrokeCap.Round)
    val dx = to.x - from.x
    val dy = to.y - from.y
    if (dx * dx + dy * dy < 4f) return

    val angle = atan2(dy, dx)
    val head = width * 4f
    val spread = 0.5f
    val head1 = Offset(to.x - head * cos(angle - spread), to.y - head * sin(angle - spread))
    val head2 = Offset(to.x - head * cos(angle + spread), to.y - head * sin(angle + spread))
    drawPath(
        path = Path().apply {
            moveTo(to.x, to.y)
            lineTo(head1.x, head1.y)
            lineTo(head2.x, head2.y)
            close()
        },
        color = color
    )
}
