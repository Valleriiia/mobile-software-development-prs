package app.energymonitor.domain

enum class NotificationChannelId(val id: String) {
    CRITICAL("alerts_critical"),
    WARNING("alerts_warning"),
    SERVER("server_messages"),
    LIVE("monitor_live")
}

enum class NotificationAction { ACKNOWLEDGE, SNOOZE, OPEN }

/**
 * Опис сповіщення без прив'язки до Android: за ним NotificationCompat будує реальне
 * сповіщення, а тести перевіряють вибір каналу, дій і тексту без пристрою.
 */
data class NotificationPlan(
    val key: String,
    val alertId: String?,
    val channel: NotificationChannelId,
    val title: String,
    val text: String,
    val actions: List<NotificationAction>,
    val ongoing: Boolean = false,
    val group: String? = null
)

object NotificationPlanner {
    const val ALERT_GROUP = "alerts"
    const val LIVE_KEY = "live"
    const val SUMMARY_KEY = "summary"

    fun forAlert(alert: Alert): NotificationPlan {
        val channel = when {
            alert.source == AlertSource.SERVER -> NotificationChannelId.SERVER
            alert.severity == AlertSeverity.CRITICAL -> NotificationChannelId.CRITICAL
            else -> NotificationChannelId.WARNING
        }
        return NotificationPlan(
            key = alert.id,
            alertId = alert.id,
            channel = channel,
            title = alert.title,
            text = alert.message,
            actions = if (alert.status == AlertStatus.ACTIVE) {
                listOf(NotificationAction.ACKNOWLEDGE, NotificationAction.SNOOZE, NotificationAction.OPEN)
            } else {
                emptyList()
            },
            group = ALERT_GROUP
        )
    }

    /** Зведення поточних показників для постійного сповіщення; без даних сповіщення не потрібне. */
    fun liveSummary(values: Map<SensorType, Double>, rules: Map<SensorType, ThresholdRule>): NotificationPlan? {
        if (values.isEmpty()) return null
        val lines = SensorType.values().filter { it in values }.map { type ->
            val value = values.getValue(type)
            val violation = (rules[type] ?: type.defaultRule).classify(value) != ThresholdState.NORMAL
            "${if (violation) "⚠ " else ""}${type.title}: ${type.format(value)}"
        }
        return NotificationPlan(
            key = LIVE_KEY,
            alertId = null,
            channel = NotificationChannelId.LIVE,
            title = "Поточні показники",
            text = lines.joinToString("\n"),
            actions = listOf(NotificationAction.OPEN),
            ongoing = true
        )
    }

    fun summaryText(activeCount: Int): String = when {
        activeCount % 10 == 1 && activeCount % 100 != 11 -> "$activeCount активне сповіщення"
        activeCount % 10 in 2..4 && activeCount % 100 !in 12..14 -> "$activeCount активні сповіщення"
        else -> "$activeCount активних сповіщень"
    }
}
