package app.energymonitor.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import app.energymonitor.data.sensors.MotionFeed
import app.energymonitor.domain.DialConfig
import app.energymonitor.domain.DialPalette
import app.energymonitor.domain.MotionState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.scan
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

data class MotionUiState(val motion: MotionState = MotionState(), val config: DialConfig = DialConfig())

class MotionViewModel(feed: MotionFeed) : ViewModel() {

    private val config = MutableStateFlow(DialConfig())

    // Згладжування береться з налаштувань на момент приходу кожного показання,
    // тож зміна повзунка діє одразу, без перезапуску потоку.
    private val motion = feed.samples().scan(MotionState()) { state, sample ->
        state.accept(sample, config.value.smoothing)
    }

    val state: StateFlow<MotionUiState> = combine(motion, config, ::MotionUiState)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MotionUiState())

    fun setAccelerationColor(color: DialPalette) = config.update { it.copy(accelerationColor = color) }

    fun setRotationColor(color: DialPalette) = config.update { it.copy(rotationColor = color) }

    fun setAccelerationScale(value: Double) = config.update { it.copy(accelerationScale = value) }

    fun setRotationScale(value: Double) = config.update { it.copy(rotationScale = value) }

    fun setSmoothing(value: Double) = config.update { it.copy(smoothing = value) }

    fun setShowGrid(value: Boolean) = config.update { it.copy(showGrid = value) }

    fun resetConfig() {
        config.value = DialConfig()
    }
}

class MotionViewModelFactory(private val feed: MotionFeed) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = MotionViewModel(feed) as T
}
