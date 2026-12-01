package app.energymonitor.data.alerts

import app.energymonitor.domain.Alert
import app.energymonitor.domain.AlertMessages
import app.energymonitor.domain.AlertSeverity
import app.energymonitor.domain.AlertSource
import app.energymonitor.domain.AlertStatus
import app.energymonitor.domain.NotificationPlanner
import app.energymonitor.domain.PushMessage
import app.energymonitor.domain.ThresholdRule
import app.energymonitor.domain.ThresholdState
import app.energymonitor.domain.ThresholdTransition
import app.energymonitor.domain.severityFor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Єдине джерело стану сповіщень. Список читає екран, а дії приходять і з екрана,
 * і з кнопок системного сповіщення, тому обидва місця завжди показують однаковий стан.
 * Кожна зміна статусу узгоджується із системним сповіщенням: підтверджене або відкладене
 * сповіщення зникає зі шторки, а відкладене повертається, коли мине пауза.
 */
class AlertCenter(
    private val scope: CoroutineScope,
    private val notifier: AlertNotifier,
    private val clock: () -> Long = System::currentTimeMillis,
    private val snoozeMillis: Long = DEFAULT_SNOOZE_MILLIS
) {
    private val _alerts = MutableStateFlow<List<Alert>>(emptyList())
    val alerts: StateFlow<List<Alert>> = _alerts.asStateFlow()

    private val lock = Any()
    private val snoozeJobs = mutableMapOf<String, Job>()
    private var sequence = 0

    fun onTransition(transition: ThresholdTransition, rule: ThresholdRule) = synchronized(lock) {
        val open = _alerts.value.firstOrNull { it.sensorType == transition.type && it.isOpen }
        if (transition.to == ThresholdState.NORMAL) {
            open?.let { resolve(it) }
            return@synchronized
        }

        val title = AlertMessages.title(transition.type, transition.to)
        val message = AlertMessages.text(transition.type, transition.to, transition.value, rule)
        val severity = severityFor(rule, transition.value)

        if (open == null) {
            val alert = Alert(
                id = "sensor-${transition.type.name}-${++sequence}",
                source = AlertSource.SENSOR,
                sensorType = transition.type,
                title = title,
                message = message,
                severity = severity,
                status = AlertStatus.ACTIVE,
                raisedAtMillis = transition.timestampMillis
            )
            publish(alert)
        } else {
            val updated = open.copy(title = title, message = message, severity = severity)
            replace(updated)
            // Підтверджене чи відкладене сповіщення користувача не турбує, доки воно не повернеться саме.
            if (updated.status == AlertStatus.ACTIVE) notifier.show(NotificationPlanner.forAlert(updated))
        }
        refreshSummary()
    }

    fun onServerMessage(message: PushMessage) = synchronized(lock) {
        publish(
            Alert(
                id = "server-${++sequence}",
                source = AlertSource.SERVER,
                sensorType = null,
                title = message.title,
                message = message.body,
                severity = message.severity,
                status = AlertStatus.ACTIVE,
                raisedAtMillis = clock()
            )
        )
        refreshSummary()
    }

    fun acknowledge(id: String) = synchronized(lock) {
        val alert = find(id) ?: return@synchronized
        if (alert.status != AlertStatus.ACTIVE && alert.status != AlertStatus.SNOOZED) return@synchronized
        cancelSnooze(id)
        replace(alert.copy(status = AlertStatus.ACKNOWLEDGED, snoozedUntilMillis = null))
        notifier.cancel(id)
        refreshSummary()
    }

    fun snooze(id: String) = synchronized(lock) {
        val alert = find(id) ?: return@synchronized
        if (alert.status != AlertStatus.ACTIVE) return@synchronized
        cancelSnooze(id)
        replace(alert.copy(status = AlertStatus.SNOOZED, snoozedUntilMillis = clock() + snoozeMillis))
        notifier.cancel(id)
        snoozeJobs[id] = scope.launch {
            delay(snoozeMillis)
            wakeUp(id)
        }
        refreshSummary()
    }

    fun dismiss(id: String) = synchronized(lock) {
        if (find(id) == null) return@synchronized
        cancelSnooze(id)
        _alerts.value = _alerts.value.filterNot { it.id == id }
        notifier.cancel(id)
        refreshSummary()
    }

    fun clearResolved() = synchronized(lock) {
        _alerts.value = _alerts.value.filter { it.isOpen }
    }

    private fun wakeUp(id: String) = synchronized(lock) {
        snoozeJobs.remove(id)
        val alert = find(id) ?: return@synchronized
        if (alert.status != AlertStatus.SNOOZED) return@synchronized
        val awake = alert.copy(status = AlertStatus.ACTIVE, snoozedUntilMillis = null)
        replace(awake)
        notifier.show(NotificationPlanner.forAlert(awake))
        refreshSummary()
    }

    private fun resolve(alert: Alert) {
        cancelSnooze(alert.id)
        replace(alert.copy(status = AlertStatus.RESOLVED, snoozedUntilMillis = null))
        notifier.cancel(alert.id)
        refreshSummary()
    }

    private fun publish(alert: Alert) {
        _alerts.value = listOf(alert) + _alerts.value
        notifier.show(NotificationPlanner.forAlert(alert))
    }

    private fun replace(alert: Alert) {
        _alerts.value = _alerts.value.map { if (it.id == alert.id) alert else it }
    }

    private fun find(id: String) = _alerts.value.firstOrNull { it.id == id }

    private fun cancelSnooze(id: String) {
        snoozeJobs.remove(id)?.cancel()
    }

    private fun refreshSummary() {
        notifier.updateSummary(_alerts.value.count { it.status == AlertStatus.ACTIVE })
    }

    companion object {
        const val DEFAULT_SNOOZE_MILLIS = 5 * 60 * 1000L
    }
}
