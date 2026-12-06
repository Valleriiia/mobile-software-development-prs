package app.energymonitor.ui.animated

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.energymonitor.domain.Indicator
import app.energymonitor.domain.IndicatorStatus
import app.energymonitor.domain.fmt
import app.energymonitor.ui.nav.ScreenHeader
import app.energymonitor.viewmodel.AnimatedDashboardViewModel

/**
 * Панель, у якій змінюється все разом: потужність, струм, напруга й cos φ
 * пов'язані формулою, тому зміна однієї шкали рухає дугу, смугу завантаження,
 * кольори й стрілки трендів решти показників. Джерело змін або датчики
 * (живий режим), або палець користувача.
 */
@Composable
fun AnimatedDashboardScreen(
    viewModel: AnimatedDashboardViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.state.collectAsState()
    val power = state.value(Indicator.POWER)
    val powerStatus = state.status(Indicator.POWER)

    // Анімація зникання триває, коли вибір уже знято, тож картка запам'ятовує
    // останній показник і не порожніє посеред згортання.
    var lastSelected by remember { mutableStateOf(Indicator.POWER) }
    LaunchedEffect(state.selected) { state.selected?.let { lastSelected = it } }
    val detailsIndicator = state.selected ?: lastSelected

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ScreenHeader(title = "Анімований дашборд", onBack = onBack)

        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(
                checked = state.live,
                onCheckedChange = viewModel::setLive,
                modifier = Modifier.testTag("liveSwitch")
            )
            Text(
                text = if (state.live) "Живі дані з датчиків" else "Ручне керування шкалами",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier
                    .padding(start = 12.dp)
                    .weight(1f)
            )
            OutlinedButton(onClick = viewModel::reset) { Text("Скинути") }
        }
        state.error?.let { message ->
            Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PowerGauge(powerKw = power, status = powerStatus, loadPercent = state.params.loadPercent)
                LoadBar(loadPercent = state.params.loadPercent, status = powerStatus)
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Indicator.values().forEach { indicator ->
                IndicatorBar(
                    indicator = indicator,
                    value = state.value(indicator),
                    status = state.status(indicator),
                    trend = state.trend(indicator),
                    selected = state.selected == indicator,
                    onSetFraction = { viewModel.setByFraction(indicator, it) },
                    onSelect = { viewModel.select(indicator) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
        Text(
            text = "Торкніться шкали або проведіть по ній, щоб змінити значення; торкніться назви, щоб побачити подробиці",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        AnimatedVisibility(visible = state.selected != null) {
            IndicatorDetails(indicator = detailsIndicator, state = state)
        }
    }
}

/**
 * Смуга завантаження відносно договірної потужності. Заливка обмежена шириною
 * смуги, а перевищення 100 % показано текстом, інакше смуга виходила б за картку.
 */
@Composable
private fun LoadBar(loadPercent: Double, status: IndicatorStatus, modifier: Modifier = Modifier) {
    val fill by animateFloatAsState(
        targetValue = (loadPercent / 100.0).coerceIn(0.0, 1.0).toFloat(),
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessLow),
        label = "loadFill"
    )
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(10.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(fill)
                    .background(status.color())
            )
        }
        Text(
            text = if (loadPercent > 100.0) {
                "Перевищення договірної потужності на ${(loadPercent - 100.0).fmt(0)} %"
            } else {
                "Завантаження ${loadPercent.fmt(0)} % від договірної потужності"
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
