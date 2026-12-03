package app.energymonitor.domain

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.floor
import kotlin.math.sin

enum class ChartRange(val title: String, val hours: Int, val bucketHours: Int) {
    DAY("24 години", 24, 1),
    WEEK("7 днів", 24 * 7, 6),
    MONTH("30 днів", 24 * 30, 24)
}

data class EnergyBucket(val startMillis: Long, val energyKwh: Double)

data class ChartStats(
    val totalKwh: Double,
    val averageKwh: Double,
    val peakKwh: Double,
    val peakIndex: Int,
    val minKwh: Double
)

data class ChartSeries(
    val range: ChartRange,
    val buckets: List<EnergyBucket>,
    val labels: List<String>,
    val movingAverage: List<Double>,
    val stats: ChartStats?
)

data class MeterShare(val label: String, val powerKw: Double, val percent: Double)

object EnergyHistory {
    private const val HOUR_MILLIS = 3_600_000L
    const val MOVING_AVERAGE_WINDOW = 3

    /**
     * Годинна енергія об'єкта за [hours] годин, остання година закінчується на межі [endMillis].
     * Профіль повторює добовий (вранішній та вечірній піки), у вихідні навантаження нижче,
     * а розкид детермінований від номера години, тож один і той самий період завжди дає ті самі значення.
     */
    fun hourly(endMillis: Long, hours: Int, peakKw: Double, zone: TimeZone = TimeZone.getDefault()): List<EnergyBucket> {
        val lastStart = floorToHour(endMillis)
        val calendar = Calendar.getInstance(zone)
        return (0 until hours).map { offset ->
            val start = lastStart - (hours - 1 - offset) * HOUR_MILLIS
            calendar.timeInMillis = start
            val hourOfDay = calendar.get(Calendar.HOUR_OF_DAY)
            val weekend = calendar.get(Calendar.DAY_OF_WEEK).let { it == Calendar.SATURDAY || it == Calendar.SUNDAY }
            val kw = peakKw * (ConsumptionSimulator.shapeAt(hourOfDay) + noise(start / HOUR_MILLIS)) *
                (if (weekend) WEEKEND_FACTOR else 1.0)
            EnergyBucket(start, kw.coerceAtLeast(MIN_POWER_KW))
        }
    }

    /** Заміна останньої (поточної) години фактичною потужністю з показників. */
    fun withLivePower(buckets: List<EnergyBucket>, liveKw: Double?): List<EnergyBucket> {
        if (liveKw == null || buckets.isEmpty()) return buckets
        return buckets.dropLast(1) + buckets.last().copy(energyKwh = liveKw)
    }

    /** Складає суміжні години у інтервали; неповний інтервал на початку відкидається. */
    fun bucketize(hourly: List<EnergyBucket>, bucketHours: Int): List<EnergyBucket> {
        if (bucketHours <= 1) return hourly
        val skip = hourly.size % bucketHours
        return hourly.drop(skip).chunked(bucketHours).map { chunk ->
            EnergyBucket(chunk.first().startMillis, chunk.sumOf { it.energyKwh })
        }
    }

    fun movingAverage(values: List<Double>, window: Int): List<Double> =
        values.indices.map { i ->
            val from = maxOf(0, i - window + 1)
            values.subList(from, i + 1).average()
        }

    fun stats(buckets: List<EnergyBucket>): ChartStats? {
        if (buckets.isEmpty()) return null
        val peakIndex = buckets.indices.maxByOrNull { buckets[it].energyKwh } ?: 0
        return ChartStats(
            totalKwh = buckets.sumOf { it.energyKwh },
            averageKwh = buckets.map { it.energyKwh }.average(),
            peakKwh = buckets[peakIndex].energyKwh,
            peakIndex = peakIndex,
            minKwh = buckets.minOf { it.energyKwh }
        )
    }

    fun series(
        range: ChartRange,
        endMillis: Long,
        liveKw: Double?,
        peakKw: Double = DEFAULT_PEAK_KW,
        zone: TimeZone = TimeZone.getDefault()
    ): ChartSeries {
        val hourly = withLivePower(hourly(endMillis, range.hours, peakKw, zone), liveKw)
        val buckets = bucketize(hourly, range.bucketHours)
        return ChartSeries(
            range = range,
            buckets = buckets,
            labels = buckets.map { label(range, it.startMillis, zone) },
            movingAverage = movingAverage(buckets.map { it.energyKwh }, MOVING_AVERAGE_WINDOW),
            stats = stats(buckets)
        )
    }

    fun label(range: ChartRange, startMillis: Long, zone: TimeZone = TimeZone.getDefault()): String {
        val pattern = when (range) {
            ChartRange.DAY -> "HH:mm"
            ChartRange.WEEK -> "dd.MM HH:mm"
            ChartRange.MONTH -> "dd.MM"
        }
        return SimpleDateFormat(pattern, Locale.US).apply { timeZone = zone }.format(Date(startMillis))
    }

    fun describe(series: ChartSeries, index: Int): String? {
        val bucket = series.buckets.getOrNull(index) ?: return null
        val stats = series.stats ?: return null
        val percent = if (stats.averageKwh > 0) bucket.energyKwh / stats.averageKwh * 100 else 0.0
        return "${series.labels[index]}: ${bucket.energyKwh.fmt(1)} кВт·год, ${percent.fmt(0)}% від середнього"
    }

    /** Частка кожної точки обліку в сумарній потужності за її останнім показником. */
    fun shareByMeter(records: List<ReadingRecord>): List<MeterShare> {
        val latest = records.groupBy { it.label }.map { (label, items) ->
            label to items.maxByOrNull { it.timestampMillis }!!.activePowerKw
        }
        val total = latest.sumOf { it.second }
        if (total <= 0.0) return emptyList()
        return latest.sortedByDescending { it.second }
            .map { (label, power) -> MeterShare(label, power, power / total * 100) }
    }

    private fun floorToHour(millis: Long) = Math.floorDiv(millis, HOUR_MILLIS) * HOUR_MILLIS

    private fun noise(hourIndex: Long): Double {
        val x = sin(hourIndex * 12.9898) * 43758.5453
        return (x - floor(x) - 0.5) * NOISE_AMPLITUDE
    }

    private const val WEEKEND_FACTOR = 0.7
    private const val NOISE_AMPLITUDE = 0.12
    private const val MIN_POWER_KW = 0.05
    const val DEFAULT_PEAK_KW = 14.0
}
