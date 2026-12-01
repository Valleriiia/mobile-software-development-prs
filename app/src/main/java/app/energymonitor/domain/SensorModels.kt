package app.energymonitor.domain

enum class SensorKind(val title: String) {
    TEMPERATURE("Температура"),
    VOLTAGE("Напруга"),
    CURRENT("Струм"),
    LIGHT("Освітленість"),
    MOTION("Рух")
}

enum class SensorOrigin(val title: String) {
    PHONE("Телефон"),
    GRID("Мережа (імітація)")
}

enum class ThresholdState { NORMAL, BELOW, ABOVE }

/**
 * Допустимий діапазон показника. Порожня межа означає, що з цього боку обмеження немає.
 */
data class ThresholdRule(val min: Double? = null, val max: Double? = null) {

    fun classify(value: Double): ThresholdState = when {
        min != null && value < min -> ThresholdState.BELOW
        max != null && value > max -> ThresholdState.ABOVE
        else -> ThresholdState.NORMAL
    }

    /**
     * Наступний стан із гістерезисом: після порушення показник має відійти від межі
     * на [hysteresis] її величини, інакше значення, що коливається біля межі, породжувало б
     * нескінченну серію порушень і відновлень.
     */
    fun next(previous: ThresholdState, value: Double, hysteresis: Double = DEFAULT_HYSTERESIS): ThresholdState {
        val raw = classify(value)
        if (raw != ThresholdState.NORMAL) return raw
        return when (previous) {
            ThresholdState.ABOVE -> if (max != null && value > max - band(max, hysteresis)) ThresholdState.ABOVE else raw
            ThresholdState.BELOW -> if (min != null && value < min + band(min, hysteresis)) ThresholdState.BELOW else raw
            ThresholdState.NORMAL -> raw
        }
    }

    private fun band(limit: Double, hysteresis: Double) = maxOf(kotlin.math.abs(limit), 1.0) * hysteresis

    companion object {
        const val DEFAULT_HYSTERESIS = 0.02

        /** Розбір значень із полів введення; порожнє поле означає відсутність межі. */
        fun parse(minText: String, maxText: String): ParsedRule {
            val min = parseBound(minText) ?: return ParsedRule.Invalid("Мінімум має бути числом")
            val max = parseBound(maxText) ?: return ParsedRule.Invalid("Максимум має бути числом")
            val low = min.value
            val high = max.value
            if (low != null && high != null && low > high) {
                return ParsedRule.Invalid("Мінімум не може бути більшим за максимум")
            }
            return ParsedRule.Valid(ThresholdRule(low, high))
        }

        private class Bound(val value: Double?)

        private fun parseBound(text: String): Bound? {
            val trimmed = text.trim().replace(',', '.')
            if (trimmed.isEmpty()) return Bound(null)
            val number = trimmed.toDoubleOrNull()?.takeIf { it.isFinite() } ?: return null
            return Bound(number)
        }
    }
}

sealed interface ParsedRule {
    data class Valid(val rule: ThresholdRule) : ParsedRule
    data class Invalid(val message: String) : ParsedRule
}

enum class SensorType(
    val title: String,
    val unit: String,
    val kind: SensorKind,
    val origin: SensorOrigin,
    val defaultRule: ThresholdRule,
    val decimals: Int = 1
) {
    BATTERY_TEMPERATURE("Температура батареї", "°C", SensorKind.TEMPERATURE, SensorOrigin.PHONE, ThresholdRule(0.0, 40.0)),
    BATTERY_VOLTAGE("Напруга батареї", "В", SensorKind.VOLTAGE, SensorOrigin.PHONE, ThresholdRule(3.3, 4.5), 2),
    BATTERY_CURRENT("Струм батареї", "мА", SensorKind.CURRENT, SensorOrigin.PHONE, ThresholdRule(null, 2000.0), 0),
    LIGHT("Освітленість", "лк", SensorKind.LIGHT, SensorOrigin.PHONE, ThresholdRule(), 0),
    ACCELERATION("Прискорення", "м/с²", SensorKind.MOTION, SensorOrigin.PHONE, ThresholdRule(null, 15.0)),
    GRID_VOLTAGE("Напруга мережі", "В", SensorKind.VOLTAGE, SensorOrigin.GRID, ThresholdRule(207.0, 253.0)),
    GRID_CURRENT("Струм мережі", "А", SensorKind.CURRENT, SensorOrigin.GRID, ThresholdRule(null, 25.0));

    fun format(value: Double): String = "${value.fmt(decimals)} $unit"
}

data class SensorSample(val type: SensorType, val value: Double, val timestampMillis: Long)

sealed interface SensorUpdate {
    data class Value(val sample: SensorSample) : SensorUpdate
    data class Unavailable(val type: SensorType) : SensorUpdate
}

class SensorUnavailableException(val type: SensorType) :
    RuntimeException("Сенсор недоступний: ${type.title}")

/**
 * Струм батареї в Android повертається в мікроамперах, але частина виробників
 * віддає міліампери. Знак залежить від виробника (розряд може бути і від'ємним, і додатним),
 * тому береться модуль.
 */
fun normalizeBatteryCurrentMilliamps(raw: Int): Double {
    val magnitude = kotlin.math.abs(raw.toDouble())
    return if (magnitude >= MICROAMP_THRESHOLD) magnitude / 1000.0 else magnitude
}

private const val MICROAMP_THRESHOLD = 20_000.0

data class ThresholdTransition(
    val type: SensorType,
    val from: ThresholdState,
    val to: ThresholdState,
    val value: Double,
    val timestampMillis: Long
)

/** Відстежує стан порогів окремо для кожного сенсора й повідомляє лише про його зміни. */
class ThresholdTracker {
    private val states = mutableMapOf<SensorType, ThresholdState>()

    fun accept(sample: SensorSample, rule: ThresholdRule): ThresholdTransition? {
        val previous = states[sample.type] ?: ThresholdState.NORMAL
        val next = rule.next(previous, sample.value)
        states[sample.type] = next
        if (next == previous) return null
        return ThresholdTransition(sample.type, previous, next, sample.value, sample.timestampMillis)
    }
}
