package app.energymonitor

import app.energymonitor.domain.ChartRange
import app.energymonitor.domain.EnergyBucket
import app.energymonitor.domain.EnergyHistory
import app.energymonitor.domain.ReadingRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class EnergyHistoryTest {

    private val utc = TimeZone.getTimeZone("UTC")

    // середа, 28.10.2026 13:20 UTC
    private val now = java.util.Calendar.getInstance(utc).apply {
        clear()
        set(2026, java.util.Calendar.OCTOBER, 28, 13, 20)
    }.timeInMillis

    @Test
    fun `годинна історія закінчується поточною годиною і має заданий розмір`() {
        val hourly = EnergyHistory.hourly(now, 24, 14.0, utc)
        assertEquals(24, hourly.size)
        assertEquals(now - 20 * 60_000L, hourly.last().startMillis)
        assertTrue(hourly.zipWithNext().all { (a, b) -> b.startMillis - a.startMillis == 3_600_000L })
    }

    @Test
    fun `історія детермінована для одного й того самого періоду`() {
        assertEquals(EnergyHistory.hourly(now, 72, 14.0, utc), EnergyHistory.hourly(now, 72, 14.0, utc))
    }

    @Test
    fun `вечірній пік вищий за нічний мінімум, а вихідні нижчі за будні`() {
        val week = EnergyHistory.hourly(now, 24 * 7, 14.0, utc)
        val byHour = week.groupBy { ((it.startMillis / 3_600_000L) % 24).toInt() }
            .mapValues { (_, items) -> items.map { it.energyKwh }.average() }
        assertTrue(byHour.getValue(18) > byHour.getValue(3) * 2)

        val calendar = java.util.Calendar.getInstance(utc)
        val (weekend, weekday) = week.partition {
            calendar.timeInMillis = it.startMillis
            calendar.get(java.util.Calendar.DAY_OF_WEEK).let { d -> d == java.util.Calendar.SATURDAY || d == java.util.Calendar.SUNDAY }
        }
        assertTrue(weekend.map { it.energyKwh }.average() < weekday.map { it.energyKwh }.average())
    }

    @Test
    fun `інтервали складають енергію суміжних годин`() {
        val hourly = (0 until 12).map { EnergyBucket(it * 3_600_000L, it + 1.0) }
        val buckets = EnergyHistory.bucketize(hourly, 6)
        assertEquals(listOf(21.0, 57.0), buckets.map { it.energyKwh })
        assertEquals(listOf(0L, 6 * 3_600_000L), buckets.map { it.startMillis })
    }

    @Test
    fun `неповний інтервал на початку відкидається`() {
        val hourly = (0 until 14).map { EnergyBucket(it * 3_600_000L, 1.0) }
        val buckets = EnergyHistory.bucketize(hourly, 6)
        assertEquals(2, buckets.size)
        assertEquals(2 * 3_600_000L, buckets.first().startMillis)
    }

    @Test
    fun `сума енергії зберігається після об'єднання в інтервали`() {
        val hourly = EnergyHistory.hourly(now, 24 * 30, 14.0, utc)
        val daily = EnergyHistory.bucketize(hourly, 24)
        assertEquals(30, daily.size)
        assertEquals(hourly.sumOf { it.energyKwh }, daily.sumOf { it.energyKwh }, 1e-6)
    }

    @Test
    fun `ковзне середнє використовує до трьох останніх значень`() {
        val average = EnergyHistory.movingAverage(listOf(3.0, 6.0, 9.0, 12.0), 3)
        assertEquals(listOf(3.0, 4.5, 6.0, 9.0), average)
    }

    @Test
    fun `статистика знаходить пік, мінімум і середнє`() {
        val stats = EnergyHistory.stats(listOf(2.0, 8.0, 5.0, 1.0).mapIndexed { i, v -> EnergyBucket(i.toLong(), v) })!!
        assertEquals(16.0, stats.totalKwh, 1e-9)
        assertEquals(4.0, stats.averageKwh, 1e-9)
        assertEquals(8.0, stats.peakKwh, 1e-9)
        assertEquals(1, stats.peakIndex)
        assertEquals(1.0, stats.minKwh, 1e-9)
        assertNull(EnergyHistory.stats(emptyList()))
    }

    @Test
    fun `поточна година замінюється фактичною потужністю з показників`() {
        val series = EnergyHistory.series(ChartRange.DAY, now, liveKw = 16.55, zone = utc)
        assertEquals(16.55, series.buckets.last().energyKwh, 1e-9)
        val without = EnergyHistory.series(ChartRange.DAY, now, liveKw = null, zone = utc)
        assertTrue(without.buckets.last().energyKwh != 16.55)
    }

    @Test
    fun `діапазони дають очікувану кількість інтервалів і підписів`() {
        val day = EnergyHistory.series(ChartRange.DAY, now, null, zone = utc)
        val week = EnergyHistory.series(ChartRange.WEEK, now, null, zone = utc)
        val month = EnergyHistory.series(ChartRange.MONTH, now, null, zone = utc)
        assertEquals(24, day.buckets.size)
        assertEquals(28, week.buckets.size)
        assertEquals(30, month.buckets.size)
        assertEquals("13:00", day.labels.last())
        assertEquals("28.10 08:00", week.labels.last())
        assertEquals("27.10", month.labels.last()) // останній інтервал охоплює 27.10 14:00 - 28.10 13:00
        assertEquals(day.buckets.size, day.movingAverage.size)
    }

    @Test
    fun `опис вибраного стовпчика порівнює його із середнім`() {
        val series = EnergyHistory.series(ChartRange.DAY, now, liveKw = 10.0, zone = utc)
        val text = EnergyHistory.describe(series, series.buckets.lastIndex)!!
        assertTrue(text.startsWith("13:00: 10.0 кВт·год, "))
        assertTrue(text.endsWith("% від середнього"))
        assertNull(EnergyHistory.describe(series, 99))
    }

    @Test
    fun `частка точки обліку рахується за останнім показником`() {
        fun record(label: String, at: Long, amps: Double) = ReadingRecord(0, label, at, 200.0, amps, 1.0)
        val shares = EnergyHistory.shareByMeter(
            listOf(
                record("Щит", 1, 5.0), record("Щит", 5, 10.0), // 2.0 кВт останній
                record("Серверна", 2, 20.0)                     // 4.0 кВт
            )
        )
        assertEquals(listOf("Серверна", "Щит"), shares.map { it.label })
        assertEquals(66.666, shares[0].percent, 0.01)
        assertEquals(100.0, shares.sumOf { it.percent }, 1e-9)
        assertTrue(EnergyHistory.shareByMeter(emptyList()).isEmpty())
    }
}
