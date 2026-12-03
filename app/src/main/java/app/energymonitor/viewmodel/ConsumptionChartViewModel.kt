package app.energymonitor.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import app.energymonitor.data.ReadingsRepository
import app.energymonitor.domain.ChartRange
import app.energymonitor.domain.ChartSeries
import app.energymonitor.domain.EnergyHistory
import app.energymonitor.domain.MeterShare
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

enum class ChartMode(val title: String) {
    TIMELINE("Хронологія"),
    STRUCTURE("Структура")
}

data class ChartUiState(
    val mode: ChartMode = ChartMode.TIMELINE,
    val range: ChartRange = ChartRange.DAY,
    val showBars: Boolean = true,
    val showLine: Boolean = true,
    val series: ChartSeries? = null,
    val shares: List<MeterShare> = emptyList(),
    val selectedIndex: Int? = null,
    val selectionText: String? = null
)

class ConsumptionChartViewModel(
    readings: ReadingsRepository,
    private val clock: () -> Long = System::currentTimeMillis
) : ViewModel() {

    private data class Options(
        val mode: ChartMode = ChartMode.TIMELINE,
        val range: ChartRange = ChartRange.DAY,
        val showBars: Boolean = true,
        val showLine: Boolean = true,
        val selectedIndex: Int? = null
    )

    private val options = MutableStateFlow(Options())

    val state: StateFlow<ChartUiState> = combine(options, readings.observeAll()) { options, records ->
        val shares = EnergyHistory.shareByMeter(records)
        val liveKw = shares.sumOf { it.powerKw }.takeIf { it > 0.0 }
        val series = EnergyHistory.series(options.range, clock(), liveKw)
        ChartUiState(
            mode = options.mode,
            range = options.range,
            showBars = options.showBars,
            showLine = options.showLine,
            series = series,
            shares = shares,
            selectedIndex = options.selectedIndex,
            selectionText = options.selectedIndex?.let { EnergyHistory.describe(series, it) }
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ChartUiState())

    fun setMode(mode: ChartMode) = options.update { it.copy(mode = mode) }

    fun setRange(range: ChartRange) = options.update { it.copy(range = range, selectedIndex = null) }

    /** Хоча б один з двох графіків завжди лишається видимим. */
    fun toggleBars() = options.update { if (it.showBars && !it.showLine) it else it.copy(showBars = !it.showBars) }

    fun toggleLine() = options.update { if (it.showLine && !it.showBars) it else it.copy(showLine = !it.showLine) }

    fun select(index: Int?) = options.update { it.copy(selectedIndex = index) }
}

class ConsumptionChartViewModelFactory(private val readings: ReadingsRepository) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = ConsumptionChartViewModel(readings) as T
}
