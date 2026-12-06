package app.energymonitor.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import app.energymonitor.data.ReadingsRepository
import app.energymonitor.data.pdf.ReportFile
import app.energymonitor.data.pdf.ReportStore
import app.energymonitor.data.pdf.ReportWriter
import app.energymonitor.domain.ChartRange
import app.energymonitor.domain.EnergyHistory
import app.energymonitor.domain.ReportBuilder
import app.energymonitor.domain.ReportRequest
import app.energymonitor.domain.ReportSection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.TimeZone

sealed interface ReportProgress {
    data object Idle : ReportProgress

    /** Читання даних і складання змісту. */
    data object Preparing : ReportProgress

    data class Rendering(val done: Int, val total: Int) : ReportProgress {
        val fraction: Float get() = if (total == 0) 0f else done.toFloat() / total
    }
}

data class ReportMessage(val text: String, val isError: Boolean)

data class ReportForm(
    val title: String = "Звіт про енергоспоживання",
    val author: String = "",
    val notes: String = "",
    val range: ChartRange = ChartRange.DAY,
    val objectLabel: String? = null,
    val sections: Set<ReportSection> = ReportSection.values().toSet()
)

data class ReportUiState(
    val form: ReportForm = ReportForm(),
    val availableLabels: List<String> = emptyList(),
    val progress: ReportProgress = ReportProgress.Idle,
    val reports: List<ReportFile> = emptyList(),
    val message: ReportMessage? = null
) {
    val isRunning: Boolean get() = progress != ReportProgress.Idle
}

/**
 * Формування звіту виконується у фоні: зміст збирається на [computation],
 * розкладка й малювання PDF теж поза головним потоком, а екран бачить лише
 * прогрес за сторінками. Поки триває генерація, нову не запустити, а активну
 * можна скасувати: writer при цьому прибирає недописаний файл.
 */
class ReportViewModel(
    private val readings: ReadingsRepository,
    private val writer: ReportWriter,
    private val store: ReportStore,
    private val clock: () -> Long = System::currentTimeMillis,
    private val zone: TimeZone = TimeZone.getDefault(),
    private val computation: CoroutineDispatcher = Dispatchers.Default
) : ViewModel() {

    private val form = MutableStateFlow(ReportForm())
    private val labels = MutableStateFlow<List<String>>(emptyList())
    private val progress = MutableStateFlow<ReportProgress>(ReportProgress.Idle)
    private val reports = MutableStateFlow<List<ReportFile>>(emptyList())
    private val message = MutableStateFlow<ReportMessage?>(null)

    private var generation: Job? = null

    val state: StateFlow<ReportUiState> = combine(form, labels, progress, reports, message) { f, l, p, r, m ->
        ReportUiState(f, l, p, r, m)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ReportUiState())

    init {
        viewModelScope.launch {
            readings.observeAll().collect { records ->
                labels.value = records.map { it.label }.distinct().sorted()
                // Об'єкт, якого вже немає в базі, не лишається вибраним: звіт за ним був би порожнім.
                form.update { current ->
                    if (current.objectLabel != null && current.objectLabel !in labels.value) current.copy(objectLabel = null) else current
                }
            }
        }
        refreshReports()
    }

    fun update(transform: (ReportForm) -> ReportForm) = form.update(transform)

    fun toggleSection(section: ReportSection) = form.update {
        it.copy(sections = if (section in it.sections) it.sections - section else it.sections + section)
    }

    fun generate() {
        if (generation?.isActive == true) return
        val current = form.value
        if (current.sections.isEmpty()) {
            message.value = ReportMessage("Виберіть хоча б один розділ звіту", isError = true)
            return
        }
        message.value = null
        generation = viewModelScope.launch {
            progress.value = ReportProgress.Preparing
            try {
                val now = clock()
                val request = ReportRequest(
                    title = current.title,
                    author = current.author,
                    objectLabel = current.objectLabel,
                    range = current.range,
                    sections = current.sections,
                    notes = current.notes
                )
                val document = withContext(computation) {
                    val records = readings.currentRecords()
                    val series = EnergyHistory.series(request.range, now, liveKw = null, zone = zone)
                    ReportBuilder.build(request, records, series, now, zone)
                }
                val file = writer.write(document, ReportBuilder.fileName(request.title, now, zone)) { done, total ->
                    progress.value = ReportProgress.Rendering(done, total)
                }
                message.value = ReportMessage("Звіт збережено: ${file.name}", isError = false)
                reports.value = store.list()
            } catch (e: CancellationException) {
                message.value = ReportMessage("Формування звіту скасовано", isError = false)
                throw e
            } catch (e: Exception) {
                message.value = ReportMessage("Не вдалося створити PDF: ${e.message ?: "невідома помилка"}", isError = true)
            } finally {
                progress.value = ReportProgress.Idle
            }
        }
    }

    fun cancel() {
        generation?.cancel()
    }

    fun delete(name: String) {
        viewModelScope.launch {
            val removed = store.delete(name)
            message.value = if (removed) ReportMessage("Звіт видалено", isError = false)
            else ReportMessage("Не вдалося видалити файл", isError = true)
            reports.value = store.list()
        }
    }

    fun refreshReports() {
        viewModelScope.launch { reports.value = store.list() }
    }

    fun showMessage(text: String, isError: Boolean) {
        message.value = ReportMessage(text, isError)
    }

    fun dismissMessage() {
        message.value = null
    }
}

class ReportViewModelFactory(
    private val readings: ReadingsRepository,
    private val writer: ReportWriter,
    private val store: ReportStore
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = ReportViewModel(readings, writer, store) as T
}
