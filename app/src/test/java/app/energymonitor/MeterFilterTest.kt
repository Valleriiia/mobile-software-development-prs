package app.energymonitor

import app.energymonitor.domain.GeoPoint
import app.energymonitor.domain.LoadLevel
import app.energymonitor.domain.Meter
import app.energymonitor.domain.MeterAnalytics
import app.energymonitor.domain.MeterCardData
import app.energymonitor.domain.MeterFilter
import app.energymonitor.domain.MeterQuery
import app.energymonitor.domain.MeterSortKey
import app.energymonitor.domain.MeterStatus
import app.energymonitor.domain.MeterType
import app.energymonitor.domain.ReadingRecord
import app.energymonitor.domain.Tariff
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MeterFilterTest {

    private val tariffs = listOf(Tariff("DAY", 4.0, 24))

    private fun meter(id: String, name: String, building: String, type: MeterType, contract: Double, desc: String = "") =
        Meter(id, name, building, 1, contract, type, desc, GeoPoint(50.0, 30.0))

    private val meters = listOf(
        meter("a", "Щит №1", "Корпус 18", MeterType.SWITCHBOARD, 6.0, "Головний щит"),
        meter("b", "Серверна", "Корпус 18", MeterType.SERVER_ROOM, 6.0, "ДБЖ"),
        meter("c", "Освітлення", "Корпус 18", MeterType.LIGHTING, 2.0),
        meter("d", "Вентиляція", "Корпус 20", MeterType.HVAC, 6.0, "Припливна"),
        meter("e", "Резерв", "Корпус 20", MeterType.OTHER, 4.0) // показників немає
    )

    // Потужності: a = 2.0, b = 4.9 (підвищене), c = 1.0, d = 6.3 (перевантаження)
    private fun reading(label: String, kw: Double) =
        ReadingRecord(label.hashCode().toLong(), label, 1_000L, 200.0, kw * 5.0, 1.0)

    private val cards: List<MeterCardData> = MeterAnalytics.buildCards(
        meters,
        listOf(reading("Щит №1", 2.0), reading("Серверна", 4.9), reading("Освітлення", 1.0), reading("Вентиляція", 6.3)),
        tariffs
    )

    private fun ids(query: MeterQuery) = MeterFilter.apply(cards, query).map { it.meter.id }

    @Test
    fun `порожній запит повертає все, відсортоване за навантаженням`() {
        // навантаження: d 105 %, b 81.7 %, c 50 %, a 33.3 %, e без даних
        assertEquals(listOf("d", "b", "c", "a", "e"), ids(MeterQuery()))
    }

    @Test
    fun `пошук шукає в назві, корпусі, типі та описі без урахування регістру`() {
        assertEquals(listOf("b"), ids(MeterQuery(text = "серв")))
        assertEquals(listOf("d", "e"), ids(MeterQuery(text = "КОРПУС 20", sortKey = MeterSortKey.NAME, descending = false)))
        assertEquals(listOf("a"), ids(MeterQuery(text = "головний")))
        assertEquals(listOf("d"), ids(MeterQuery(text = "вентиляція та клімат")))
    }

    @Test
    fun `значення одного критерію поєднуються через АБО, різні критерії через І`() {
        val types = MeterQuery(types = setOf(MeterType.SWITCHBOARD, MeterType.HVAC), sortKey = MeterSortKey.NAME, descending = false)
        assertEquals(listOf("d", "a"), ids(types))
        // додаємо корпус: тип АБО тип, І корпус 18
        assertEquals(listOf("a"), ids(types.copy(buildings = setOf("Корпус 18"))))
    }

    @Test
    fun `фільтр за рівнем навантаження`() {
        assertEquals(listOf("d"), ids(MeterQuery(levels = setOf(LoadLevel.OVERLOAD))))
        val both = MeterQuery(
            levels = setOf(LoadLevel.WARNING, LoadLevel.OVERLOAD),
            sortKey = MeterSortKey.NAME,
            descending = false
        )
        assertEquals(listOf("d", "b"), ids(both)) // Вентиляція, Серверна
    }

    @Test
    fun `статус відділяє точки з даними від точок без даних`() {
        assertEquals(listOf("e"), ids(MeterQuery(status = MeterStatus.NO_DATA)))
        assertEquals(4, ids(MeterQuery(status = MeterStatus.WITH_DATA)).size)
    }

    @Test
    fun `діапазон потужності виключає точки без показників`() {
        assertEquals(listOf("b", "a"), ids(MeterQuery(minPowerKw = 1.5, maxPowerKw = 5.0, sortKey = MeterSortKey.POWER)))
        assertEquals(listOf("d"), ids(MeterQuery(minPowerKw = 5.0)))
        assertFalse("e" in ids(MeterQuery(minPowerKw = 0.1)))
    }

    @Test
    fun `числове сортування ставить точки без даних в кінець в обох напрямках`() {
        val desc = ids(MeterQuery(sortKey = MeterSortKey.POWER, descending = true))
        val asc = ids(MeterQuery(sortKey = MeterSortKey.POWER, descending = false))
        assertEquals(listOf("d", "b", "a", "c", "e"), desc)
        assertEquals(listOf("c", "a", "b", "d", "e"), asc)
    }

    @Test
    fun `сортування за назвою і типом`() {
        assertEquals(
            listOf("a", "b", "e", "c", "d"),
            ids(MeterQuery(sortKey = MeterSortKey.NAME, descending = true))
        )
        // порядок типів: SWITCHBOARD, SERVER_ROOM, LIGHTING, HVAC, OTHER
        assertEquals(listOf("a", "b", "c", "d", "e"), ids(MeterQuery(sortKey = MeterSortKey.TYPE, descending = false)))
    }

    @Test
    fun `лічильник активних фільтрів і скидання зберігають сортування`() {
        val query = MeterQuery(
            text = "щ", types = setOf(MeterType.HVAC), status = MeterStatus.WITH_DATA,
            minPowerKw = 1.0, sortKey = MeterSortKey.COST, descending = false
        )
        assertEquals(4, query.activeFilterCount)
        val reset = query.withoutFilters()
        assertEquals(0, reset.activeFilterCount)
        assertEquals(MeterSortKey.COST, reset.sortKey)
        assertFalse(reset.descending)
        assertTrue(ids(reset).size == 5)
    }

    @Test
    fun `додаткові параметри вибраної картки беруться з останнього показника`() {
        val card = cards.first { it.meter.id == "b" }
        assertEquals(200.0, card.voltage!!, 1e-9)
        assertEquals(24.5, card.current!!, 1e-9)
        assertEquals(1_000L, card.updatedAtMillis)
    }
}
