package app.energymonitor.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.energymonitor.domain.DialConfig
import app.energymonitor.domain.MotionState
import app.energymonitor.domain.VibrationLevel
import app.energymonitor.domain.fmt
import app.energymonitor.ui.theme.LoadNormal
import app.energymonitor.ui.theme.LoadOverload
import app.energymonitor.ui.theme.LoadWarning

/**
 * Компонент для одночасного відображення акселерометра й гіроскопа: два індикатори
 * вектора з налаштовуваними масштабом та кольором і оцінка вібрації за модулем прискорення.
 */
@Composable
fun MotionSensorsPanel(state: MotionState, config: DialConfig, modifier: Modifier = Modifier) {
    val vibrationColor = when (state.vibration) {
        VibrationLevel.NORMAL -> LoadNormal
        VibrationLevel.ELEVATED -> LoadWarning
        VibrationLevel.HIGH -> LoadOverload
    }

    Card(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                VectorDial(
                    vector = state.acceleration,
                    scale = config.accelerationScale,
                    unit = "м/с²",
                    title = "Акселерометр",
                    color = Color(config.accelerationColor.argb),
                    showGrid = config.showGrid,
                    modifier = Modifier.weight(1f)
                )
                VectorDial(
                    vector = state.rotation,
                    scale = config.rotationScale,
                    unit = "рад/с",
                    title = "Гіроскоп",
                    color = Color(config.rotationColor.argb),
                    showGrid = config.showGrid,
                    modifier = Modifier.weight(1f)
                )
            }
            Text(
                text = "Вібрація: ${state.vibrationRms.fmt(2)} м/с² · ${state.vibration.title}",
                style = MaterialTheme.typography.titleSmall,
                color = vibrationColor
            )
            if (state.simulated) {
                Text(
                    text = "Сенсор недоступний на цьому пристрої, показано імітацію",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
