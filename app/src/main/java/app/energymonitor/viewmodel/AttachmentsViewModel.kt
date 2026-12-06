package app.energymonitor.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import app.energymonitor.data.MetersRepository
import app.energymonitor.data.error.ErrorHandler
import app.energymonitor.data.files.AttachmentStore
import app.energymonitor.data.files.ImportResult
import app.energymonitor.data.files.IncomingFile
import app.energymonitor.data.files.RenameResult
import app.energymonitor.domain.Attachment
import app.energymonitor.domain.AttachmentGallery
import app.energymonitor.domain.AttachmentKind
import app.energymonitor.domain.AttachmentQuery
import app.energymonitor.domain.AttachmentSort
import app.energymonitor.domain.AttachmentSummary
import app.energymonitor.domain.Meter
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

data class AttachmentsUiState(
    val metersLoading: Boolean = true,
    val meters: List<Meter> = emptyList(),
    val metersError: String? = null,
    val selectedMeterId: String? = null,
    val loading: Boolean = false,
    val importing: Boolean = false,
    val visible: List<Attachment> = emptyList(),
    val summary: AttachmentSummary = AttachmentGallery.summary(emptyList()),
    val query: AttachmentQuery = AttachmentQuery(),
    val gridMode: Boolean = true,
    val notice: String? = null
) {
    val selectedMeter: Meter? get() = meters.firstOrNull { it.id == selectedMeterId }
}

/**
 * Екран працює з одним вибраним об'єктом: файли читаються зі сховища при виборі
 * об'єкта й після кожної зміни, а фільтр і сортування застосовуються до вже
 * завантаженого списку без звернення до диска.
 */
class AttachmentsViewModel(
    private val store: AttachmentStore,
    private val meters: MetersRepository
) : ViewModel() {

    private data class Source(
        val metersLoading: Boolean = true,
        val meters: List<Meter> = emptyList(),
        val metersError: String? = null,
        val selectedMeterId: String? = null,
        val loading: Boolean = false,
        val importing: Boolean = false,
        val items: List<Attachment> = emptyList()
    )

    private val source = MutableStateFlow(Source())
    private val query = MutableStateFlow(AttachmentQuery())
    private val gridMode = MutableStateFlow(true)
    private val notice = MutableStateFlow<String?>(null)

    private var listJob: Job? = null

    val state: StateFlow<AttachmentsUiState> = combine(source, query, gridMode, notice) { src, q, grid, message ->
        AttachmentsUiState(
            metersLoading = src.metersLoading,
            meters = src.meters,
            metersError = src.metersError,
            selectedMeterId = src.selectedMeterId,
            loading = src.loading,
            importing = src.importing,
            visible = AttachmentGallery.apply(src.items, q),
            summary = AttachmentGallery.summary(src.items),
            query = q,
            gridMode = grid,
            notice = message
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AttachmentsUiState())

    init {
        loadMeters()
    }

    fun loadMeters(force: Boolean = false) {
        viewModelScope.launch {
            source.update { it.copy(metersLoading = true, metersError = null) }
            meters.load(force).fold(
                onSuccess = { snapshot ->
                    source.update { it.copy(metersLoading = false, meters = snapshot.meters) }
                    // Без явного вибору відкривається перший об'єкт: порожній екран нічого б не показував.
                    if (source.value.selectedMeterId == null) snapshot.meters.firstOrNull()?.let { selectMeter(it.id) }
                },
                onFailure = { error ->
                    source.update { it.copy(metersLoading = false, metersError = ErrorHandler.userMessage(error)) }
                }
            )
        }
    }

    fun selectMeter(meterId: String) {
        source.update { it.copy(selectedMeterId = meterId, loading = true, items = emptyList()) }
        refresh(meterId)
    }

    private fun refresh(meterId: String) {
        listJob?.cancel()
        listJob = viewModelScope.launch {
            val items = store.list(meterId)
            // Відповідь для об'єкта, який користувач уже змінив, ігнорується.
            source.update { if (it.selectedMeterId == meterId) it.copy(loading = false, items = items) else it }
        }
    }

    /** Додає вибрані файли до поточного об'єкта по черзі й підсумовує результат одним повідомленням. */
    fun import(files: List<IncomingFile>) {
        val meterId = source.value.selectedMeterId ?: return
        if (files.isEmpty() || source.value.importing) return
        viewModelScope.launch {
            source.update { it.copy(importing = true) }
            val results = files.map { store.import(meterId, it) }
            val added = results.count { it is ImportResult.Added }
            val rejected = results.filterIsInstance<ImportResult.Rejected>()
            notice.value = importSummary(added, rejected)
            source.update { it.copy(importing = false) }
            refresh(meterId)
        }
    }

    private fun importSummary(added: Int, rejected: List<ImportResult.Rejected>): String {
        val parts = mutableListOf<String>()
        if (added > 0) parts += "Додано файлів: $added"
        if (rejected.isNotEmpty()) {
            val reasons = rejected.take(3).joinToString("; ") { "${it.fileName}: ${it.reason}" }
            val more = if (rejected.size > 3) " (і ще ${rejected.size - 3})" else ""
            parts += "Відхилено: $reasons$more"
        }
        return parts.joinToString(". ")
    }

    /** Повертає текст помилки або null, якщо назву змінено. */
    suspend fun rename(id: String, newName: String): String? =
        when (val result = store.rename(id, newName)) {
            is RenameResult.Renamed -> {
                source.update { src -> src.copy(items = src.items.map { if (it.id == id) result.attachment else it }) }
                null
            }
            is RenameResult.Invalid -> result.reason
            RenameResult.NotFound -> "Файл уже видалено"
        }

    fun delete(id: String) {
        val meterId = source.value.selectedMeterId ?: return
        viewModelScope.launch {
            val existed = store.delete(id)
            notice.value = if (existed) "Файл видалено" else "Не вдалося видалити файл"
            refresh(meterId)
        }
    }

    fun fileOf(attachment: Attachment): File = store.fileOf(attachment)

    fun setKind(kind: AttachmentKind?) = query.update { it.copy(kind = kind) }

    fun setSort(sort: AttachmentSort) = query.update { it.copy(sort = sort) }

    fun toggleDirection() = query.update { it.copy(descending = !it.descending) }

    fun setGridMode(grid: Boolean) {
        gridMode.value = grid
    }

    fun showNotice(message: String) {
        notice.value = message
    }

    fun dismissNotice() {
        notice.value = null
    }
}

class AttachmentsViewModelFactory(
    private val store: AttachmentStore,
    private val meters: MetersRepository
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = AttachmentsViewModel(store, meters) as T
}
