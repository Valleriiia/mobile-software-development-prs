package app.energymonitor.ui.animated

import androidx.compose.animation.animateColor
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.energymonitor.domain.Indicator
import app.energymonitor.domain.IndicatorStatus
import app.energymonitor.domain.Trend

private val TrackHeight = 150.dp

/**
 * Вертикальна шкала одного показника. Взаємодія розділена так, щоб один жест
 * не плутався з іншим: торкання чи перетягування по шкалі задає значення,
 * а торкання підпису вибирає показник для детального перегляду.
 *
 * Вибір анімується через Transition: масштаб, рамка й фон змінюються разом від
 * одного стану "вибрано", тому не розсинхронізуються, як окремі animate*AsState.
 * Висота заливки йде пружиною, а колір залежить від статусу значення.
 */
@Composable
fun IndicatorBar(
    indicator: Indicator,
    value: Double,
    status: IndicatorStatus,
    trend: Trend,
    selected: Boolean,
    onSetFraction: (Double) -> Unit,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier
) {
    val selection = updateTransition(targetState = selected, label = "barSelection")
    val scale by selection.animateFloat(label = "barScale") { if (it) 1.06f else 1f }
    val border by selection.animateColor(label = "barBorder") {
        if (it) MaterialTheme.colorScheme.primary else Color.Transparent
    }
    val container by selection.animateColor(label = "barContainer") {
        if (it) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f) else Color.Transparent
    }

    val fill by animateFloatAsState(
        targetValue = indicator.fraction(value).toFloat(),
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "barFill"
    )
    val shownValue by animateFloatAsState(value.toFloat(), tween(400), label = "barValue")
    val color by animateColorAsState(status.color(), tween(400), label = "barColor")
    val arrowRotation by animateFloatAsState(trend.arrowRotation(), tween(500), label = "barTrend")
    val arrowColor = when (trend) {
        Trend.RISING -> MaterialTheme.colorScheme.tertiary
        Trend.FALLING -> MaterialTheme.colorScheme.primary
        Trend.STEADY -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    // Обробники жестів створюються один раз, тому читають актуальний колбек через State.
    val currentOnSet by rememberUpdatedState(onSetFraction)

    Column(
        modifier = modifier
            .scale(scale)
            .clip(RoundedCornerShape(16.dp))
            .background(container)
            .border(2.dp, border, RoundedCornerShape(16.dp))
            .padding(horizontal = 6.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Column(
            modifier = Modifier
                .clickable(onClick = onSelect)
                .testTag("barLabel_${indicator.name}"),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = indicator.title,
                style = MaterialTheme.typography.labelLarge,
                textAlign = TextAlign.Center
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = indicator.format(shownValue.toDouble()),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = color
                )
                Text(
                    text = "→",
                    color = arrowColor,
                    modifier = Modifier
                        .padding(start = 4.dp)
                        .rotate(arrowRotation)
                )
            }
        }

        Box(
            modifier = Modifier
                .width(44.dp)
                .height(TrackHeight)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .testTag("bar_${indicator.name}")
                .pointerInput(indicator) {
                    detectTapGestures { offset -> currentOnSet(1.0 - offset.y / size.height) }
                }
                .pointerInput(indicator) {
                    detectVerticalDragGestures { change, _ ->
                        currentOnSet(1.0 - change.position.y / size.height)
                        change.consume()
                    }
                },
            contentAlignment = Alignment.BottomCenter
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(fill.coerceIn(0f, 1f))
                    .background(color)
            )
        }
    }
}
