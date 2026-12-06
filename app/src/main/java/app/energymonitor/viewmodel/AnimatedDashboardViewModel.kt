package app.energymonitor.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import app.energymonitor.data.live.MeterSensors
import app.energymonitor.domain.DashboardParams
import app.energymonitor.domain.DashboardState
import app.energymonitor.domain.Indicator
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Стан панелі живе тут, а екран лише малює його й передає дотики. Дані мають
 * два джерела: потік датчиків (живий режим) і ручне керування шкалами. Вони не
 * працюють одночасно: торкання шкали зупиняє потік, бо інакше наступне
 * показання датчика одразу перезаписало б виставлене значення.
 */
class AnimatedDashboardViewModel(private val sensors: MeterSensors) : ViewModel() {

    private val _state = MutableStateFlow(DashboardState())
    val state: StateFlow<DashboardState> = _state.asStateFlow()

    private var liveJob: Job? = null

    fun setLive(enabled: Boolean) {
        if (enabled == (liveJob?.isActive == true)) return
        liveJob?.cancel()
        liveJob = null
        _state.update { it.copy(live = enabled, error = null) }
        if (enabled) liveJob = viewModelScope.launch { collectSensors() }
    }

    private suspend fun collectSensors() {
        // Датчик напруги час від часу видає хибний нуль; такі значення пропускаються,
        // інакше напруга й потужність різко падали б до нуля й одразу поверталися.
        combine(
            sensors.voltage().filter { it > 0.0 },
            sensors.current(),
            sensors.powerFactor()
        ) { voltage, current, powerFactor -> DashboardParams(voltage, current, powerFactor) }
            .catch { error ->
                _state.update { it.copy(live = false, error = error.message ?: "Збій датчика") }
            }
            .collect { params -> _state.update { it.withParams(params) } }
    }

    fun setByFraction(indicator: Indicator, fraction: Double) {
        setLive(false)
        _state.update { it.adjust(indicator, indicator.valueAt(fraction)) }
    }

    fun select(indicator: Indicator) = _state.update { it.toggleSelection(indicator) }

    fun reset() {
        setLive(false)
        _state.update { DashboardState(selected = it.selected) }
    }
}

class AnimatedDashboardViewModelFactory(private val sensors: MeterSensors) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = AnimatedDashboardViewModel(sensors) as T
}
