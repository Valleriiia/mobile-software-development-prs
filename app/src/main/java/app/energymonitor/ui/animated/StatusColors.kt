package app.energymonitor.ui.animated

import androidx.compose.ui.graphics.Color
import app.energymonitor.domain.IndicatorStatus
import app.energymonitor.domain.Trend
import app.energymonitor.ui.theme.LoadNormal
import app.energymonitor.ui.theme.LoadOverload
import app.energymonitor.ui.theme.LoadWarning

/** Світлофор станів: однаковий на шкалах, стрілці, вказівнику й підписах. */
fun IndicatorStatus.color(): Color = when (this) {
    IndicatorStatus.NORMAL -> LoadNormal
    IndicatorStatus.WARNING -> LoadWarning
    IndicatorStatus.CRITICAL -> LoadOverload
}

/** Кут повороту стрілки "→": вгору при зростанні, вниз при спаданні. */
fun Trend.arrowRotation(): Float = when (this) {
    Trend.RISING -> -45f
    Trend.FALLING -> 45f
    Trend.STEADY -> 0f
}
