package app.energymonitor.domain

import kotlin.math.abs
import kotlin.math.round

/** Оцінка значення показника відносно допустимих меж. */
enum class IndicatorStatus(val title: String) {
    NORMAL("Норма"),
    WARNING("Увага"),
    CRITICAL("Критично")
}

enum class Trend(val title: String) {
    RISING("Зростає"),
    FALLING("Спадає"),
    STEADY("Стабільно")
}

/**
 * Показники анімованої панелі. Напруга, струм і cos(fi) задаються напряму,
 * активна потужність є похідною від них (P = U * I * cos(fi)), але її теж можна
 * задати: тоді змінюється струм (див. [DashboardParams.with]).
 *
 * Межі "норма" і "критично" для напруги відповідають допуску ±10 % від 230 В
 * та межі ±15 %; для струму й потужності критичний поріг дорівнює договірній
 * потужності 6 кВт при 230 В.
 */
enum class Indicator(
    val title: String,
    val unit: String,
    val min: Double,
    val max: Double,
    val step: Double,
    val digits: Int,
    private val normalLow: Double,
    private val normalHigh: Double,
    private val criticalLow: Double,
    private val criticalHigh: Double
) {
    VOLTAGE("Напруга", "В", 180.0, 280.0, 1.0, 0, 207.0, 253.0, 195.0, 265.0),
    CURRENT("Струм", "А", 0.0, 40.0, 0.5, 1, 0.0, 22.0, -1.0, 28.0),
    POWER_FACTOR("cos φ", "", 0.5, 1.0, 0.01, 2, 0.90, 1.0, 0.80, 1.1),
    POWER("Потужність", "кВт", 0.0, 8.0, 0.1, 2, 0.0, EnergyCalculator.CONTRACT_POWER_KW * 0.75, -1.0, EnergyCalculator.CONTRACT_POWER_KW);

    /** Частка шкали 0..1, на якій лежить значення; значення поза шкалою притискається до краю. */
    fun fraction(value: Double): Double = ((value - min) / (max - min)).coerceIn(0.0, 1.0)

    /**
     * Значення за часткою шкали, округлене до кроку: торкання шкали пальцем дає
     * "круглі" числа, а не 229,83 В.
     */
    fun valueAt(fraction: Double): Double {
        val raw = min + fraction.coerceIn(0.0, 1.0) * (max - min)
        return (round(raw / step) * step).coerceIn(min, max)
    }

    fun status(value: Double): IndicatorStatus = when {
        // Для потужності межа "увага" включна лише знизу: рівно 75 % уже є попередженням,
        // як і в EnergyCalculator.loadLevel.
        this == POWER -> when (EnergyCalculator.loadLevel(value)) {
            LoadLevel.NORMAL -> IndicatorStatus.NORMAL
            LoadLevel.WARNING -> IndicatorStatus.WARNING
            LoadLevel.OVERLOAD -> IndicatorStatus.CRITICAL
        }
        value < criticalLow || value > criticalHigh -> IndicatorStatus.CRITICAL
        value < normalLow || value > normalHigh -> IndicatorStatus.WARNING
        else -> IndicatorStatus.NORMAL
    }

    fun format(value: Double): String {
        val number = value.fmt(digits)
        return if (unit.isEmpty()) number else "$number $unit"
    }
}

/** Три первинні параметри мережі; решта показників обчислюється з них. */
data class DashboardParams(
    val voltage: Double = 230.0,
    val current: Double = 16.0,
    val powerFactor: Double = 0.94
) {
    val powerKw: Double
        get() = EnergyCalculator.activePowerKw(MeterReading(voltage, current, powerFactor))

    /** Відсоток від договірної потужності; може перевищувати 100. */
    val loadPercent: Double
        get() = powerKw / EnergyCalculator.CONTRACT_POWER_KW * 100.0

    fun valueOf(indicator: Indicator): Double = when (indicator) {
        Indicator.VOLTAGE -> voltage
        Indicator.CURRENT -> current
        Indicator.POWER_FACTOR -> powerFactor
        Indicator.POWER -> powerKw
    }

    /**
     * Нові параметри після зміни одного показника. Зміна напруги чи cos(fi)
     * лишає струм, тож потужність перераховується. Зміна потужності навпаки
     * шукає струм, який її дає, і притискається до шкали струму: якщо потрібної
     * потужності за такої напруги досягти не можна, фактична потужність
     * виходить меншою за запитану.
     */
    fun with(indicator: Indicator, value: Double): DashboardParams {
        val clamped = value.coerceIn(indicator.min, indicator.max)
        return when (indicator) {
            Indicator.VOLTAGE -> copy(voltage = clamped)
            Indicator.CURRENT -> copy(current = clamped)
            Indicator.POWER_FACTOR -> copy(powerFactor = clamped)
            Indicator.POWER -> {
                val needed = clamped * 1000.0 / (voltage * powerFactor)
                copy(current = needed.coerceIn(Indicator.CURRENT.min, Indicator.CURRENT.max))
            }
        }
    }
}

data class IndicatorStats(val min: Double, val average: Double, val max: Double)

object TrendAnalyzer {
    const val DEFAULT_TOLERANCE = 0.02
    private const val WINDOW = 3

    /**
     * Порівнює середнє останніх трьох значень із середнім трьох попередніх
     * (або всіх попередніх, якщо їх менше). Відносна зміна в межах [tolerance]
     * вважається шумом, щоб стрілка тренду не смикалася від кожного відхилення.
     */
    fun trend(values: List<Double>, tolerance: Double = DEFAULT_TOLERANCE): Trend {
        if (values.size < 2) return Trend.STEADY
        val recent = values.takeLast(WINDOW)
        val previous = values.dropLast(recent.size).takeLast(WINDOW)
        if (previous.isEmpty()) return Trend.STEADY
        val recentAvg = recent.average()
        val previousAvg = previous.average()
        val change = recentAvg - previousAvg
        // Від нульової бази відносна зміна не визначена, тоді рішення за знаком різниці.
        val limit = if (previousAvg == 0.0) 0.0 else abs(previousAvg) * tolerance
        return when {
            change > limit -> Trend.RISING
            change < -limit -> Trend.FALLING
            else -> Trend.STEADY
        }
    }
}

/**
 * Незмінний стан панелі: поточні параметри, історія кожного показника для
 * тренду та міні-графіка, вибраний показник, ознака живого режиму. Усі переходи
 * повертають новий стан, тож їх легко перевіряти без Android і корутин.
 */
data class DashboardState(
    val params: DashboardParams = DashboardParams(),
    val history: Map<Indicator, List<Double>> = snapshotOf(DashboardParams(), emptyMap()),
    val selected: Indicator? = null,
    val live: Boolean = false,
    val error: String? = null
) {
    fun value(indicator: Indicator): Double = params.valueOf(indicator)

    fun status(indicator: Indicator): IndicatorStatus = indicator.status(value(indicator))

    fun trend(indicator: Indicator): Trend = TrendAnalyzer.trend(history[indicator].orEmpty())

    fun stats(indicator: Indicator): IndicatorStats? {
        val values = history[indicator].orEmpty()
        if (values.isEmpty()) return null
        return IndicatorStats(values.min(), values.average(), values.max())
    }

    /** Новий набір параметрів: записується в історію всіх показників одразу. */
    fun withParams(newParams: DashboardParams): DashboardState =
        copy(params = newParams, history = snapshotOf(newParams, history), error = null)

    fun adjust(indicator: Indicator, value: Double): DashboardState =
        withParams(params.with(indicator, value))

    /** Повторне торкання вибраного показника знімає вибір. */
    fun toggleSelection(indicator: Indicator): DashboardState =
        copy(selected = if (selected == indicator) null else indicator)

    companion object {
        const val HISTORY_SIZE = 30

        private fun snapshotOf(
            params: DashboardParams,
            previous: Map<Indicator, List<Double>>
        ): Map<Indicator, List<Double>> =
            Indicator.values().associateWith { indicator ->
                (previous[indicator].orEmpty() + params.valueOf(indicator)).takeLast(HISTORY_SIZE)
            }
    }
}
