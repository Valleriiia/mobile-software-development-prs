package app.energymonitor.domain

import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

enum class FileFormat(val title: String, val extension: String) {
    CSV("CSV", "csv"),
    JSON("JSON", "json")
}

/**
 * Запис журналу: показання однієї станції в момент часу. Потужність і статус
 * не зберігаються як окремі значення в моделі, а обчислюються з U, I та cos(fi),
 * тому не можуть розійтися з первинними даними.
 */
data class JournalEntry(
    val label: String,
    val timestampMillis: Long,
    val voltage: Double,
    val current: Double,
    val powerFactor: Double,
    val stationType: MeterType
) {
    val powerKw: Double
        get() = EnergyCalculator.activePowerKw(MeterReading(voltage, current, powerFactor))

    val level: LoadLevel
        get() = EnergyCalculator.loadLevel(powerKw)
}

/** Проблема в одному записі файлу: номер рядка CSV або порядковий номер запису JSON. */
data class ParseIssue(val position: Int, val message: String)

/** Результат читання файлу: коректні записи та перелік пропущених із причинами. */
data class ParseResult(val entries: List<JournalEntry>, val issues: List<ParseIssue>)

/** Файл неможливо розібрати цілком: невідомий заголовок або пошкоджена структура. */
class JournalFormatException(message: String) : Exception(message)

/** Межі значень записів. Збігаються з тими, що перевіряє форма додавання показників. */
object JournalValidator {
    const val MAX_LABEL_LENGTH = 60

    /** Пояснення, чому запис недопустимий, або null, якщо все гаразд. */
    fun check(label: String, voltage: Double, current: Double, powerFactor: Double): String? = when {
        label.isBlank() -> "Вкажіть назву станції"
        label.trim().length > MAX_LABEL_LENGTH -> "Назва довша за $MAX_LABEL_LENGTH символів"
        !voltage.isFinite() || voltage !in ReadingValidator.MIN_VOLTAGE..ReadingValidator.MAX_VOLTAGE ->
            "Напруга поза межами ${ReadingValidator.MIN_VOLTAGE.toInt()}–${ReadingValidator.MAX_VOLTAGE.toInt()} В"
        !current.isFinite() || current <= 0.0 || current > ReadingValidator.MAX_CURRENT ->
            "Струм поза межами 0–${ReadingValidator.MAX_CURRENT.toInt()} А"
        !powerFactor.isFinite() || powerFactor !in 0.0..1.0 -> "cos(fi) має бути в межах від 0 до 1"
        else -> null
    }

    /** Число з поля введення: допускає кому як десятковий роздільник і відкидає NaN та нескінченність. */
    fun parseNumber(text: String): Double? =
        text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }
}

/**
 * Час у файлах записується у форматі ISO 8601 за UTC з точністю до секунди:
 * його однаково читають Excel, інші програми та різні часові пояси. Форматер
 * створюється щоразу, бо SimpleDateFormat не потокобезпечний, а файли
 * читаються й пишуться з фонових потоків.
 */
object JournalTime {
    private const val PATTERN = "yyyy-MM-dd'T'HH:mm:ss'Z'"

    private fun formatter() = SimpleDateFormat(PATTERN, Locale.US).apply {
        timeZone = TimeZone.getTimeZone("UTC")
        isLenient = false
    }

    fun format(millis: Long): String = formatter().format(millis)

    /** null, якщо рядок не є повною коректною датою цього формату. */
    fun parse(text: String): Long? {
        val trimmed = text.trim()
        val position = ParsePosition(0)
        val date = formatter().parse(trimmed, position) ?: return null
        // parse() ігнорує зайвий хвіст рядка, а такий запис не має вважатися коректним.
        return if (position.index == trimmed.length) date.time else null
    }

    /** Відкидає частки секунди, які формат файлу не зберігає. */
    fun truncateToSecond(millis: Long): Long = millis / 1000 * 1000
}

/** Діапазон часу з включними межами; null означає відсутність обмеження з цього боку. */
data class DateRange(val fromMillis: Long? = null, val toMillis: Long? = null) {
    operator fun contains(timestamp: Long): Boolean =
        (fromMillis == null || timestamp >= fromMillis) && (toMillis == null || timestamp <= toMillis)

    companion object {
        val ALL = DateRange()
    }
}

enum class PeriodPreset(val title: String, private val hours: Int?) {
    ALL("Увесь час", null),
    DAY("24 години", 24),
    WEEK("7 днів", 24 * 7),
    MONTH("30 днів", 24 * 30);

    fun rangeAt(nowMillis: Long): DateRange =
        if (hours == null) DateRange.ALL else DateRange(nowMillis - hours * HOUR_MILLIS, nowMillis)

    private companion object {
        const val HOUR_MILLIS = 3_600_000L
    }
}

data class RangeInput(val range: DateRange, val error: String?)

object JournalRangeParser {
    private const val PATTERN = "dd.MM.yyyy"

    /**
     * Розбирає дати "дд.ММ.рррр". Початок періоду бере з 00:00 першого дня, кінець —
     * з 23:59:59.999 останнього, тож обидві дати входять у період повністю. Порожнє
     * поле знімає обмеження з відповідного боку.
     */
    fun parse(fromText: String, toText: String, zone: TimeZone = TimeZone.getDefault()): RangeInput {
        val from = if (fromText.isBlank()) null else parseDay(fromText, zone, endOfDay = false)
            ?: return RangeInput(DateRange.ALL, "Початок періоду: дата має вигляд дд.мм.рррр")
        val to = if (toText.isBlank()) null else parseDay(toText, zone, endOfDay = true)
            ?: return RangeInput(DateRange.ALL, "Кінець періоду: дата має вигляд дд.мм.рррр")
        if (from != null && to != null && from > to) {
            return RangeInput(DateRange.ALL, "Початок періоду пізніший за його кінець")
        }
        return RangeInput(DateRange(from, to), null)
    }

    private fun parseDay(text: String, zone: TimeZone, endOfDay: Boolean): Long? {
        val format = SimpleDateFormat(PATTERN, Locale.US).apply {
            timeZone = zone
            isLenient = false
        }
        val trimmed = text.trim()
        val position = ParsePosition(0)
        val date = format.parse(trimmed, position) ?: return null
        if (position.index != trimmed.length) return null
        val calendar = Calendar.getInstance(zone).apply {
            time = date
            if (endOfDay) {
                set(Calendar.HOUR_OF_DAY, 23)
                set(Calendar.MINUTE, 59)
                set(Calendar.SECOND, 59)
                set(Calendar.MILLISECOND, 999)
            }
        }
        return calendar.timeInMillis
    }
}

enum class JournalSort(val title: String) {
    DATE("Дата"),
    POWER("Потужність"),
    STATION_TYPE("Тип станції"),
    LABEL("Назва")
}

/** Умови вибірки записів: період, типи станцій (порожня множина — усі), сортування. */
data class JournalQuery(
    val range: DateRange = DateRange.ALL,
    val types: Set<MeterType> = emptySet(),
    val sort: JournalSort = JournalSort.DATE,
    val descending: Boolean = true
)

data class DayPoint(val dayStartMillis: Long, val averageKw: Double, val peakKw: Double, val count: Int)

data class JournalSummary(
    val count: Int,
    val averageKw: Double,
    val peakKw: Double,
    val peakLabel: String,
    val minKw: Double
)

data class TypeStat(val type: MeterType, val count: Int, val averageKw: Double)

/**
 * Вибірка й підсумки над записами, прочитаними з файлу. Усе це чисті функції:
 * фільтр і сортування застосовуються до вже завантаженого списку, тож зміна
 * періоду чи сортування не читає файл повторно.
 */
object JournalAnalytics {

    fun apply(entries: List<JournalEntry>, query: JournalQuery): List<JournalEntry> {
        val filtered = entries.filter { entry ->
            entry.timestampMillis in query.range &&
                (query.types.isEmpty() || entry.stationType in query.types)
        }
        // Другий і третій ключі роблять порядок однозначним: записи з однаковим
        // основним ключем не міняються місцями при кожному оновленні списку.
        val comparator: Comparator<JournalEntry> = when (query.sort) {
            JournalSort.DATE -> compareBy<JournalEntry> { it.timestampMillis }.thenBy { it.label.lowercase() }
            JournalSort.POWER -> compareBy<JournalEntry> { it.powerKw }.thenBy { it.timestampMillis }
            JournalSort.STATION_TYPE ->
                compareBy<JournalEntry> { it.stationType.ordinal }.thenBy { it.label.lowercase() }.thenBy { it.timestampMillis }
            JournalSort.LABEL -> compareBy<JournalEntry> { it.label.lowercase() }.thenBy { it.timestampMillis }
        }
        return filtered.sortedWith(if (query.descending) comparator.reversed() else comparator)
    }

    fun summary(entries: List<JournalEntry>): JournalSummary? {
        if (entries.isEmpty()) return null
        val peak = entries.maxBy { it.powerKw }
        return JournalSummary(
            count = entries.size,
            averageKw = entries.sumOf { it.powerKw } / entries.size,
            peakKw = peak.powerKw,
            peakLabel = peak.label,
            minKw = entries.minOf { it.powerKw }
        )
    }

    /** Середня й пікова потужність за добами у вибраному часовому поясі, від давніх до нових. */
    fun dailyPoints(entries: List<JournalEntry>, zone: TimeZone = TimeZone.getDefault()): List<DayPoint> {
        val calendar = Calendar.getInstance(zone)
        return entries
            .groupBy { entry ->
                calendar.timeInMillis = entry.timestampMillis
                calendar.set(Calendar.HOUR_OF_DAY, 0)
                calendar.set(Calendar.MINUTE, 0)
                calendar.set(Calendar.SECOND, 0)
                calendar.set(Calendar.MILLISECOND, 0)
                calendar.timeInMillis
            }
            .map { (dayStart, group) ->
                DayPoint(
                    dayStartMillis = dayStart,
                    averageKw = group.sumOf { it.powerKw } / group.size,
                    peakKw = group.maxOf { it.powerKw },
                    count = group.size
                )
            }
            .sortedBy { it.dayStartMillis }
    }

    /** Середня потужність за типами станцій, від найбільшої. */
    fun byType(entries: List<JournalEntry>): List<TypeStat> =
        entries.groupBy { it.stationType }
            .map { (type, group) -> TypeStat(type, group.size, group.sumOf { it.powerKw } / group.size) }
            .sortedByDescending { it.averageKw }
}

/**
 * Детермінований набір записів для перегляду й перевірки функцій без ручного
 * введення: чотири станції, чотири вимірювання на добу, два тижні до [nowMillis].
 * Відхилення розраховуються від номера доби й години, тож повторний виклик дає
 * ті самі значення.
 */
object JournalDemo {
    private data class Station(val label: String, val type: MeterType, val baseCurrent: Double)

    private val stations = listOf(
        Station("Серверна", MeterType.SERVER_ROOM, 24.0),
        Station("Освітлення", MeterType.LIGHTING, 8.0),
        Station("Вентиляція", MeterType.HVAC, 20.0),
        Station("Щит №1", MeterType.SWITCHBOARD, 14.0)
    )
    private val hours = listOf(3, 9, 15, 20)
    private const val DAYS = 14
    private const val DAY_MILLIS = 86_400_000L
    private const val HOUR_MILLIS = 3_600_000L

    fun entries(nowMillis: Long, zone: TimeZone = TimeZone.getDefault()): List<JournalEntry> {
        val calendar = Calendar.getInstance(zone).apply { timeInMillis = nowMillis }
        val todayStart = calendar.apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        return buildList {
            for (day in DAYS - 1 downTo 0) {
                for (hour in hours) {
                    val timestamp = todayStart - day * DAY_MILLIS + hour * HOUR_MILLIS
                    if (timestamp > nowMillis) continue
                    stations.forEachIndexed { index, station ->
                        val noise = ((day * 7 + hour * 3 + index) % 11 - 5) / 50.0
                        add(
                            JournalEntry(
                                label = station.label,
                                timestampMillis = timestamp,
                                voltage = 230.0 + ((day + hour) % 7 - 3),
                                current = (station.baseCurrent * ConsumptionSimulator.shapeAt(hour) * (1 + noise) * 1.2)
                                    .coerceAtLeast(0.5),
                                powerFactor = 0.92 + ((hour + index) % 5) / 100.0,
                                stationType = station.type
                            )
                        )
                    }
                }
            }
        }
    }
}
