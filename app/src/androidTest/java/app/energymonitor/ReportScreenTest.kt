package app.energymonitor

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.energymonitor.domain.ReadingRecord
import app.energymonitor.ui.report.ReportScreen
import app.energymonitor.ui.theme.EnergyMonitorTheme
import app.energymonitor.viewmodel.ReportViewModel
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReportScreenTest {

    @get:Rule
    val compose = createComposeRule()

    private val store = MemoryReportStore()

    @Before
    fun setUp() {
        val now = System.currentTimeMillis()
        val viewModel = ReportViewModel(
            readings = repositoryOf(ReadingRecord(1, "Серверна", now - 1_000, 230.0, 10.0, 0.9)),
            writer = SlowReportWriter(store, pages = 3, pageDelayMillis = 400),
            store = store
        )
        compose.setContent {
            EnergyMonitorTheme { ReportScreen(viewModel = viewModel, onBack = {}) }
        }
    }

    private fun waitForText(text: String, timeoutMillis: Long = 10_000) =
        compose.waitUntil(timeoutMillis) { compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun screenStartsWithoutReports() {
        compose.onNodeWithTag("noReports").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("generateReport").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun generationShowsProgressAndThenTheSavedReport() {
        compose.onNodeWithTag("generateReport").performScrollTo().performClick()

        waitForText("Сторінка")
        compose.onNodeWithTag("cancelReport").performScrollTo().assertIsDisplayed()

        waitForText("Звіт збережено")
        compose.onNodeWithText("Відкрити").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Поділитися").assertIsDisplayed()
    }

    @Test
    fun cancelStopsGenerationWithoutCreatingAReport() {
        compose.onNodeWithTag("generateReport").performScrollTo().performClick()
        waitForText("Готуємо дані", timeoutMillis = 3_000)
        compose.onNodeWithTag("cancelReport").performScrollTo().performClick()

        waitForText("скасовано")
        compose.onNodeWithTag("noReports").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun deletingTheLastSectionBlocksGeneration() {
        val sections = listOf("Ключові показники", "Таблиця показників", "Споживання за період", "Розподіл за точками", "Висновки")
        sections.forEach { compose.onNodeWithText(it).performScrollTo().performClick() }
        compose.onNodeWithTag("generateReport").performScrollTo().performClick()

        waitForText("Виберіть хоча б один розділ")
    }
}
