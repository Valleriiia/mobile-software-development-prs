package app.energymonitor.data.sensors

import app.energymonitor.domain.SensorSample
import app.energymonitor.domain.SensorType
import app.energymonitor.domain.SensorUnavailableException
import app.energymonitor.domain.SensorUpdate
import app.energymonitor.domain.ThresholdRule
import app.energymonitor.domain.ThresholdState
import app.energymonitor.domain.ThresholdTransition
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.flow.shareIn

/**
 * Усі підписники ділять один гарячий потік, тож кожен сенсор
 * опитується один раз, а зупиняється через [STOP_TIMEOUT_MILLIS]
 * після відписки останнього споживача.
 */
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class SensorMonitor(
    private val source: SensorSource,
    scope: CoroutineScope,
    private val preferences: SensorPreferences,
    private val sampleIntervalMillis: Long = DEFAULT_SAMPLE_INTERVAL_MILLIS,
    private val clock: () -> Long = System::currentTimeMillis
) {

    private val _selected = MutableStateFlow(preferences.loadSelected() ?: SensorType.values().toSet())
    val selected: StateFlow<Set<SensorType>> = _selected.asStateFlow()

    private val customRules = MutableStateFlow(preferences.loadRules())

    private val _rules = MutableStateFlow(computeRules())

    /** Пороги з урахуванням змін користувача; для решти сенсорів діють типові. */
    val rules: StateFlow<Map<SensorType, ThresholdRule>> = _rules.asStateFlow()

    val updates: SharedFlow<SensorUpdate> = _selected
        .flatMapLatest { types -> types.map { updatesFor(it) }.merge() }
        .shareIn(scope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), replay = 0)

    fun setSelected(types: Set<SensorType>) {
        _selected.value = types
        preferences.saveSelected(types)
    }

    fun ruleFor(type: SensorType): ThresholdRule = _rules.value[type] ?: type.defaultRule

    fun setRule(type: SensorType, rule: ThresholdRule) = updateRules { it + (type to rule) }

    fun resetRule(type: SensorType) = updateRules { it - type }

    private fun updateRules(change: (Map<SensorType, ThresholdRule>) -> Map<SensorType, ThresholdRule>) {
        customRules.value = change(customRules.value)
        preferences.saveRules(customRules.value)
        _rules.value = computeRules()
    }

    private fun computeRules(): Map<SensorType, ThresholdRule> =
        SensorType.values().associateWith { customRules.value[it] ?: it.defaultRule }

    private fun updatesFor(type: SensorType): Flow<SensorUpdate> =
        source.stream(type)
            .sample(sampleIntervalMillis)
            .map<Double, SensorUpdate> { SensorUpdate.Value(SensorSample(type, it, clock())) }
            .catch { error ->
                if (error is SensorUnavailableException) emit(SensorUpdate.Unavailable(type)) else throw error
            }

    companion object {
        const val DEFAULT_SAMPLE_INTERVAL_MILLIS = 1_000L
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}

/**
 * Перетворює потік показань на потік змін стану порогів. Стан кожного сенсора живе
 * всередині flow-блоку, тобто окремий для кожного підписника.
 */
fun Flow<SensorUpdate>.thresholdTransitions(
    rules: () -> Map<SensorType, ThresholdRule>
): Flow<ThresholdTransition> {
    val upstream = this
    return flow {
        val states = mutableMapOf<SensorType, ThresholdState>()
        upstream.collect { update ->
            if (update !is SensorUpdate.Value) return@collect
            val sample = update.sample
            val rule = rules()[sample.type] ?: sample.type.defaultRule
            val previous = states[sample.type] ?: ThresholdState.NORMAL
            val next = rule.next(previous, sample.value)
            states[sample.type] = next
            if (next != previous) {
                emit(ThresholdTransition(sample.type, previous, next, sample.value, sample.timestampMillis))
            }
        }
    }
}
