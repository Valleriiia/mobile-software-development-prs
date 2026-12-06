package app.energymonitor

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.energymonitor.ui.menu.MainMenuScreen
import app.energymonitor.ui.nav.Routes
import app.energymonitor.ui.theme.EnergyMonitorTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MainMenuScreenTest {

    @get:Rule
    val compose = createComposeRule()

    private val routes = mutableListOf<String>()

    private fun show(canAdd: Boolean = true, canViewLog: Boolean = false) {
        compose.setContent {
            EnergyMonitorTheme {
                MainMenuScreen(onNavigate = { routes += it }, canAddReadings = canAdd, canViewErrorLog = canViewLog)
            }
        }
    }

    @Test
    fun menuItemsOpenTheirScreens() {
        show()
        val expected = listOf(
            "Анімований дашборд" to Routes.ANIMATED,
            "Журнал у файлі" to Routes.JOURNAL,
            "Фото та документи" to Routes.ATTACHMENTS,
            "PDF-звіти" to Routes.REPORTS,
            "Ресурси пристрою" to Routes.RESOURCES
        )
        expected.forEach { (title, _) ->
            compose.onNodeWithText(title).performScrollTo().performClick()
        }
        assertEquals(expected.map { it.second }, routes)
    }

    @Test
    fun itemsAreHiddenWithoutPermission() {
        show(canAdd = false, canViewLog = false)
        compose.onNodeWithText("Додати показник").assertDoesNotExist()
        compose.onNodeWithText("Журнал помилок мережі").assertDoesNotExist()
    }
}
