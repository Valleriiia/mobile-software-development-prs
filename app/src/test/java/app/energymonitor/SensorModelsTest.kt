package app.energymonitor

import app.energymonitor.domain.ParsedRule
import app.energymonitor.domain.SensorType
import app.energymonitor.domain.ThresholdRule
import app.energymonitor.domain.ThresholdState
import app.energymonitor.domain.normalizeBatteryCurrentMilliamps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SensorModelsTest {

    private val grid = ThresholdRule(min = 207.0, max = 253.0)

    @Test
    fun `значення поза межами класифікується як нижче або вище`() {
        assertEquals(ThresholdState.BELOW, grid.classify(200.0))
        assertEquals(ThresholdState.ABOVE, grid.classify(260.0))
        assertEquals(ThresholdState.NORMAL, grid.classify(230.0))
        assertEquals(ThresholdState.NORMAL, grid.classify(207.0))
        assertEquals(ThresholdState.NORMAL, grid.classify(253.0))
    }

    @Test
    fun `відсутня межа не обмежує показник`() {
        val onlyMax = ThresholdRule(max = 40.0)
        assertEquals(ThresholdState.NORMAL, onlyMax.classify(-50.0))
        assertEquals(ThresholdState.ABOVE, onlyMax.classify(41.0))
        assertEquals(ThresholdState.NORMAL, ThresholdRule().classify(1e9))
    }

    @Test
    fun `гістерезис не дає стану миготіти біля межі`() {
        // смуга: 2 % від 253 В, тобто 5.06 В; повернення в норму лише нижче 247.94 В
        var state = grid.next(ThresholdState.NORMAL, 254.0)
        assertEquals(ThresholdState.ABOVE, state)

        state = grid.next(state, 252.0)
        assertEquals(ThresholdState.ABOVE, state)
        state = grid.next(state, 248.5)
        assertEquals(ThresholdState.ABOVE, state)

        state = grid.next(state, 247.0)
        assertEquals(ThresholdState.NORMAL, state)
    }

    @Test
    fun `гістерезис працює і для нижньої межі`() {
        var state = grid.next(ThresholdState.NORMAL, 200.0)
        assertEquals(ThresholdState.BELOW, state)
        state = grid.next(state, 209.0)
        assertEquals(ThresholdState.BELOW, state)
        state = grid.next(state, 212.5)
        assertEquals(ThresholdState.NORMAL, state)
    }

    @Test
    fun `перехід із однієї межі на іншу минає норму`() {
        assertEquals(ThresholdState.ABOVE, grid.next(ThresholdState.BELOW, 300.0))
        assertEquals(ThresholdState.BELOW, grid.next(ThresholdState.ABOVE, 100.0))
    }

    @Test
    fun `розбір порогів із полів введення`() {
        assertEquals(ParsedRule.Valid(ThresholdRule(207.0, 253.0)), ThresholdRule.parse("207", "253"))
        assertEquals(ParsedRule.Valid(ThresholdRule(3.3, null)), ThresholdRule.parse(" 3,3 ", ""))
        assertEquals(ParsedRule.Valid(ThresholdRule()), ThresholdRule.parse("", " "))
    }

    @Test
    fun `некоректні пороги відхиляються з поясненням`() {
        assertTrue(ThresholdRule.parse("abc", "10") is ParsedRule.Invalid)
        assertTrue(ThresholdRule.parse("1", "x") is ParsedRule.Invalid)
        assertTrue(ThresholdRule.parse("50", "10") is ParsedRule.Invalid)
        assertTrue(ThresholdRule.parse("NaN", "") is ParsedRule.Invalid)
        assertTrue(ThresholdRule.parse("", "Infinity") is ParsedRule.Invalid)
    }

    @Test
    fun `струм батареї приводиться до міліампер незалежно від одиниць виробника`() {
        assertEquals(450.0, normalizeBatteryCurrentMilliamps(-450_000), 1e-9) // мікроампери
        assertEquals(450.0, normalizeBatteryCurrentMilliamps(450_000), 1e-9)
        assertEquals(320.0, normalizeBatteryCurrentMilliamps(-320), 1e-9)      // вже міліампери
    }

    @Test
    fun `типові пороги мережі відповідають допуску плюс мінус десять відсотків`() {
        val rule = SensorType.GRID_VOLTAGE.defaultRule
        assertEquals(207.0, rule.min!!, 1e-9)
        assertEquals(253.0, rule.max!!, 1e-9)
    }

    @Test
    fun `значення форматується з одиницями і потрібною точністю`() {
        assertEquals("36.5 °C", SensorType.BATTERY_TEMPERATURE.format(36.54))
        assertEquals("4.12 В", SensorType.BATTERY_VOLTAGE.format(4.1234))
        assertEquals("450 мА", SensorType.BATTERY_CURRENT.format(449.6))
    }
}
