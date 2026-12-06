package app.energymonitor

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.percentOffset
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.energymonitor.data.live.MeterSensors
import app.energymonitor.domain.Indicator
import app.energymonitor.ui.animated.AnimatedDashboardScreen
import app.energymonitor.ui.theme.EnergyMonitorTheme
import app.energymonitor.viewmodel.AnimatedDashboardViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AnimatedDashboardScreenTest {

    @get:Rule
    val compose = createComposeRule()

    private class SteadySensors : MeterSensors {
        override fun voltage(): Flow<Double> = flowOf(236.0)
        override fun current(): Flow<Double> = flowOf(8.0)
        override fun powerFactor(): Flow<Double> = flowOf(0.9)
    }

    private lateinit var viewModel: AnimatedDashboardViewModel

    @Before
    fun setUp() {
        viewModel = AnimatedDashboardViewModel(SteadySensors())
        compose.setContent {
            EnergyMonitorTheme { AnimatedDashboardScreen(viewModel = viewModel, onBack = {}) }
        }
    }

    @Test
    fun allFourIndicatorsAreShown() {
        Indicator.values().forEach { indicator ->
            compose.onNodeWithTag("bar_${indicator.name}").performScrollTo().assertIsDisplayed()
        }
    }

    @Test
    fun tappingTheLabelOpensAndClosesDetails() {
        compose.onNodeWithTag("barLabel_POWER").performScrollTo().performClick()
        compose.onNodeWithTag("details_POWER").assertIsDisplayed()
        compose.onNodeWithText("Останні 1 значень", substring = true).assertIsDisplayed()

        compose.onNodeWithTag("barLabel_POWER").performClick()
        compose.waitUntil(3_000) { viewModel.state.value.selected == null }
        assertEquals(null, viewModel.state.value.selected)
    }

    @Test
    fun touchingTheScaleSetsTheValueAndPausesLiveMode() {
        compose.onNodeWithTag("bar_CURRENT").performScrollTo().performTouchInput { click(percentOffset(0.5f, 0.1f)) }
        compose.waitForIdle()

        assertTrue(viewModel.state.value.value(Indicator.CURRENT) > 30.0)
        assertFalse(viewModel.state.value.live)
    }

    @Test
    fun liveSwitchTakesValuesFromSensors() {
        compose.onNodeWithTag("liveSwitch").performScrollTo().performClick()
        compose.waitUntil(3_000) { viewModel.state.value.params.voltage == 236.0 }

        compose.onNodeWithTag("liveSwitch").assertIsOn()
        assertEquals(8.0, viewModel.state.value.params.current, 0.0)
    }

    @Test
    fun resetRestoresDefaultValues() {
        compose.onNodeWithTag("bar_VOLTAGE").performScrollTo().performTouchInput { click(percentOffset(0.5f, 0.1f)) }
        compose.onNodeWithText("Скинути").performScrollTo().performClick()
        compose.waitForIdle()

        assertEquals(230.0, viewModel.state.value.params.voltage, 0.0)
    }
}
