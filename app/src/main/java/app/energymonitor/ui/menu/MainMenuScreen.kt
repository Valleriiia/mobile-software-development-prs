package app.energymonitor.ui.menu

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.energymonitor.domain.ConsumptionSimulator
import app.energymonitor.ui.nav.Routes

/**
 * Головне меню: стартовий екран навігаційного графа. Складається з картки
 * стану системи і кнопок переходу на інші екрани. Сам екран нічого не знає
 * про NavController: він лише викликає onNavigate(route), а що саме
 * відбудеться, вирішує граф у MainActivity.
 *
 * @param onNavigate callback, якому передається маршрут з Routes
 * @param canAddReadings чи показувати пункт додавання показників (залежить від ролі)
 * @param canViewErrorLog чи показувати пункт журналу мережевих помилок (лише адміністратор)
 */
@Composable
fun MainMenuScreen(
    onNavigate: (route: String) -> Unit,
    modifier: Modifier = Modifier,
    canAddReadings: Boolean = true,
    canViewErrorLog: Boolean = false
) {
    // remember без ключів: показання генерується один раз за відкриття екрана,
    // а не при кожній рекомпозиції
    val reading = remember { ConsumptionSimulator.randomReading() }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        // На планшетах (ширше 600dp) обмежуємо ширину контенту,
        // щоб кнопки не розтягувалися на весь екран
        val contentWidth = if (maxWidth > 600.dp) 480.dp else maxWidth

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(modifier = Modifier.widthIn(max = contentWidth)) {
                Text(
                    text = "Система моніторингу енергоспоживання",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.height(16.dp))

                SystemStatusCard(reading = reading)

                Spacer(modifier = Modifier.height(24.dp))

                MenuButton("Моніторинг", onClick = { onNavigate(Routes.MONITOR) })
                MenuButton("Розрахунок", onClick = { onNavigate(Routes.CALCULATOR) })
                MenuButton("Панель", onClick = { onNavigate(Routes.DASHBOARD) })
                MenuButton("Моніторинг наживо (Flow)", onClick = { onNavigate(Routes.LIVE) })
                MenuButton("Панель сенсорів", onClick = { onNavigate(Routes.SENSORS) })
                MenuButton("Сповіщення", onClick = { onNavigate(Routes.ALERTS) })
                MenuButton("Графіки споживання", onClick = { onNavigate(Routes.CHARTS) })
                MenuButton("Рух і вібрація", onClick = { onNavigate(Routes.MOTION) })
                MenuButton("Анімований дашборд", onClick = { onNavigate(Routes.ANIMATED) })
                MenuButton("Журнал у файлі", onClick = { onNavigate(Routes.JOURNAL) })
                MenuButton("Фото та документи", onClick = { onNavigate(Routes.ATTACHMENTS) })
                MenuButton("PDF-звіти", onClick = { onNavigate(Routes.REPORTS) })
                MenuButton("Ресурси пристрою", onClick = { onNavigate(Routes.RESOURCES) })
                if (canAddReadings) {
                    MenuButton("Додати показник", onClick = { onNavigate(Routes.ADD_READING) })
                }
                MenuButton("Історія показників", onClick = { onNavigate(Routes.READINGS_LIST) })
                MenuButton("Точки обліку: список і мапа", onClick = { onNavigate(Routes.METERS) })
                if (canViewErrorLog) {
                    MenuButton("Журнал помилок мережі", onClick = { onNavigate(Routes.ERROR_LOG) })
                }
                MenuButton("Профіль", onClick = { onNavigate(Routes.profile("menu")) })
            }
        }
    }
}