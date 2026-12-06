package app.energymonitor

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.energymonitor.data.resources.ResourceMonitor
import app.energymonitor.data.settings.ThemeSettings
import app.energymonitor.domain.ThemeMode
import app.energymonitor.ui.resources.ResourceMonitorScreen
import app.energymonitor.ui.theme.EnergyMonitorTheme
import app.energymonitor.viewmodel.ResourceMonitorViewModel
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ResourceMonitorScreenTest {

    @get:Rule
    val compose = createComposeRule()

    private val prefs = MemoryThemePreferences()

    @Before
    fun setUp() {
        val viewModel = ResourceMonitorViewModel(
            monitor = ResourceMonitor(ConstantResourceProbe()),
            theme = ThemeSettings(prefs),
            loadGenerator = IdleLoadGenerator(),
            workers = 1
        )
        compose.setContent {
            EnergyMonitorTheme { ResourceMonitorScreen(viewModel = viewModel, onBack = {}) }
        }
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("resource_MEMORY").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun allResourceCardsAreShown() {
        listOf("CPU", "MEMORY", "BATTERY", "NETWORK", "STORAGE").forEach { type ->
            compose.onNodeWithTag("resource_$type").performScrollTo().assertIsDisplayed()
        }
    }

    @Test
    fun tappingACardExpandsItsHistory() {
        compose.onNodeWithTag("resource_MEMORY").performScrollTo().performClick()
        compose.onNodeWithText("За останні", substring = true).assertIsDisplayed()

        compose.onNodeWithTag("resource_MEMORY").performClick()
        compose.waitUntil(3_000) { compose.onAllNodesWithText("За останні", substring = true).fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun pauseStopsUpdatesAndResumeRestoresThem() {
        compose.onNodeWithTag("pauseButton").performClick()
        compose.onNodeWithText("Оновлення призупинено").assertIsDisplayed()

        compose.onNodeWithTag("pauseButton").performClick()
        compose.onNodeWithText("Вимірювань", substring = true).assertIsDisplayed()
    }

    @Test
    fun chosenThemeIsSaved() {
        compose.onNodeWithText("Темна").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(ThemeMode.DARK, prefs.stored)
    }

    @Test
    fun stressTestCanBeStartedAndStopped() {
        compose.onNodeWithTag("stressStart").performScrollTo().performClick()
        compose.onNodeWithText("Залишилось", substring = true).assertIsDisplayed()

        compose.onNodeWithTag("stressStop").performClick()
        compose.waitUntil(3_000) { compose.onAllNodesWithTag("stressStart").fetchSemanticsNodes().isNotEmpty() }
    }
}
