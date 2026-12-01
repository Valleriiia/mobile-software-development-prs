package app.energymonitor.domain

enum class AlertSeverity(val title: String) {
    WARNING("Попередження"),
    CRITICAL("Критично")
}

enum class AlertStatus(val title: String) {
    ACTIVE("Активне"),
    SNOOZED("Відкладене"),
    ACKNOWLEDGED("Підтверджене"),
    RESOLVED("Вирішене")
}

enum class AlertSource { SENSOR, SERVER }

data class Alert(
    val id: String,
    val source: AlertSource,
    val sensorType: SensorType?,
    val title: String,
    val message: String,
    val severity: AlertSeverity,
    val status: AlertStatus,
    val raisedAtMillis: Long,
    val snoozedUntilMillis: Long? = null
) {
    val isOpen: Boolean get() = status != AlertStatus.RESOLVED
}

/** Критичним вважається вихід за межу більш ніж на 10 % її величини. */
fun severityFor(rule: ThresholdRule, value: Double): AlertSeverity {
    val overshoot = when {
        rule.max != null && value > rule.max -> (value - rule.max) / maxOf(kotlin.math.abs(rule.max), 1.0)
        rule.min != null && value < rule.min -> (rule.min - value) / maxOf(kotlin.math.abs(rule.min), 1.0)
        else -> 0.0
    }
    return if (overshoot >= CRITICAL_OVERSHOOT) AlertSeverity.CRITICAL else AlertSeverity.WARNING
}

private const val CRITICAL_OVERSHOOT = 0.10

object AlertMessages {

    fun title(type: SensorType, state: ThresholdState): String = when (state) {
        ThresholdState.ABOVE -> "${type.title}: вище норми"
        ThresholdState.BELOW -> "${type.title}: нижче норми"
        ThresholdState.NORMAL -> "${type.title}: у нормі"
    }

    fun text(type: SensorType, state: ThresholdState, value: Double, rule: ThresholdRule): String {
        val limit = if (state == ThresholdState.ABOVE) rule.max else rule.min
        val actual = type.format(value)
        return when {
            limit == null -> "Поточне значення $actual"
            state == ThresholdState.ABOVE -> "Значення $actual перевищує допустиме ${type.format(limit)}"
            else -> "Значення $actual нижче допустимого ${type.format(limit)}"
        }
    }
}

/** Повідомлення від сервера в тому вигляді, в якому його доставив би push-канал. */
data class PushMessage(val title: String, val body: String, val severity: AlertSeverity)

object PushPayload {
    const val KEY_TITLE = "title"
    const val KEY_BODY = "body"
    const val KEY_SEVERITY = "severity"

    /** Повідомлення без заголовка вважається некоректним і відкидається. */
    fun parse(data: Map<String, String>): PushMessage? {
        val title = data[KEY_TITLE]?.trim().orEmpty()
        if (title.isEmpty()) return null
        val severity = when (data[KEY_SEVERITY]?.trim()?.lowercase()) {
            "critical" -> AlertSeverity.CRITICAL
            else -> AlertSeverity.WARNING
        }
        return PushMessage(title, data[KEY_BODY]?.trim().orEmpty(), severity)
    }
}
