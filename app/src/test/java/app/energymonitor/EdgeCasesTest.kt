package app.energymonitor

import app.energymonitor.domain.EnergyCalculator
import app.energymonitor.domain.JournalCsv
import app.energymonitor.domain.JournalEntry
import app.energymonitor.domain.JournalTime
import app.energymonitor.domain.JournalValidator
import app.energymonitor.domain.LoadLevel
import app.energymonitor.domain.MeterType
import app.energymonitor.domain.PdfPaginator
import app.energymonitor.domain.PdfTextStyle
import app.energymonitor.domain.ReportBlock
import app.energymonitor.domain.ReportDocument
import app.energymonitor.domain.TextMeasurer
import app.energymonitor.domain.asByteSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EdgeCasesTest {

    private val measurer = object : TextMeasurer {
        override fun width(text: String, style: PdfTextStyle) = text.length * style.size * 0.5f
    }

    @Test
    fun `розмір файлу на межах одиниць`() {
        assertEquals("0 Б", 0L.asByteSize())
        assertEquals("1023 Б", 1023L.asByteSize())
        assertEquals("1.0 КБ", 1024L.asByteSize())
        assertEquals("1.0 МБ", (1024L * 1024).asByteSize())
        assertEquals("20.0 МБ", (20L * 1024 * 1024).asByteSize())
        assertEquals("1.0 ГБ", (1024L * 1024 * 1024).asByteSize())
    }

    @Test
    fun `межі рівня навантаження за договірною потужністю`() {
        assertEquals(LoadLevel.NORMAL, EnergyCalculator.loadLevel(0.0))
        assertEquals(LoadLevel.NORMAL, EnergyCalculator.loadLevel(4.4999))
        assertEquals(LoadLevel.WARNING, EnergyCalculator.loadLevel(4.5))
        assertEquals(LoadLevel.WARNING, EnergyCalculator.loadLevel(5.9999))
        assertEquals(LoadLevel.OVERLOAD, EnergyCalculator.loadLevel(6.0))
        assertEquals(LoadLevel.OVERLOAD, EnergyCalculator.loadLevel(1e9))
    }

    @Test
    fun `запис журналу на крайніх допустимих значеннях`() {
        assertNull(JournalValidator.check("A", 100.0, 0.001, 0.0))
        assertNull(JournalValidator.check("A", 400.0, 200.0, 1.0))
        assertNotNull(JournalValidator.check("A", 99.999, 10.0, 0.5))
        assertNotNull(JournalValidator.check("A", 230.0, 200.001, 0.5))
    }

    @Test
    fun `CSV з одним рядком без кінцевого переведення читається`() {
        val text = JournalCsv.HEADER.joinToString(",") + "\nA,2026-12-01T10:00:00Z,230,10,0.9,other"
        assertEquals(1, JournalCsv.decode(text).entries.size)
    }

    @Test
    fun `CSV з лише лапкою після заголовка не падає`() {
        val result = JournalCsv.decode(JournalCsv.HEADER.joinToString(",") + "\n\"")
        assertTrue(result.entries.isEmpty())
        assertEquals(1, result.issues.size)
    }

    @Test
    fun `дуже великий CSV читається без втрат`() {
        val entries = (0 until 5_000).map {
            JournalEntry("Точка $it", 1_700_000_000_000L + it * 1000L, 230.0, 10.0 + it % 20, 0.9, MeterType.OTHER)
        }
        val back = JournalCsv.decode(JournalCsv.encode(entries))
        assertEquals(entries.size, back.entries.size)
        assertEquals(entries.last(), back.entries.last())
    }

    @Test
    fun `дата на межі епохи й далекого майбутнього`() {
        assertEquals(0L, JournalTime.parse("1970-01-01T00:00:00Z"))
        assertNotNull(JournalTime.parse("2099-12-31T23:59:59Z"))
        assertNull(JournalTime.parse("2026-12-31T24:00:00Z"))
        assertNull(JournalTime.parse("2026-12-31T23:60:00Z"))
    }

    @Test
    fun `звіт з одним нескінченним словом у кожній комірці вкладається в сторінку`() {
        val word = "Ш".repeat(500)
        val document = ReportDocument(
            word,
            word,
            listOf(
                ReportBlock.Heading(word),
                ReportBlock.Paragraph(word),
                ReportBlock.KeyValues(listOf(word to word)),
                ReportBlock.Table(listOf(word, word), listOf(listOf(word, word)), listOf(1f, 1f))
            )
        )
        val pages = PdfPaginator(measurer).layout(document)
        assertTrue(pages.isNotEmpty())
        pages.flatMap { it.ops }.filterIsInstance<app.energymonitor.domain.DrawOp.Text>().forEach { text ->
            val width = measurer.width(text.text, text.style)
            assertTrue("«${text.text.take(10)}…» ширше за сторінку", width <= 595f)
        }
    }

    @Test
    fun `діаграма з нульовими й від'ємно малими значеннями`() {
        val doc = ReportDocument("Д", "п", listOf(ReportBlock.BarChart("Нулі", listOf("а", "б"), listOf(0.0, 0.0))))
        val pages = PdfPaginator(measurer).layout(doc)
        assertEquals(1, pages.size)
        assertEquals(1.0, PdfPaginator.niceCeiling(0.0), 0.0)
    }
}
