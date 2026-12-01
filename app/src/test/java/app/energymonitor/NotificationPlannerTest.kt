package app.energymonitor

import app.energymonitor.domain.Alert
import app.energymonitor.domain.AlertMessages
import app.energymonitor.domain.AlertSeverity
import app.energymonitor.domain.AlertSource
import app.energymonitor.domain.AlertStatus
import app.energymonitor.domain.NotificationAction
import app.energymonitor.domain.NotificationChannelId
import app.energymonitor.domain.NotificationPlanner
import app.energymonitor.domain.PushPayload
import app.energymonitor.domain.SensorType
import app.energymonitor.domain.ThresholdRule
import app.energymonitor.domain.ThresholdState
import app.energymonitor.domain.severityFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationPlannerTest {

    private fun alert(
        status: AlertStatus = AlertStatus.ACTIVE,
        severity: AlertSeverity = AlertSeverity.WARNING,
        source: AlertSource = AlertSource.SENSOR
    ) = Alert("a1", source, SensorType.GRID_VOLTAGE, "Заголовок", "Текст", severity, status, 0L)

    @Test
    fun `канал залежить від джерела і важливості`() {
        assertEquals(NotificationChannelId.WARNING, NotificationPlanner.forAlert(alert()).channel)
        assertEquals(
            NotificationChannelId.CRITICAL,
            NotificationPlanner.forAlert(alert(severity = AlertSeverity.CRITICAL)).channel
        )
        assertEquals(
            NotificationChannelId.SERVER,
            NotificationPlanner.forAlert(alert(source = AlertSource.SERVER, severity = AlertSeverity.CRITICAL)).channel
        )
    }

    @Test
    fun `кнопки дій є лише в активного сповіщення`() {
        assertEquals(
            listOf(NotificationAction.ACKNOWLEDGE, NotificationAction.SNOOZE, NotificationAction.OPEN),
            NotificationPlanner.forAlert(alert()).actions
        )
        assertTrue(NotificationPlanner.forAlert(alert(status = AlertStatus.ACKNOWLEDGED)).actions.isEmpty())
    }

    @Test
    fun `зведення поточних показників позначає порушення й зберігає порядок сенсорів`() {
        val plan = NotificationPlanner.liveSummary(
            values = mapOf(SensorType.GRID_CURRENT to 12.0, SensorType.BATTERY_TEMPERATURE to 45.0),
            rules = emptyMap()
        )!!
        assertEquals(NotificationChannelId.LIVE, plan.channel)
        assertTrue(plan.ongoing)
        assertEquals("⚠ Температура батареї: 45.0 °C\nСтрум мережі: 12.0 А", plan.text)
    }

    @Test
    fun `без даних постійне сповіщення не потрібне`() {
        assertNull(NotificationPlanner.liveSummary(emptyMap(), emptyMap()))
    }

    @Test
    fun `кількість сповіщень відмінюється правильно`() {
        assertEquals("1 активне сповіщення", NotificationPlanner.summaryText(1))
        assertEquals("2 активні сповіщення", NotificationPlanner.summaryText(2))
        assertEquals("5 активних сповіщень", NotificationPlanner.summaryText(5))
        assertEquals("11 активних сповіщень", NotificationPlanner.summaryText(11))
        assertEquals("21 активне сповіщення", NotificationPlanner.summaryText(21))
        assertEquals("12 активних сповіщень", NotificationPlanner.summaryText(12))
    }

    @Test
    fun `важливість визначається величиною виходу за межу`() {
        val rule = ThresholdRule(min = 207.0, max = 253.0)
        assertEquals(AlertSeverity.WARNING, severityFor(rule, 260.0))   // 2.8 %
        assertEquals(AlertSeverity.CRITICAL, severityFor(rule, 290.0))  // 14.6 %
        assertEquals(AlertSeverity.CRITICAL, severityFor(rule, 150.0))  // 27.5 % нижче мінімуму
        assertEquals(AlertSeverity.WARNING, severityFor(rule, 200.0))   // 3.4 %
    }

    @Test
    fun `тексти сповіщень містять значення, межу й одиниці`() {
        val rule = ThresholdRule(min = 3.3, max = 4.5)
        assertEquals("Напруга батареї: нижче норми", AlertMessages.title(SensorType.BATTERY_VOLTAGE, ThresholdState.BELOW))
        assertEquals(
            "Значення 3.10 В нижче допустимого 3.30 В",
            AlertMessages.text(SensorType.BATTERY_VOLTAGE, ThresholdState.BELOW, 3.1, rule)
        )
        assertEquals(
            "Поточне значення 5.0 А",
            AlertMessages.text(SensorType.GRID_CURRENT, ThresholdState.ABOVE, 5.0, ThresholdRule())
        )
    }

    @Test
    fun `push-повідомлення розбирається з даних`() {
        val message = PushPayload.parse(mapOf("title" to " Планові роботи ", "body" to "О 14:00", "severity" to "CRITICAL"))!!
        assertEquals("Планові роботи", message.title)
        assertEquals("О 14:00", message.body)
        assertEquals(AlertSeverity.CRITICAL, message.severity)
    }

    @Test
    fun `push без заголовка відкидається, а невідома важливість стає попередженням`() {
        assertNull(PushPayload.parse(mapOf("body" to "Без заголовка")))
        assertNull(PushPayload.parse(mapOf("title" to "   ")))
        val message = PushPayload.parse(mapOf("title" to "Інфо", "severity" to "дивна"))!!
        assertEquals(AlertSeverity.WARNING, message.severity)
        assertEquals("", message.body)
    }
}
