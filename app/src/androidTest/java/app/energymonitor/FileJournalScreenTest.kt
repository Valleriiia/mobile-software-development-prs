package app.energymonitor

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.energymonitor.ui.journal.FileJournalScreen
import app.energymonitor.ui.theme.EnergyMonitorTheme
import app.energymonitor.viewmodel.FileJournalViewModel
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FileJournalScreenTest {

    @get:Rule
    val compose = createComposeRule()

    @Before
    fun setUp() {
        val viewModel = FileJournalViewModel(MemoryJournalStore())
        compose.setContent {
            EnergyMonitorTheme { FileJournalScreen(viewModel = viewModel, onBack = {}) }
        }
    }

    private fun field(label: String) = compose.onNode(hasSetTextAction() and hasText(label))

    @Test
    fun emptyJournalExplainsWhatToDo() {
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Журнал порожній", substring = true).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("emptyHint").assertIsDisplayed()
    }

    @Test
    fun savingWithoutNameShowsValidationError() {
        compose.onNodeWithTag("journalSubmit").performClick()
        compose.onNodeWithText("Вкажіть назву станції").assertIsDisplayed()
    }

    @Test
    fun savedEntryAppearsInTheList() {
        field("Назва станції").performScrollTo().performTextInput("Тестовий щит №7")
        field("Струм, А").performScrollTo().performTextInput("12")
        compose.onNodeWithTag("journalSubmit").performScrollTo().performClick()

        compose.waitUntil(5_000) { compose.onAllNodesWithText("Тестовий щит №7").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Тестовий щит №7").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Запис додано", substring = true).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun demoDataFillsTheListAndChart() {
        compose.onNodeWithText("Демо-дані").performScrollTo().performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Записів", substring = true).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("dailyChart").performScrollTo().assertIsDisplayed()
    }
}
