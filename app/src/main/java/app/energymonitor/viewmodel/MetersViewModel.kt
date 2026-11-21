package app.energymonitor.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import app.energymonitor.data.MetersRepository
import app.energymonitor.data.MetersSnapshot
import app.energymonitor.data.ReadingsRepository
import app.energymonitor.data.error.AppError
import app.energymonitor.data.error.ErrorHandler
import app.energymonitor.data.location.LocationTracker
import app.energymonitor.domain.FleetSummary
import app.energymonitor.domain.GeoPoint
import app.energymonitor.domain.LocationState
import app.energymonitor.domain.LoadLevel
import app.energymonitor.domain.MeterAnalytics
import app.energymonitor.domain.MeterCardData
import app.energymonitor.domain.MeterFilter
import app.energymonitor.domain.MeterQuery
import app.energymonitor.domain.MeterSortKey
import app.energymonitor.domain.MeterStatus
import app.energymonitor.domain.MeterType
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.ceil

data class MetersUiState(
    val cards: List<MeterCardData> = emptyList(),
    val totalCount: Int = 0,
    val summary: FleetSummary = FleetSummary.EMPTY,
    val isLoading: Boolean = false,
    val message: String? = null,
    val isStale: Boolean = false,
    val selectedId: String? = null,
    /** Текст у полі пошуку (застосовується з затримкою, а в полі видно одразу). */
    val searchInput: String = "",
    val query: MeterQuery = MeterQuery(),
    val buildings: List<String> = emptyList(),
    /** Верхня межа слайдера потужності, кВт (округлена вгору найбільша потужність). */
    val powerBoundKw: Double = 1.0,
    /** Позначені прапорцями точки та їхній підсумок. */
    val checkedIds: Set<String> = emptySet(),
    val checkedSummary: FleetSummary? = null,
    val location: LocationState = LocationState.PermissionDenied
) {
    /** Позиція користувача, якщо вона вже визначена. */
    val userPoint: GeoPoint? get() = (location as? LocationState.Fix)?.point
}

/**
 * Збирає екран із двох незалежних джерел: довідник точок обліку з REST API
 * та показники з Room. Картки перераховуються автоматично, коли змінюється
 * будь-яке з них або умови відбору.
 *
 * Конвеєр: allCards -> (запит + пошук із debounce) -> MeterFilter.apply -> стан екрана.
 */
@OptIn(FlowPreview::class)
class MetersViewModel(
    private val metersRepository: MetersRepository,
    private val readingsRepository: ReadingsRepository,
    private val locationTracker: LocationTracker,
    private val messenger: AppMessenger
) : ViewModel() {

    private val snapshot = MutableStateFlow<MetersSnapshot?>(null)

    /** Усі умови, крім тексту пошуку: той проходить через debounce окремо. */
    private val _query = MutableStateFlow(MeterQuery())
    private val _searchInput = MutableStateFlow("")

    /** Єдине джерело правди про вибір: і список, і мапа лише читають це значення. */
    private val _selectedId = MutableStateFlow<String?>(null)
    private val _checkedIds = MutableStateFlow<Set<String>>(emptySet())

    private val _isLoading = MutableStateFlow(false)
    private val _message = MutableStateFlow<String?>(null)

    /** Чи надано дозвіл на геолокацію; значення приходить із системного діалогу на екрані. */
    private val _permissionGranted = MutableStateFlow(false)

    /**
     * Позиція користувача. WhileSubscribed: GPS вмикається, коли екран відкрито,
     * і вимикається через 5 с після виходу з нього.
     */
    val locationState: StateFlow<LocationState> = locationTracker.track(_permissionGranted)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LocationState.PermissionDenied)

    private val userPoint: Flow<GeoPoint?> = locationState
        .map { (it as? LocationState.Fix)?.point }
        .distinctUntilChanged()

    private class Flags(
        val loading: Boolean,
        val message: String?,
        val selectedId: String?,
        val location: LocationState
    )

    /** Службові прапорці екрана зібрано в один потік, щоб не перевищити ліміт combine. */
    private val status = combine(_isLoading, _message, _selectedId, locationState) { loading, message, selected, location ->
        Flags(loading, message, selected, location)
    }

    /** Картки з відстанню до користувача: перераховуються і при нових даних, і при новій позиції. */
    private val allCards: Flow<List<MeterCardData>> =
        combine(snapshot, readingsRepository.observeAll(), userPoint) { snap, readings, user ->
            if (snap == null) emptyList()
            else MeterAnalytics.withDistances(MeterAnalytics.buildCards(snap.meters, readings, snap.tariffs), user)
        }

    /**
     * Текст пошуку застосовується через 300 мс після останнього символу, щоб
     * список не перераховувався на кожну літеру. Очищення поля діє одразу.
     */
    private val appliedText: Flow<String> = _searchInput
        .debounce { text -> if (text.isEmpty()) 0L else SEARCH_DEBOUNCE_MILLIS }
        .distinctUntilChanged()

    private val effectiveQuery: Flow<MeterQuery> =
        combine(_query, appliedText) { query, text -> query.copy(text = text) }

    private val filtered: Flow<Pair<List<MeterCardData>, List<MeterCardData>>> =
        combine(allCards, effectiveQuery) { all, query -> all to MeterFilter.apply(all, query) }

    val state: StateFlow<MetersUiState> =
        combine(filtered, _query, _searchInput, _checkedIds, status) { (all, visible), query, input, checked, flags ->
            val loading = flags.loading
            val message = flags.message
            val selected = flags.selectedId
            val checkedCards = all.filter { it.meter.id in checked }
            MetersUiState(
                cards = visible,
                totalCount = all.size,
                // Підсумок завжди за всіма точками, а не за відфільтрованими.
                summary = MeterAnalytics.summarize(all),
                isLoading = loading,
                message = message,
                isStale = snapshot.value?.isStale == true,
                // Якщо вибрану точку сховав фільтр, виділення знімається.
                selectedId = selected?.takeIf { id -> visible.any { it.meter.id == id } },
                searchInput = input,
                query = query,
                buildings = all.map { it.meter.building }.distinct().sorted(),
                powerBoundKw = ceil(all.maxOfOrNull { it.powerKw ?: 0.0 } ?: 1.0).coerceAtLeast(1.0),
                checkedIds = checkedCards.map { it.meter.id }.toSet(),
                checkedSummary = if (checkedCards.isEmpty()) null else MeterAnalytics.summarize(checkedCards),
                location = flags.location
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), MetersUiState())

    init {
        load(force = false)
    }

    fun onPermissionResult(granted: Boolean) {
        _permissionGranted.value = granted
    }

    fun setSearch(text: String) {
        _searchInput.value = text
    }

    fun toggleType(type: MeterType) = _query.update { it.copy(types = it.types.toggle(type)) }

    fun toggleLevel(level: LoadLevel) = _query.update { it.copy(levels = it.levels.toggle(level)) }

    fun toggleBuilding(building: String) = _query.update { it.copy(buildings = it.buildings.toggle(building)) }

    fun setStatus(status: MeterStatus) = _query.update { it.copy(status = status) }

    /** Діапазон потужності зі слайдера; верхня межа на максимумі означає "без обмеження". */
    fun setPowerRange(minKw: Double, maxKw: Double, boundKw: Double) = _query.update {
        it.copy(minPowerKw = minKw, maxPowerKw = if (maxKw >= boundKw) null else maxKw)
    }

    /** Повторний вибір того самого ключа змінює напрямок, новий ключ бере напрямок за замовчуванням. */
    fun setSortKey(key: MeterSortKey) = _query.update {
        if (it.sortKey == key) it.copy(descending = !it.descending)
        else it.copy(sortKey = key, descending = key.defaultDescending)
    }

    fun toggleSortDirection() = _query.update { it.copy(descending = !it.descending) }

    fun resetFilters() {
        _searchInput.value = ""
        _query.update { it.withoutFilters() }
    }

    fun sortByDistance() = _query.update { it.copy(sortKey = MeterSortKey.DISTANCE, descending = false) }

    fun toggleChecked(id: String) {
        _checkedIds.update { it.toggle(id) }
    }

    fun clearChecked() {
        _checkedIds.value = emptySet()
    }

    private fun <T> Set<T>.toggle(item: T): Set<T> = if (item in this) this - item else this + item

    fun select(id: String?) {
        _selectedId.value = id
    }

    fun load(force: Boolean = true) {
        viewModelScope.launch {
            _isLoading.value = true
            // Картки будуються з показників у Room, тому оновлюємо й їх.
            readingsRepository.refresh(force)
            metersRepository.load(force).fold(
                onSuccess = { snap ->
                    snapshot.value = snap
                    _message.value = if (snap.isStale) "Сервер недоступний, показано збережені дані" else null
                    snap.staleReason?.let { report(it) }
                },
                onFailure = { error ->
                    _message.value = "Не вдалося завантажити точки обліку"
                    report(error)
                }
            )
            _isLoading.value = false
        }
    }

    private fun report(error: Throwable) {
        val appError = ErrorHandler.map(error)
        if (appError !is AppError.Unauthorized) messenger.error(appError.message) { load(force = true) }
    }
}

private const val SEARCH_DEBOUNCE_MILLIS = 300L

class MetersViewModelFactory(
    private val metersRepository: MetersRepository,
    private val readingsRepository: ReadingsRepository,
    private val locationTracker: LocationTracker,
    private val messenger: AppMessenger
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T =
        MetersViewModel(metersRepository, readingsRepository, locationTracker, messenger) as T
}
