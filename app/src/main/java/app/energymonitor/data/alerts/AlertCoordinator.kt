package app.energymonitor.data.alerts

import app.energymonitor.data.sensors.SensorMonitor
import app.energymonitor.domain.NotificationPlanner
import app.energymonitor.domain.SensorType
import app.energymonitor.domain.SensorUpdate
import app.energymonitor.domain.ThresholdTracker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * З'єднує потік сенсорів зі сповіщеннями: перевіряє пороги й оновлює постійне сповіщення
 * з поточними значеннями. Підписка на сенсори діє лише поки ввімкнено хоча б одну з функцій.
 */
class AlertCoordinator(
    private val monitor: SensorMonitor,
    private val center: AlertCenter,
    private val notifier: AlertNotifier,
    private val scope: CoroutineScope,
    private val liveIntervalMillis: Long = DEFAULT_LIVE_INTERVAL_MILLIS,
    private val clock: () -> Long = System::currentTimeMillis
) {
    private val _monitoring = MutableStateFlow(false)
    val monitoring: StateFlow<Boolean> = _monitoring.asStateFlow()

    private val _liveNotification = MutableStateFlow(false)
    val liveNotification: StateFlow<Boolean> = _liveNotification.asStateFlow()

    private var job: Job? = null

    fun setMonitoring(enabled: Boolean) {
        _monitoring.value = enabled
        restart()
    }

    fun setLiveNotification(enabled: Boolean) {
        _liveNotification.value = enabled
        restart()
    }

    private fun restart() {
        job?.cancel()
        job = null
        if (!_liveNotification.value) notifier.cancel(NotificationPlanner.LIVE_KEY)
        if (!_monitoring.value && !_liveNotification.value) return

        job = scope.launch {
            val tracker = ThresholdTracker()
            val latest = mutableMapOf<SensorType, Double>()
            var lastLiveUpdate = 0L
            monitor.updates.collect { update ->
                if (update !is SensorUpdate.Value) return@collect
                val sample = update.sample
                latest[sample.type] = sample.value

                if (_monitoring.value) {
                    val rule = monitor.ruleFor(sample.type)
                    tracker.accept(sample, rule)?.let { center.onTransition(it, rule) }
                }
                if (_liveNotification.value && clock() - lastLiveUpdate >= liveIntervalMillis) {
                    lastLiveUpdate = clock()
                    val shown = latest.filterKeys { it in monitor.selected.value }
                    NotificationPlanner.liveSummary(shown, monitor.rules.value)?.let(notifier::show)
                }
            }
        }
    }

    companion object {
        const val DEFAULT_LIVE_INTERVAL_MILLIS = 3_000L
    }
}
