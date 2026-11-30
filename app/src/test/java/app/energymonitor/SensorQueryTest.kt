package app.energymonitor

import app.energymonitor.domain.SensorAccumulator
import app.energymonitor.domain.SensorCard
import app.energymonitor.domain.SensorKind
import app.energymonitor.domain.SensorLogRow
import app.energymonitor.domain.SensorQueries
import app.energymonitor.domain.SensorQuery
import app.energymonitor.domain.SensorSample
import app.energymonitor.domain.SensorSort
import app.energymonitor.domain.SensorType
import app.energymonitor.domain.SensorUpdate
import app.energymonitor.domain.ThresholdRule
import app.energymonitor.domain.ThresholdState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SensorQueryTest {

    private fun card(type: SensorType, value: Double?, state: ThresholdState = ThresholdState.NORMAL, at: Long? = 1L) =
        SensorCard(type, value, listOfNotNull(value), state, type.defaultRule, at, available = true)

    private val cards = listOf(
        card(SensorType.BATTERY_TEMPERATURE, 36.0, at = 30),
        card(SensorType.GRID_VOLTAGE, 261.0, ThresholdState.ABOVE, at = 20),
        card(SensorType.BATTERY_VOLTAGE, 4.1, at = 10),
        card(SensorType.GRID_CURRENT, 12.0, at = 40),
        card(SensorType.LIGHT, null, at = null)
    )

    private fun names(result: List<SensorCard>) = result.map { it.type }

    @Test
    fun `порожній запит повертає все за назвою`() {
        val sorted = names(SensorQueries.cards(cards, SensorQuery()))
        assertEquals(
            listOf(
                SensorType.GRID_VOLTAGE, SensorType.GRID_CURRENT, SensorType.LIGHT,
                SensorType.BATTERY_TEMPERATURE, SensorType.BATTERY_VOLTAGE
            ).sortedBy { it.title },
            sorted
        )
    }

    @Test
    fun `фільтр за видом величини`() {
        val query = SensorQuery(kinds = setOf(SensorKind.VOLTAGE))
        assertEquals(
            setOf(SensorType.GRID_VOLTAGE, SensorType.BATTERY_VOLTAGE),
            names(SensorQueries.cards(cards, query)).toSet()
        )
        val two = query.copy(kinds = setOf(SensorKind.VOLTAGE, SensorKind.CURRENT))
        assertEquals(3, SensorQueries.cards(cards, two).size)
    }

    @Test
    fun `діапазон значень діє лише для одного виду величини`() {
        val voltageOnly = SensorQuery(kinds = setOf(SensorKind.VOLTAGE), minValue = 200.0, maxValue = 300.0)
        assertEquals(listOf(SensorType.GRID_VOLTAGE), names(SensorQueries.cards(cards, voltageOnly)))

        val severalKinds = voltageOnly.copy(kinds = setOf(SensorKind.VOLTAGE, SensorKind.CURRENT))
        assertFalse(severalKinds.rangeApplicable)
        assertEquals(3, SensorQueries.cards(cards, severalKinds).size)
    }

    @Test
    fun `діапазон виключає картки без значення`() {
        val query = SensorQuery(kinds = setOf(SensorKind.LIGHT), minValue = 0.0)
        assertTrue(SensorQueries.cards(cards, query).isEmpty())
    }

    @Test
    fun `лише порушення`() {
        val result = SensorQueries.cards(cards, SensorQuery(onlyViolations = true))
        assertEquals(listOf(SensorType.GRID_VOLTAGE), names(result))
    }

    @Test
    fun `сортування за значенням ставить картки без значення в кінець в обох напрямках`() {
        val desc = names(SensorQueries.cards(cards, SensorQuery(sort = SensorSort.VALUE, descending = true)))
        val asc = names(SensorQueries.cards(cards, SensorQuery(sort = SensorSort.VALUE, descending = false)))
        assertEquals(SensorType.GRID_VOLTAGE, desc.first())
        assertEquals(SensorType.LIGHT, desc.last())
        assertEquals(SensorType.BATTERY_VOLTAGE, asc.first())
        assertEquals(SensorType.LIGHT, asc.last())
    }

    @Test
    fun `сортування за станом ставить порушення першими, а за часом найновіші`() {
        val byState = names(SensorQueries.cards(cards, SensorQuery(sort = SensorSort.STATE, descending = true)))
        assertEquals(SensorType.GRID_VOLTAGE, byState.first())
        val byTime = names(SensorQueries.cards(cards, SensorQuery(sort = SensorSort.TIME, descending = true)))
        assertEquals(listOf(SensorType.GRID_CURRENT, SensorType.BATTERY_TEMPERATURE, SensorType.GRID_VOLTAGE), byTime.take(3))
        assertEquals(SensorType.LIGHT, byTime.last())
    }

    @Test
    fun `журнал фільтрується й сортується незалежно від карток`() {
        val rows = listOf(
            SensorLogRow(SensorType.GRID_VOLTAGE, 230.0, 100, ThresholdState.NORMAL),
            SensorLogRow(SensorType.GRID_VOLTAGE, 260.0, 200, ThresholdState.ABOVE),
            SensorLogRow(SensorType.BATTERY_VOLTAGE, 4.0, 300, ThresholdState.NORMAL)
        )
        val newestFirst = SensorQueries.log(rows, SensorQuery(sort = SensorSort.TIME, descending = true))
        assertEquals(listOf(300L, 200L, 100L), newestFirst.map { it.timestampMillis })

        val range = SensorQuery(kinds = setOf(SensorKind.VOLTAGE), minValue = 225.0, sort = SensorSort.TIME, descending = true)
        assertEquals(listOf(200L, 100L), SensorQueries.log(rows, range).map { it.timestampMillis })

        val byValue = SensorQueries.log(rows, SensorQuery(sort = SensorSort.VALUE, descending = true))
        assertEquals(260.0, byValue.first().value, 1e-9)
    }

    @Test
    fun `лічильник активних фільтрів і скидання зберігають сортування`() {
        val query = SensorQuery(
            kinds = setOf(SensorKind.CURRENT), onlyViolations = true, minValue = 1.0,
            sort = SensorSort.VALUE, descending = true
        )
        assertEquals(3, query.activeFilterCount)
        val reset = query.withoutFilters()
        assertEquals(0, reset.activeFilterCount)
        assertEquals(SensorSort.VALUE, reset.sort)
        assertTrue(reset.descending)
    }

    @Test
    fun `накопичувач веде останнє значення, історію та стан порогів`() {
        val rule: (SensorType) -> ThresholdRule = { it.defaultRule }
        var acc = SensorAccumulator()
        fun feed(value: Double, at: Long) {
            acc = acc.accept(SensorUpdate.Value(SensorSample(SensorType.GRID_VOLTAGE, value, at)), rule)
        }

        feed(230.0, 1)
        feed(260.0, 2)
        feed(252.0, 3)

        val card = acc.cards.getValue(SensorType.GRID_VOLTAGE)
        assertEquals(252.0, card.value!!, 1e-9)
        assertEquals(listOf(230.0, 260.0, 252.0), card.history)
        assertEquals(ThresholdState.ABOVE, card.state) // 252 ще в смузі гістерезису
        assertEquals(3, acc.log.size)
        assertEquals(ThresholdState.ABOVE, acc.log.last().state)
    }

    @Test
    fun `історія та журнал обмежені за розміром`() {
        var acc = SensorAccumulator()
        repeat(SensorAccumulator.LOG_SIZE + 50) { i ->
            acc = acc.accept(SensorUpdate.Value(SensorSample(SensorType.GRID_CURRENT, 10.0, i.toLong()))) { it.defaultRule }
        }
        assertEquals(SensorAccumulator.LOG_SIZE, acc.log.size)
        assertEquals(SensorAccumulator.HISTORY_SIZE, acc.cards.getValue(SensorType.GRID_CURRENT).history.size)
        assertEquals(50L, acc.log.first().timestampMillis)
    }

    @Test
    fun `недоступний сенсор позначається без значення, а нові пороги застосовуються до наявних даних`() {
        var acc = SensorAccumulator().accept(SensorUpdate.Unavailable(SensorType.LIGHT)) { it.defaultRule }
        assertFalse(acc.cards.getValue(SensorType.LIGHT).available)

        acc = acc.accept(SensorUpdate.Value(SensorSample(SensorType.GRID_CURRENT, 20.0, 1))) { it.defaultRule }
        assertEquals(ThresholdState.NORMAL, acc.cards.getValue(SensorType.GRID_CURRENT).state)

        val strict: (SensorType) -> ThresholdRule = { ThresholdRule(max = 15.0) }
        acc = acc.reclassify(strict)
        assertEquals(ThresholdState.ABOVE, acc.cards.getValue(SensorType.GRID_CURRENT).state)
        assertEquals(15.0, acc.cards.getValue(SensorType.GRID_CURRENT).rule.max!!, 1e-9)
    }
}
