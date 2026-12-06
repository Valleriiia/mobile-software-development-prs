package app.energymonitor

import app.energymonitor.domain.DashboardParams
import app.energymonitor.domain.DashboardState
import app.energymonitor.domain.Indicator
import app.energymonitor.domain.IndicatorStatus
import app.energymonitor.domain.Trend
import app.energymonitor.domain.TrendAnalyzer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DashboardModelsTest {

    @Test
    fun `частка шкали обмежується краями`() {
        assertEquals(0.5, Indicator.VOLTAGE.fraction(230.0), 1e-9)
        assertEquals(0.0, Indicator.VOLTAGE.fraction(100.0), 0.0)
        assertEquals(1.0, Indicator.VOLTAGE.fraction(400.0), 0.0)
    }

    @Test
    fun `значення за часткою округлюється до кроку шкали`() {
        assertEquals(230.0, Indicator.VOLTAGE.valueAt(0.5), 1e-9)
        assertEquals(20.0, Indicator.CURRENT.valueAt(0.4999), 1e-9)
        assertEquals(0.75, Indicator.POWER_FACTOR.valueAt(0.5), 1e-9)
        assertEquals(Indicator.VOLTAGE.max, Indicator.VOLTAGE.valueAt(3.0), 0.0)
        assertEquals(Indicator.VOLTAGE.min, Indicator.VOLTAGE.valueAt(-1.0), 0.0)
    }

    @Test
    fun `статус напруги на межах допуску`() {
        val status = { v: Double -> Indicator.VOLTAGE.status(v) }
        assertEquals(IndicatorStatus.NORMAL, status(230.0))
        assertEquals(IndicatorStatus.NORMAL, status(207.0))
        assertEquals(IndicatorStatus.NORMAL, status(253.0))
        assertEquals(IndicatorStatus.WARNING, status(206.0))
        assertEquals(IndicatorStatus.WARNING, status(254.0))
        assertEquals(IndicatorStatus.WARNING, status(195.0))
        assertEquals(IndicatorStatus.WARNING, status(265.0))
        assertEquals(IndicatorStatus.CRITICAL, status(194.0))
        assertEquals(IndicatorStatus.CRITICAL, status(266.0))
    }

    @Test
    fun `статус потужності збігається з рівнем навантаження`() {
        val status = { p: Double -> Indicator.POWER.status(p) }
        assertEquals(IndicatorStatus.NORMAL, status(4.4))
        assertEquals(IndicatorStatus.WARNING, status(4.5))
        assertEquals(IndicatorStatus.WARNING, status(5.99))
        assertEquals(IndicatorStatus.CRITICAL, status(6.0))
    }

    @Test
    fun `статус cos φ і струму`() {
        assertEquals(IndicatorStatus.NORMAL, Indicator.POWER_FACTOR.status(0.95))
        assertEquals(IndicatorStatus.WARNING, Indicator.POWER_FACTOR.status(0.85))
        assertEquals(IndicatorStatus.CRITICAL, Indicator.POWER_FACTOR.status(0.79))
        assertEquals(IndicatorStatus.NORMAL, Indicator.CURRENT.status(22.0))
        assertEquals(IndicatorStatus.WARNING, Indicator.CURRENT.status(22.5))
        assertEquals(IndicatorStatus.CRITICAL, Indicator.CURRENT.status(28.5))
    }

    @Test
    fun `потужність і завантаження обчислюються з трьох параметрів`() {
        val params = DashboardParams(voltage = 230.0, current = 16.0, powerFactor = 0.94)
        assertEquals(3.4592, params.powerKw, 1e-9)
        assertEquals(57.6533, params.loadPercent, 1e-4)
    }

    @Test
    fun `зміна напруги лишає струм і перераховує потужність`() {
        val params = DashboardParams().with(Indicator.VOLTAGE, 250.0)
        assertEquals(16.0, params.current, 0.0)
        assertEquals(250.0 * 16.0 * 0.94 / 1000.0, params.powerKw, 1e-9)
    }

    @Test
    fun `задана потужність підбирає струм`() {
        val params = DashboardParams().with(Indicator.POWER, 3.45)
        assertEquals(3.45, params.powerKw, 1e-9)
        assertEquals(3450.0 / (230.0 * 0.94), params.current, 1e-9)
    }

    @Test
    fun `недосяжна потужність обмежується шкалою струму`() {
        val params = DashboardParams(voltage = 180.0, current = 5.0, powerFactor = 0.5)
            .with(Indicator.POWER, 8.0)
        assertEquals(Indicator.CURRENT.max, params.current, 0.0)
        assertEquals(3.6, params.powerKw, 1e-9)
    }

    @Test
    fun `значення поза шкалою притискається`() {
        assertEquals(40.0, DashboardParams().with(Indicator.CURRENT, 99.0).current, 0.0)
        assertEquals(0.5, DashboardParams().with(Indicator.POWER_FACTOR, -3.0).powerFactor, 0.0)
    }

    @Test
    fun `тренд зростає і спадає`() {
        assertEquals(Trend.RISING, TrendAnalyzer.trend(listOf(10.0, 10.0, 10.0, 12.0, 12.0, 12.0)))
        assertEquals(Trend.FALLING, TrendAnalyzer.trend(listOf(12.0, 12.0, 12.0, 10.0, 10.0, 10.0)))
    }

    @Test
    fun `відхилення в межах допуску вважається стабільним`() {
        val series = listOf(100.0, 100.0, 100.0, 101.0, 101.0, 101.0)
        assertEquals(Trend.STEADY, TrendAnalyzer.trend(series))
        assertEquals(Trend.RISING, TrendAnalyzer.trend(series, tolerance = 0.005))
    }

    @Test
    fun `замало даних для тренду`() {
        assertEquals(Trend.STEADY, TrendAnalyzer.trend(emptyList()))
        assertEquals(Trend.STEADY, TrendAnalyzer.trend(listOf(5.0)))
        assertEquals(Trend.STEADY, TrendAnalyzer.trend(listOf(10.0, 10.0, 12.0)))
        assertEquals(Trend.RISING, TrendAnalyzer.trend(listOf(10.0, 10.0, 10.0, 14.0)))
    }

    @Test
    fun `від нульової бази будь-яке зростання є трендом`() {
        assertEquals(Trend.RISING, TrendAnalyzer.trend(listOf(0.0, 0.0, 0.0, 1.0, 1.0, 1.0)))
        assertEquals(Trend.STEADY, TrendAnalyzer.trend(listOf(0.0, 0.0, 0.0, 0.0, 0.0, 0.0)))
    }

    @Test
    fun `початковий стан має по одній точці історії кожного показника`() {
        val state = DashboardState()
        Indicator.values().forEach { assertEquals(1, state.history.getValue(it).size) }
        assertEquals(Trend.STEADY, state.trend(Indicator.POWER))
    }

    @Test
    fun `історія обмежена вікном`() {
        var state = DashboardState()
        repeat(50) { i -> state = state.withParams(DashboardParams(voltage = 220.0 + i % 10)) }
        Indicator.values().forEach {
            assertEquals(DashboardState.HISTORY_SIZE, state.history.getValue(it).size)
        }
    }

    @Test
    fun `зміна одного показника записується в історію всіх`() {
        val state = DashboardState().adjust(Indicator.POWER, 5.0)
        assertEquals(2, state.history.getValue(Indicator.CURRENT).size)
        assertEquals(5.0, state.value(Indicator.POWER), 1e-9)
        assertEquals(IndicatorStatus.WARNING, state.status(Indicator.POWER))
    }

    @Test
    fun `статистика за вікном історії`() {
        var state = DashboardState()
        listOf(10.0, 20.0, 30.0).forEach { state = state.adjust(Indicator.CURRENT, it) }
        val stats = state.stats(Indicator.CURRENT)!!
        assertEquals(10.0, stats.min, 0.0)
        assertEquals(30.0, stats.max, 0.0)
        // Разом із початковими 16 А: 16, 10, 20, 30.
        assertEquals(19.0, stats.average, 1e-9)
    }

    @Test
    fun `повторне торкання знімає вибір`() {
        val first = DashboardState().toggleSelection(Indicator.CURRENT)
        assertEquals(Indicator.CURRENT, first.selected)
        assertEquals(Indicator.VOLTAGE, first.toggleSelection(Indicator.VOLTAGE).selected)
        assertNull(first.toggleSelection(Indicator.CURRENT).selected)
    }

    @Test
    fun `нові параметри знімають повідомлення про помилку`() {
        val failed = DashboardState(live = false, error = "Датчик недоступний")
        assertTrue(failed.withParams(DashboardParams()).error == null)
    }
}
