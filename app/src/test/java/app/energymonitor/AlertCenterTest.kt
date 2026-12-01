package app.energymonitor

import app.energymonitor.data.alerts.AlertCenter
import app.energymonitor.data.alerts.AlertCoordinator
import app.energymonitor.data.alerts.AlertNotifier
import app.energymonitor.data.sensors.SensorMonitor
import app.energymonitor.data.sensors.SensorPreferences
import app.energymonitor.data.sensors.SensorSource
import app.energymonitor.domain.AlertSeverity
import app.energymonitor.domain.AlertSource
import app.energymonitor.domain.AlertStatus
import app.energymonitor.domain.NotificationAction
import app.energymonitor.domain.NotificationChannelId
import app.energymonitor.domain.NotificationPlan
import app.energymonitor.domain.NotificationPlanner
import app.energymonitor.domain.PushMessage
import app.energymonitor.domain.SensorType
import app.energymonitor.domain.ThresholdRule
import app.energymonitor.domain.ThresholdState
import app.energymonitor.domain.ThresholdTransition
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

private class RecordingNotifier : AlertNotifier {
    val shown = CopyOnWriteArrayList<NotificationPlan>()
    val cancelled = CopyOnWriteArrayList<String>()
    val summaries = CopyOnWriteArrayList<Int>()
    override fun show(plan: NotificationPlan) { shown += plan }
    override fun cancel(key: String) { cancelled += key }
    override fun updateSummary(activeCount: Int) { summaries += activeCount }
}

class AlertCenterTest {

    private val rule = ThresholdRule(min = 207.0, max = 253.0)
    private val scope = CoroutineScope(Dispatchers.Default)

    private fun center(notifier: AlertNotifier, snoozeMillis: Long = 40) =
        AlertCenter(scope, notifier, clock = { 1_000L }, snoozeMillis = snoozeMillis)

    private fun transition(
        to: ThresholdState,
        value: Double,
        type: SensorType = SensorType.GRID_VOLTAGE,
        from: ThresholdState = ThresholdState.NORMAL
    ) = ThresholdTransition(type, from, to, value, 500L)

    @Test
    fun `порушення порогу створює активне сповіщення з діями`() {
        val notifier = RecordingNotifier()
        val center = center(notifier)

        center.onTransition(transition(ThresholdState.ABOVE, 262.0), rule)

        val alert = center.alerts.value.single()
        assertEquals(AlertStatus.ACTIVE, alert.status)
        assertEquals(SensorType.GRID_VOLTAGE, alert.sensorType)
        assertEquals("Напруга мережі: вище норми", alert.title)
        assertEquals("Значення 262.0 В перевищує допустиме 253.0 В", alert.message)
        val plan = notifier.shown.single()
        assertEquals(alert.id, plan.alertId)
        assertEquals(
            listOf(NotificationAction.ACKNOWLEDGE, NotificationAction.SNOOZE, NotificationAction.OPEN),
            plan.actions
        )
        assertEquals(listOf(1), notifier.summaries.toList())
    }

    @Test
    fun `вихід за межу більш ніж на десять відсотків дає критичне сповіщення`() {
        val notifier = RecordingNotifier()
        val center = center(notifier)

        center.onTransition(transition(ThresholdState.ABOVE, 300.0), rule)

        assertEquals(AlertSeverity.CRITICAL, center.alerts.value.single().severity)
        assertEquals(NotificationChannelId.CRITICAL, notifier.shown.single().channel)
    }

    @Test
    fun `повернення в норму закриває сповіщення, а нове порушення створює нове`() {
        val notifier = RecordingNotifier()
        val center = center(notifier)

        center.onTransition(transition(ThresholdState.ABOVE, 262.0), rule)
        val first = center.alerts.value.single()
        center.onTransition(transition(ThresholdState.NORMAL, 240.0, from = ThresholdState.ABOVE), rule)

        assertEquals(AlertStatus.RESOLVED, center.alerts.value.single().status)
        assertTrue(first.id in notifier.cancelled)

        center.onTransition(transition(ThresholdState.ABOVE, 270.0), rule)
        assertEquals(2, center.alerts.value.size)
        assertEquals(AlertStatus.ACTIVE, center.alerts.value.first().status)
        assertTrue(center.alerts.value.first().id != first.id)
    }

    @Test
    fun `повторне порушення оновлює текст, але підтверджене сповіщення не показується знову`() {
        val notifier = RecordingNotifier()
        val center = center(notifier)
        center.onTransition(transition(ThresholdState.ABOVE, 262.0), rule)
        val id = center.alerts.value.single().id

        center.onTransition(transition(ThresholdState.BELOW, 190.0, from = ThresholdState.ABOVE), rule)
        assertEquals("Напруга мережі: нижче норми", center.alerts.value.single().title)
        assertEquals(2, notifier.shown.size)

        center.acknowledge(id)
        center.onTransition(transition(ThresholdState.ABOVE, 280.0, from = ThresholdState.BELOW), rule)
        assertEquals(AlertStatus.ACKNOWLEDGED, center.alerts.value.single().status)
        assertEquals(2, notifier.shown.size)
    }

    @Test
    fun `підтвердження в застосунку прибирає системне сповіщення`() {
        val notifier = RecordingNotifier()
        val center = center(notifier)
        center.onTransition(transition(ThresholdState.ABOVE, 262.0), rule)
        val id = center.alerts.value.single().id

        center.acknowledge(id)

        assertEquals(AlertStatus.ACKNOWLEDGED, center.alerts.value.single().status)
        assertEquals(listOf(id), notifier.cancelled.toList())
        assertEquals(0, notifier.summaries.last())
    }

    @Test
    fun `відкладене сповіщення повертається після паузи`() = runBlocking {
        val notifier = RecordingNotifier()
        val center = center(notifier, snoozeMillis = 40)
        center.onTransition(transition(ThresholdState.ABOVE, 262.0), rule)
        val id = center.alerts.value.single().id

        center.snooze(id)
        val snoozed = center.alerts.value.single()
        assertEquals(AlertStatus.SNOOZED, snoozed.status)
        assertEquals(1_040L, snoozed.snoozedUntilMillis)
        assertEquals(1, notifier.shown.size)

        delay(150)

        assertEquals(AlertStatus.ACTIVE, center.alerts.value.single().status)
        assertNull(center.alerts.value.single().snoozedUntilMillis)
        assertEquals(2, notifier.shown.size)
    }

    @Test
    fun `підтвердження або вирішення скасовують відкладене повернення`() = runBlocking {
        val notifier = RecordingNotifier()
        val center = center(notifier, snoozeMillis = 40)

        center.onTransition(transition(ThresholdState.ABOVE, 262.0), rule)
        val acknowledged = center.alerts.value.single().id
        center.snooze(acknowledged)
        center.acknowledge(acknowledged)

        center.onTransition(transition(ThresholdState.ABOVE, 20.0, SensorType.GRID_CURRENT), ThresholdRule(max = 10.0))
        val resolved = center.alerts.value.first { it.sensorType == SensorType.GRID_CURRENT }.id
        center.snooze(resolved)
        center.onTransition(transition(ThresholdState.NORMAL, 5.0, SensorType.GRID_CURRENT, ThresholdState.ABOVE), ThresholdRule(max = 10.0))

        delay(150)

        assertEquals(AlertStatus.ACKNOWLEDGED, center.alerts.value.first { it.id == acknowledged }.status)
        assertEquals(AlertStatus.RESOLVED, center.alerts.value.first { it.id == resolved }.status)
        assertEquals(2, notifier.shown.size)
    }

    @Test
    fun `відкласти можна лише активне сповіщення, а невідомий ідентифікатор ігнорується`() {
        val notifier = RecordingNotifier()
        val center = center(notifier)
        center.onTransition(transition(ThresholdState.ABOVE, 262.0), rule)
        val id = center.alerts.value.single().id
        center.acknowledge(id)

        center.snooze(id)
        center.acknowledge("немає-такого")
        center.snooze("немає-такого")
        center.dismiss("немає-такого")

        assertEquals(AlertStatus.ACKNOWLEDGED, center.alerts.value.single().status)
    }

    @Test
    fun `вилучення прибирає сповіщення зі списку й зі шторки`() {
        val notifier = RecordingNotifier()
        val center = center(notifier)
        center.onTransition(transition(ThresholdState.ABOVE, 262.0), rule)
        val id = center.alerts.value.single().id

        center.dismiss(id)

        assertTrue(center.alerts.value.isEmpty())
        assertTrue(id in notifier.cancelled)
    }

    @Test
    fun `кілька одночасних сповіщень рахуються в згорнутому`() {
        val notifier = RecordingNotifier()
        val center = center(notifier)

        center.onTransition(transition(ThresholdState.ABOVE, 262.0), rule)
        center.onTransition(transition(ThresholdState.ABOVE, 30.0, SensorType.GRID_CURRENT), ThresholdRule(max = 25.0))
        assertEquals(listOf(1, 2), notifier.summaries.toList())
        assertEquals(setOf(NotificationPlanner.ALERT_GROUP), notifier.shown.map { it.group }.toSet())
    }

    @Test
    fun `повідомлення сервера потрапляє в окремий канал і не закривається автоматично`() {
        val notifier = RecordingNotifier()
        val center = center(notifier)

        center.onServerMessage(PushMessage("Планові роботи", "Відключення о 14:00", AlertSeverity.WARNING))

        val alert = center.alerts.value.single()
        assertEquals(AlertSource.SERVER, alert.source)
        assertNull(alert.sensorType)
        assertEquals(NotificationChannelId.SERVER, notifier.shown.single().channel)

        center.onTransition(transition(ThresholdState.NORMAL, 230.0), rule)
        assertEquals(AlertStatus.ACTIVE, center.alerts.value.single().status)
    }

    @Test
    fun `очищення прибирає лише вирішені сповіщення`() {
        val notifier = RecordingNotifier()
        val center = center(notifier)
        center.onTransition(transition(ThresholdState.ABOVE, 262.0), rule)
        center.onTransition(transition(ThresholdState.NORMAL, 240.0, from = ThresholdState.ABOVE), rule)
        center.onServerMessage(PushMessage("Інфо", "", AlertSeverity.WARNING))

        center.clearResolved()

        assertEquals(1, center.alerts.value.size)
        assertEquals(AlertSource.SERVER, center.alerts.value.single().source)
    }

    @Test
    fun `координатор створює сповіщення за порушенням порогу та оновлює постійне сповіщення`() = runBlocking {
        val notifier = RecordingNotifier()
        val coordinatorScope = CoroutineScope(Dispatchers.Default)
        val source = object : SensorSource {
            override fun stream(type: SensorType): Flow<Double> = flow {
                while (true) {
                    emit(if (type == SensorType.GRID_VOLTAGE) 270.0 else 12.0)
                    delay(5)
                }
            }
        }
        val prefs = object : SensorPreferences {
            override fun loadSelected() = setOf(SensorType.GRID_VOLTAGE, SensorType.GRID_CURRENT)
            override fun saveSelected(types: Set<SensorType>) = Unit
            override fun loadRules() = emptyMap<SensorType, ThresholdRule>()
            override fun saveRules(rules: Map<SensorType, ThresholdRule>) = Unit
        }
        val monitor = SensorMonitor(source, coordinatorScope, prefs, sampleIntervalMillis = 10)
        val center = AlertCenter(coordinatorScope, notifier)
        val coordinator = AlertCoordinator(monitor, center, notifier, coordinatorScope, liveIntervalMillis = 20)

        coordinator.setMonitoring(true)
        coordinator.setLiveNotification(true)
        delay(400)
        coordinator.setLiveNotification(false)
        coordinator.setMonitoring(false)
        coordinatorScope.cancel()

        val alerts = center.alerts.value
        assertEquals(1, alerts.size) // перехід у порушення фіксується один раз, а не на кожне показання
        assertEquals(SensorType.GRID_VOLTAGE, alerts.single().sensorType)
        val live = notifier.shown.filter { it.key == NotificationPlanner.LIVE_KEY }
        assertTrue(live.size >= 2)
        assertTrue(live.last().text.contains("⚠ Напруга мережі: 270.0 В"))
        assertTrue(live.last().text.contains("Струм мережі: 12.0 А"))
        assertTrue(NotificationPlanner.LIVE_KEY in notifier.cancelled)
        assertFalse(coordinator.monitoring.value)
    }
}
