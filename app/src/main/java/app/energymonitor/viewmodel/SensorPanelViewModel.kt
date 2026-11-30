package app.energymonitor.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import app.energymonitor.data.sensors.SensorMonitor
import app.energymonitor.domain.ParsedRule
import app.energymonitor.domain.SensorAccumulator
import app.energymonitor.domain.SensorCard
import app.energymonitor.domain.SensorKind
import app.energymonitor.domain.SensorLogRow
import app.energymonitor.domain.SensorQueries
import app.energymonitor.domain.SensorQuery
import app.energymonitor.domain.SensorSort
import app.energymonitor.domain.SensorType
import app.energymonitor.domain.SensorUpdate
import app.energymonitor.domain.ThresholdRule
import app.energymonitor.domain.ThresholdState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.scan
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

data class SensorPanelUiState(
    val selected: Set<SensorType> = emptySet(),
    val cards: List<SensorCard> = emptyList(),
    val log: List<SensorLogRow> = emptyList(),
    val query: SensorQuery = SensorQuery(),
    val selectedCount: Int = 0,
    val violationCount: Int = 0,
    val unavailable: Set<SensorType> = emptySet()
)

class SensorPanelViewModel(private val monitor: SensorMonitor) : ViewModel() {

    private val query = MutableStateFlow(SensorQuery())

    private sealed interface Event {
        data class Data(val update: SensorUpdate) : Event
        object RulesChanged : Event
    }

    private val accumulator = merge(
        monitor.updates.map<SensorUpdate, Event> { Event.Data(it) },
        monitor.rules.map<Map<SensorType, ThresholdRule>, Event> { Event.RulesChanged }
    ).scan(SensorAccumulator()) { acc, event ->
        when (event) {
            is Event.Data -> acc.accept(event.update, monitor::ruleFor)
            Event.RulesChanged -> acc.reclassify(monitor::ruleFor)
        }
    }

    val state: StateFlow<SensorPanelUiState> = combine(
        accumulator, monitor.selected, monitor.rules, query
    ) { acc, selected, rules, query ->
        val cards = selected.map { type ->
            acc.cards[type] ?: SensorCard(
                type = type, value = null, history = emptyList(), state = ThresholdState.NORMAL,
                rule = rules.getValue(type), updatedAtMillis = null, available = true
            )
        }
        SensorPanelUiState(
            selected = selected,
            cards = SensorQueries.cards(cards, query),
            log = SensorQueries.log(acc.log.filter { it.type in selected }, query),
            query = query,
            selectedCount = cards.size,
            violationCount = cards.count { it.state != ThresholdState.NORMAL },
            unavailable = cards.filter { !it.available }.map { it.type }.toSet()
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SensorPanelUiState())

    fun toggleSensor(type: SensorType) {
        val current = monitor.selected.value
        monitor.setSelected(if (type in current) current - type else current + type)
    }

    fun toggleKind(kind: SensorKind) = query.update {
        it.copy(kinds = if (kind in it.kinds) it.kinds - kind else it.kinds + kind)
    }

    fun setOnlyViolations(value: Boolean) = query.update { it.copy(onlyViolations = value) }

    /** Некоректний або порожній текст знімає відповідну межу діапазону. */
    fun setRange(minText: String, maxText: String) = query.update {
        it.copy(minValue = minText.toNumberOrNull(), maxValue = maxText.toNumberOrNull())
    }

    fun setSort(sort: SensorSort) = query.update {
        if (it.sort == sort) it.copy(descending = !it.descending)
        else it.copy(sort = sort, descending = sort.defaultDescending)
    }

    fun toggleDirection() = query.update { it.copy(descending = !it.descending) }

    fun resetFilters() = query.update { it.withoutFilters() }

    fun saveRule(type: SensorType, minText: String, maxText: String): String? =
        when (val parsed = ThresholdRule.parse(minText, maxText)) {
            is ParsedRule.Valid -> {
                monitor.setRule(type, parsed.rule)
                null
            }
            is ParsedRule.Invalid -> parsed.message
        }

    fun resetRule(type: SensorType) = monitor.resetRule(type)

    private fun String.toNumberOrNull(): Double? =
        trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }
}

class SensorPanelViewModelFactory(private val monitor: SensorMonitor) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = SensorPanelViewModel(monitor) as T
}
