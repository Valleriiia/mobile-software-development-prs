package app.energymonitor

import app.energymonitor.domain.JournalFormatException
import app.energymonitor.domain.JournalJson
import app.energymonitor.domain.MeterType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class JournalJsonTest {

    private fun wrap(vararg records: String) = """{"version": 1, "entries": [${records.joinToString(",")}]}"""

    private val good = """{"label":"Серверна","timestamp":"2026-12-01T10:00:00Z","voltage":230,"current":10,
        "powerFactor":0.9,"stationType":"server_room"}"""

    @Test
    fun `запис і читання повертають ті самі дані`() {
        val source = listOf(
            journalEntry(),
            journalEntry(label = "Щит \"А\", поверх 2", time = "2026-12-02T08:30:15Z", type = MeterType.SWITCHBOARD)
        )
        val result = JournalJson.decode(JournalJson.encode(source))
        assertEquals(source, result.entries)
        assertTrue(result.issues.isEmpty())
    }

    @Test
    fun `у файл потрапляють потужність і статус`() {
        val text = JournalJson.encode(listOf(journalEntry(current = 30.0)))
        assertTrue(text.contains("\"powerKw\""))
        assertTrue(text.contains("\"status\": \"OVERLOAD\""))
        assertTrue(text.contains("\"version\": 1"))
    }

    @Test
    fun `потужність і статус із файлу ігноруються`() {
        val record = """{"label":"A","timestamp":"2026-12-01T10:00:00Z","voltage":230,"current":10,
            "powerFactor":0.9,"stationType":"lighting","powerKw":999,"status":"NORMAL"}"""
        val entry = JournalJson.decode(wrap(record)).entries.single()
        assertEquals(2.07, entry.powerKw, 1e-9)
    }

    @Test
    fun `порожній текст є порожнім журналом`() {
        assertTrue(JournalJson.decode("").entries.isEmpty())
        assertTrue(JournalJson.decode("  \n").issues.isEmpty())
        assertTrue(JournalJson.decode(wrap()).entries.isEmpty())
    }

    @Test
    fun `некоректний JSON відхиляє файл`() {
        listOf("{", "not json", "{} трохи тексту", "[1, 2]", "null", """{"version": 1}""", """{"entries": {}}""")
            .forEach { text ->
                try {
                    JournalJson.decode(text)
                    org.junit.Assert.fail("Очікувався JournalFormatException для: $text")
                } catch (e: JournalFormatException) {
                    assertTrue(e.message!!.isNotBlank())
                }
            }
    }

    @Test
    fun `новіша версія файлу відхиляється`() {
        try {
            JournalJson.decode("""{"version": 2, "entries": []}""")
            org.junit.Assert.fail("Очікувався JournalFormatException")
        } catch (e: JournalFormatException) {
            assertTrue(e.message!!.contains("2"))
        }
    }

    @Test
    fun `некоректні записи пропускаються з порядковим номером`() {
        val text = wrap(
            good,
            """{"label":"Без напруги","timestamp":"2026-12-01T10:00:00Z","current":10,"powerFactor":0.9,"stationType":"lighting"}""",
            """{"label":"Рядок замість числа","timestamp":"2026-12-01T10:00:00Z","voltage":"230","current":10,"powerFactor":0.9,"stationType":"lighting"}""",
            """{"label":"Дата","timestamp":"вчора","voltage":230,"current":10,"powerFactor":0.9,"stationType":"lighting"}""",
            """{"label":"Тип","timestamp":"2026-12-01T10:00:00Z","voltage":230,"current":10,"powerFactor":0.9,"stationType":"reactor"}""",
            """{"label":"Діапазон","timestamp":"2026-12-01T10:00:00Z","voltage":230,"current":-5,"powerFactor":0.9,"stationType":"lighting"}""",
            "42",
            good
        )
        val result = JournalJson.decode(text)
        assertEquals(2, result.entries.size)
        assertEquals(listOf(2, 3, 4, 5, 6, 7), result.issues.map { it.position })
    }

    @Test
    fun `назва обрізається по краях`() {
        val record = good.replace("Серверна", "  Серверна  ")
        assertEquals("Серверна", JournalJson.decode(wrap(record)).entries.single().label)
    }
}
