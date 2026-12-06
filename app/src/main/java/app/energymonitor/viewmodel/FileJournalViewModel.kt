package app.energymonitor.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import app.energymonitor.data.files.JournalLoad
import app.energymonitor.data.files.JournalStore
import app.energymonitor.domain.DateRange
import app.energymonitor.domain.DayPoint
import app.energymonitor.domain.FileFormat
import app.energymonitor.domain.JournalAnalytics
import app.energymonitor.domain.JournalDemo
import app.energymonitor.domain.JournalEntry
import app.energymonitor.domain.JournalQuery
import app.energymonitor.domain.JournalRangeParser
import app.energymonitor.domain.JournalSort
import app.energymonitor.domain.JournalSummary
import app.energymonitor.domain.JournalTime
import app.energymonitor.domain.JournalValidator
import app.energymonitor.domain.MeterType
import app.energymonitor.domain.ParseIssue
import app.energymonitor.domain.PeriodPreset
import app.energymonitor.domain.TypeStat
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.TimeZone

/** Поля форми додавання запису. Числа лишаються текстом, доки користувач їх вводить. */
data class JournalForm(
    val label: String = "",
    val voltage: String = "230",
    val current: String = "",
    val powerFactor: String = "0.95",
    val type: MeterType = MeterType.SWITCHBOARD,
    val error: String? = null
)

data class JournalNotice(val text: String, val isError: Boolean)

data class FileJournalUiState(
    val format: FileFormat = FileFormat.CSV,
    val loading: Boolean = true,
    val fileSizeBytes: Long? = null,
    val total: Int = 0,
    val issues: List<ParseIssue> = emptyList(),
    val loadError: String? = null,
    /** null означає власний період, заданий датами. */
    val preset: PeriodPreset? = PeriodPreset.ALL,
    val fromText: String = "",
    val toText: String = "",
    val rangeError: String? = null,
    val types: Set<MeterType> = emptySet(),
    val sort: JournalSort = JournalSort.DATE,
    val descending: Boolean = true,
    val visible: List<JournalEntry> = emptyList(),
    val summary: JournalSummary? = null,
    val days: List<DayPoint> = emptyList(),
    val byType: List<TypeStat> = emptyList(),
    val form: JournalForm = JournalForm(),
    val saving: Boolean = false,
    val notice: JournalNotice? = null
)

/**
 * Файл читається один раз при відкритті, зміні формату чи після запису; вибірка
 * за періодом, типом і сортуванням щоразу обчислюється з уже завантаженого
 * списку. Тому перемикання фільтрів миттєве й не торкається диска, а підрахунки
 * для графіка йдуть поза головним потоком.
 */
class FileJournalViewModel(
    private val store: JournalStore,
    private val clock: () -> Long = System::currentTimeMillis,
    private val zone: TimeZone = TimeZone.getDefault(),
    private val computation: CoroutineDispatcher = Dispatchers.Default
) : ViewModel() {

    private data class Source(
        val format: FileFormat = FileFormat.CSV,
        val loading: Boolean = true,
        val entries: List<JournalEntry> = emptyList(),
        val issues: List<ParseIssue> = emptyList(),
        val sizeBytes: Long? = null,
        val loadError: String? = null
    )

    private data class Options(
        val preset: PeriodPreset? = PeriodPreset.ALL,
        val fromText: String = "",
        val toText: String = "",
        val customRange: DateRange = DateRange.ALL,
        val rangeError: String? = null,
        val types: Set<MeterType> = emptySet(),
        val sort: JournalSort = JournalSort.DATE,
        val descending: Boolean = true
    )

    private val source = MutableStateFlow(Source())
    private val options = MutableStateFlow(Options())
    private val form = MutableStateFlow(JournalForm())
    private val notice = MutableStateFlow<JournalNotice?>(null)
    private val saving = MutableStateFlow(false)

    private var loadJob: Job? = null

    val state: StateFlow<FileJournalUiState> = combine(source, options, form, notice, saving) { src, opt, formState, message, isSaving ->
        val range = opt.preset?.rangeAt(clock()) ?: opt.customRange
        val visible = JournalAnalytics.apply(src.entries, JournalQuery(range, opt.types, opt.sort, opt.descending))
        FileJournalUiState(
            format = src.format,
            loading = src.loading,
            fileSizeBytes = src.sizeBytes,
            total = src.entries.size,
            issues = src.issues,
            loadError = src.loadError,
            preset = opt.preset,
            fromText = opt.fromText,
            toText = opt.toText,
            rangeError = opt.rangeError,
            types = opt.types,
            sort = opt.sort,
            descending = opt.descending,
            visible = visible,
            summary = JournalAnalytics.summary(visible),
            days = JournalAnalytics.dailyPoints(visible, zone),
            byType = JournalAnalytics.byType(visible),
            form = formState,
            saving = isSaving,
            notice = message
        )
    }
        .flowOn(computation)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FileJournalUiState())

    init {
        reload()
    }

    fun reload() {
        loadJob?.cancel()
        loadJob = viewModelScope.launch { readFile() }
    }

    private suspend fun readFile() {
        val format = source.value.format
        source.update { it.copy(loading = true) }
        val next = when (val loaded = store.load(format)) {
            is JournalLoad.Loaded -> Source(
                format = format,
                loading = false,
                entries = loaded.result.entries,
                issues = loaded.result.issues,
                sizeBytes = loaded.sizeBytes
            )
            JournalLoad.Missing -> Source(format = format, loading = false)
            is JournalLoad.Failed -> Source(format = format, loading = false, loadError = loaded.message)
        }
        source.value = next
    }

    fun setFormat(format: FileFormat) {
        if (format == source.value.format) return
        source.update { it.copy(format = format) }
        notice.value = null
        reload()
    }

    fun setPreset(preset: PeriodPreset) = options.update {
        it.copy(preset = preset, rangeError = null)
    }

    /**
     * Власний період: текст розбирається при кожній зміні. Поки введення некоректне,
     * лишається останній коректний діапазон, а під полями видно причину.
     */
    fun setRangeText(fromText: String, toText: String) {
        val parsed = JournalRangeParser.parse(fromText, toText, zone)
        options.update {
            it.copy(
                preset = null,
                fromText = fromText,
                toText = toText,
                rangeError = parsed.error,
                customRange = if (parsed.error == null) parsed.range else it.customRange
            )
        }
    }

    fun toggleType(type: MeterType) = options.update {
        it.copy(types = if (type in it.types) it.types - type else it.types + type)
    }

    fun clearTypes() = options.update { it.copy(types = emptySet()) }

    fun setSort(sort: JournalSort) = options.update { it.copy(sort = sort) }

    fun toggleDirection() = options.update { it.copy(descending = !it.descending) }

    fun updateForm(transform: (JournalForm) -> JournalForm) = form.update { transform(it).copy(error = null) }

    fun addEntry() {
        val current = form.value
        val voltage = JournalValidator.parseNumber(current.voltage)
        val amperage = JournalValidator.parseNumber(current.current)
        val powerFactor = JournalValidator.parseNumber(current.powerFactor)
        val problem = when {
            current.label.isBlank() -> "Вкажіть назву станції"
            voltage == null -> "Напруга має бути числом"
            amperage == null -> "Струм має бути числом"
            powerFactor == null -> "cos(fi) має бути числом"
            else -> JournalValidator.check(current.label, voltage, amperage, powerFactor)
        }
        if (problem != null || voltage == null || amperage == null || powerFactor == null) {
            form.update { it.copy(error = problem ?: "Перевірте введені значення") }
            return
        }

        val entry = JournalEntry(
            label = current.label.trim(),
            timestampMillis = JournalTime.truncateToSecond(clock()),
            voltage = voltage,
            current = amperage,
            powerFactor = powerFactor,
            stationType = current.type
        )
        runFileAction {
            val format = source.value.format
            store.append(format, entry).fold(
                onSuccess = { count ->
                    form.update { it.copy(label = "", current = "", error = null) }
                    JournalNotice("Запис додано. Усього записів у файлі: $count", isError = false)
                },
                onFailure = { JournalNotice(it.message ?: "Не вдалося додати запис", isError = true) }
            )
        }
    }

    /** Демо-набір вантажиться лише в порожній журнал, щоб не змішуватися з введеними даними. */
    fun loadDemo() {
        val snapshot = source.value
        if (snapshot.entries.isNotEmpty() || snapshot.issues.isNotEmpty() || snapshot.loadError != null) return
        runFileAction {
            store.save(snapshot.format, JournalDemo.entries(clock(), zone)).fold(
                onSuccess = { JournalNotice("Демо-записи збережено у файл", isError = false) },
                onFailure = { JournalNotice(it.message ?: "Не вдалося записати файл", isError = true) }
            )
        }
    }

    fun deleteFile() = runFileAction {
        store.delete(source.value.format).fold(
            onSuccess = { existed ->
                JournalNotice(if (existed) "Файл видалено" else "Файлу не було", isError = false)
            },
            onFailure = { JournalNotice(it.message ?: "Не вдалося видалити файл", isError = true) }
        )
    }

    /** Переписує файл лише коректними записами: пошкоджені рядки видаляються назавжди. */
    fun repairFile() {
        val snapshot = source.value
        if (snapshot.issues.isEmpty()) return
        runFileAction {
            store.save(snapshot.format, snapshot.entries).fold(
                onSuccess = { JournalNotice("Видалено пошкоджених рядків: ${snapshot.issues.size}", isError = false) },
                onFailure = { JournalNotice(it.message ?: "Не вдалося записати файл", isError = true) }
            )
        }
    }

    fun dismissNotice() {
        notice.value = null
    }

    /** Виконує дію з файлом, а потім перечитує його, щоб екран показував те, що справді на диску. */
    private fun runFileAction(action: suspend () -> JournalNotice) {
        if (saving.value) return
        viewModelScope.launch {
            saving.value = true
            try {
                notice.value = action()
                readFile()
            } finally {
                saving.value = false
            }
        }
    }
}

class FileJournalViewModelFactory(private val store: JournalStore) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = FileJournalViewModel(store) as T
}
