package app.energymonitor.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import app.energymonitor.data.resources.LoadGenerator
import app.energymonitor.data.resources.ResourceMonitor
import app.energymonitor.data.settings.ThemeSettings
import app.energymonitor.domain.RefreshInterval
import app.energymonitor.domain.ResourceBoard
import app.energymonitor.domain.ResourceType
import app.energymonitor.domain.ThemeMode
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface StressState {
    data object Idle : StressState
    data class Running(val secondsLeft: Int) : StressState
}

data class ResourceUiState(
    val board: ResourceBoard = ResourceBoard(),
    val interval: RefreshInterval = RefreshInterval.NORMAL,
    val paused: Boolean = false,
    val expanded: ResourceType? = null,
    val stress: StressState = StressState.Idle,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val error: String? = null
)

/**
 * Вимірювання йдуть лише поки екран видно: потік станів оголошений через
 * WhileSubscribed, тож за 5 секунд після виходу з екрана підписка на
 * [ResourceMonitor] скасовується і процесор з батареєю більше не витрачаються.
 * Накопичена історія при цьому зберігається у [lastBoard], тож повернення на
 * екран не стирає графіки.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ResourceMonitorViewModel(
    private val monitor: ResourceMonitor,
    private val theme: ThemeSettings,
    private val loadGenerator: LoadGenerator,
    private val workers: Int = Runtime.getRuntime().availableProcessors().coerceIn(1, MAX_STRESS_WORKERS)
) : ViewModel() {

    private data class Controls(
        val interval: RefreshInterval = RefreshInterval.NORMAL,
        val paused: Boolean = false,
        val expanded: ResourceType? = null
    )

    private val controls = MutableStateFlow(Controls())
    private val stress = MutableStateFlow<StressState>(StressState.Idle)
    private val error = MutableStateFlow<String?>(null)
    private var lastBoard = ResourceBoard()
    private var stressJob: Job? = null

    val state: StateFlow<ResourceUiState> = combine(boards(), controls, stress, theme.mode, error) { board, c, s, mode, e ->
        ResourceUiState(board, c.interval, c.paused, c.expanded, s, mode, e)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ResourceUiState(themeMode = theme.mode.value))

    /**
     * Дошка оновлюється кожним вимірюванням. При зміні інтервалу чи паузі
     * попереднє вимірювання скасовується (flatMapLatest) і починається нове
     * з іншою затримкою; на паузі потік порожній, тож вимірювання зупиняються.
     */
    private fun boards(): Flow<ResourceBoard> = flow {
        emit(lastBoard)
        controls
            .map { it.interval to it.paused }
            .distinctUntilChanged()
            .flatMapLatest { (interval, paused) ->
                if (paused) emptyFlow() else monitor.snapshots(interval.millis)
            }
            .catch { failure -> error.value = failure.message ?: "Не вдалося отримати показники пристрою" }
            .collect { snapshot ->
                error.value = null
                lastBoard = lastBoard.with(snapshot)
                emit(lastBoard)
            }
    }

    fun setInterval(interval: RefreshInterval) = controls.update { it.copy(interval = interval) }

    fun togglePause() = controls.update { it.copy(paused = !it.paused) }

    fun toggleExpanded(type: ResourceType) = controls.update {
        it.copy(expanded = if (it.expanded == type) null else type)
    }

    fun setTheme(mode: ThemeMode) = theme.set(mode)

    fun startStress() {
        if (stressJob?.isActive == true) return
        stressJob = viewModelScope.launch {
            stress.value = StressState.Running(STRESS_SECONDS)
            try {
                coroutineScope {
                    val countdown = launch {
                        for (left in STRESS_SECONDS - 1 downTo 0) {
                            delay(1_000)
                            stress.value = StressState.Running(left)
                        }
                    }
                    loadGenerator.run(workers, STRESS_SECONDS * 1_000L)
                    countdown.cancel()
                }
            } finally {
                stress.value = StressState.Idle
            }
        }
    }

    fun stopStress() {
        stressJob?.cancel()
    }

    companion object {
        const val STRESS_SECONDS = 5
        const val MAX_STRESS_WORKERS = 4
    }
}

class ResourceMonitorViewModelFactory(
    private val monitor: ResourceMonitor,
    private val theme: ThemeSettings,
    private val loadGenerator: LoadGenerator
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T =
        ResourceMonitorViewModel(monitor, theme, loadGenerator) as T
}
