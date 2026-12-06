package app.energymonitor

import app.energymonitor.domain.ChartRange
import app.energymonitor.domain.DrawOp
import app.energymonitor.domain.EnergyHistory
import app.energymonitor.domain.PdfPaginator
import app.energymonitor.domain.PdfTextStyle
import app.energymonitor.domain.ReadingRecord
import app.energymonitor.domain.ReportBlock
import app.energymonitor.domain.ReportBuilder
import app.energymonitor.domain.ReportDocument
import app.energymonitor.domain.ReportRequest
import app.energymonitor.domain.ReportSection
import app.energymonitor.domain.TextMeasurer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

private val UTC: TimeZone = TimeZone.getTimeZone("UTC")
private const val NOW = 1_796_000_000_000L // 2026-11-30 у UTC, значення не важливе, головне — фіксоване

private fun record(label: String, minutesAgo: Int, current: Double = 10.0, pf: Double = 0.9, voltage: Double = 230.0) =
    ReadingRecord(label = label, timestampMillis = NOW - minutesAgo * 60_000L, voltage = voltage, current = current, powerFactor = pf)

private fun request(
    sections: Set<ReportSection> = ReportSection.values().toSet(),
    objectLabel: String? = null,
    title: String = "Звіт за листопад",
    author: String = "Валерія",
    notes: String = "",
    range: ChartRange = ChartRange.DAY
) = ReportRequest(title, author, objectLabel, range, sections, notes)

private fun build(request: ReportRequest, readings: List<ReadingRecord>): ReportDocument =
    ReportBuilder.build(request, readings, EnergyHistory.series(request.range, NOW, null, zone = UTC), NOW, UTC)

private fun ReportDocument.headings() = blocks.filterIsInstance<ReportBlock.Heading>().map { it.text }

private fun ReportDocument.paragraphs() = blocks.filterIsInstance<ReportBlock.Paragraph>().map { it.text }

private val sample = listOf(
    record("Серверна", 10, current = 22.0),   // 4.554 кВт — підвищене
    record("Серверна", 70, current = 10.0),   // 2.07 кВт
    record("Освітлення", 30, current = 5.0),  // 1.035 кВт
    record("Щит", 5, current = 30.0)          // 6.21 кВт — перевантаження
)

class ReportBuilderTest {

    @Test
    fun `звіт починається із загальних відомостей`() {
        val doc = build(request(), sample)
        assertEquals("Загальні відомості", doc.headings().first())
        val info = doc.blocks.filterIsInstance<ReportBlock.KeyValues>().first().rows.toMap()
        assertEquals("Усі точки обліку", info["Об'єкт"])
        assertEquals("Валерія", info["Автор"])
        assertEquals("24 години", info["Період графіка"])
        assertEquals("6.0 кВт", info["Договірна потужність"])
    }

    @Test
    fun `порожній автор не потрапляє у відомості`() {
        val info = build(request(author = "  "), sample).blocks.filterIsInstance<ReportBlock.KeyValues>().first().rows.toMap()
        assertFalse(info.containsKey("Автор"))
    }

    @Test
    fun `розділи йдуть у сталому порядку і лише вибрані`() {
        val doc = build(request(sections = setOf(ReportSection.NOTES, ReportSection.SUMMARY)), sample)
        assertEquals(
            listOf("Загальні відомості", "Ключові показники", "Висновки", "Методика розрахунку"),
            doc.headings()
        )
    }

    @Test
    fun `методика завжди в кінці`() {
        val doc = build(request(sections = emptySet()), sample)
        assertEquals("Методика розрахунку", doc.headings().last())
        assertTrue(doc.paragraphs().last().contains("P = U · I · cos φ"))
    }

    @Test
    fun `підсумок рахує піки й перевантаження`() {
        val doc = build(request(sections = setOf(ReportSection.SUMMARY)), sample)
        val rows = doc.blocks.filterIsInstance<ReportBlock.KeyValues>()[1].rows.toMap()
        assertEquals("4", rows["Кількість показників"])
        assertEquals("6.21 кВт (Щит)", rows["Пікова потужність"])
        assertEquals("1 показників", rows["Перевантаження"])
        assertEquals("1 показників", rows["Підвищене навантаження"])
        assertTrue(doc.paragraphs().any { it.contains("перевищено") })
    }

    @Test
    fun `без показників підсумок пояснює, чому порожній`() {
        val doc = build(request(sections = setOf(ReportSection.SUMMARY, ReportSection.READINGS)), emptyList())
        assertTrue(doc.paragraphs().any { it.contains("показників ще немає") })
        assertTrue(doc.paragraphs().any { it == "Показників немає." })
    }

    @Test
    fun `таблиця показників від нових до старих`() {
        val doc = build(request(sections = setOf(ReportSection.READINGS)), sample)
        val table = doc.blocks.filterIsInstance<ReportBlock.Table>().single()
        assertEquals(listOf("Щит", "Серверна", "Освітлення", "Серверна"), table.rows.map { it[1] })
        assertEquals(table.headers.size, table.weights.size)
        assertTrue(table.rows.all { it.size == table.headers.size })
        assertEquals(listOf("230", "30.0", "0.90", "6.21", "Перевантаження"), table.rows.first().drop(2))
    }

    @Test
    fun `довга таблиця обмежується із приміткою`() {
        val many = (1..ReportBuilder.MAX_TABLE_ROWS + 20).map { record("Точка", it) }
        val doc = build(request(sections = setOf(ReportSection.READINGS)), many)
        assertEquals(ReportBuilder.MAX_TABLE_ROWS, doc.blocks.filterIsInstance<ReportBlock.Table>().single().rows.size)
        assertTrue(doc.paragraphs().any { it.contains("${many.size}") })
    }

    @Test
    fun `фільтр за об'єктом діє на підсумок і таблицю, а розподіл бачить усі точки`() {
        val doc = build(request(objectLabel = "Серверна"), sample)
        val tables = doc.blocks.filterIsInstance<ReportBlock.Table>()
        assertEquals(2, tables[0].rows.size)
        assertTrue(tables[0].rows.all { it[1] == "Серверна" })
        assertEquals(3, tables[1].rows.size)
        val info = doc.blocks.filterIsInstance<ReportBlock.KeyValues>().first().rows.toMap()
        assertEquals("Серверна", info["Об'єкт"])
        assertTrue(doc.subtitle.startsWith("Серверна"))
    }

    @Test
    fun `діаграма споживання відповідає ряду`() {
        val request = request(sections = setOf(ReportSection.CHART), range = ChartRange.WEEK)
        val doc = build(request, sample)
        val chart = doc.blocks.filterIsInstance<ReportBlock.BarChart>().single()
        val series = EnergyHistory.series(ChartRange.WEEK, NOW, null, zone = UTC)
        assertEquals(series.buckets.size, chart.values.size)
        assertEquals(chart.labels.size, chart.values.size)
        assertTrue(doc.paragraphs().any { it.startsWith("Разом за період") })
    }

    @Test
    fun `розподіл за точками містить таблицю і діаграму`() {
        val doc = build(request(sections = setOf(ReportSection.SHARES)), sample)
        val table = doc.blocks.filterIsInstance<ReportBlock.Table>().single()
        assertEquals(listOf("Щит", "Серверна", "Освітлення"), table.rows.map { it[0] })
        assertEquals(1, doc.blocks.filterIsInstance<ReportBlock.BarChart>().size)
        val percent = table.rows.sumOf { it[2].toDouble() }
        assertEquals(100.0, percent, 0.2)
    }

    @Test
    fun `висновки розбиваються на абзаци`() {
        val doc = build(request(sections = setOf(ReportSection.NOTES), notes = "Перший абзац.\nПродовження.\n\n  Другий абзац.  \n\n\n"), sample)
        val notes = doc.paragraphs().filter { it.contains("абзац") }
        assertEquals(listOf("Перший абзац.\nПродовження.", "Другий абзац."), notes)
    }

    @Test
    fun `порожні висновки замінюються поясненням`() {
        val doc = build(request(sections = setOf(ReportSection.NOTES), notes = "   \n\n "), sample)
        assertTrue(doc.paragraphs().contains("Висновки автором не додано."))
    }

    @Test
    fun `порожня назва замінюється типовою`() {
        assertEquals("Звіт про енергоспоживання", build(request(title = "   "), sample).title)
        assertEquals("Звіт за листопад", build(request(title = "  Звіт за листопад "), sample).title)
    }

    @Test
    fun `ім'я файлу очищене і містить мітку часу`() {
        val name = ReportBuilder.fileName("Звіт: щит №1 / 2026?", NOW, UTC)
        assertTrue(name, name.endsWith(".pdf"))
        assertTrue(name, name.matches(Regex("[^\\\\/:*?\"<>| ]+_\\d{8}_\\d{4}\\.pdf")))
        assertEquals(ReportBuilder.fileName("Звіт", NOW, UTC), ReportBuilder.fileName("Звіт", NOW, UTC))
        assertTrue(ReportBuilder.fileName("   ", NOW, UTC).startsWith("Звіт_"))
    }

    @Test
    fun `повний звіт за великим набором даних розкладається на кілька сторінок`() {
        val many = (1..400).map { record("Точка ${it % 7}", it, current = 5.0 + it % 30) }
        val doc = build(request(notes = "Висновок."), many)
        val measurer = object : TextMeasurer {
            override fun width(text: String, style: PdfTextStyle) = text.length * style.size * 0.5f
        }
        val pages = PdfPaginator(measurer).layout(doc)
        assertTrue(pages.size > 3)
        val texts = pages.flatMap { it.ops }.filterIsInstance<DrawOp.Text>().map { it.text }
        assertTrue(texts.contains("Методика розрахунку"))
        assertTrue(texts.contains("Сторінка ${pages.size} з ${pages.size}"))
    }
}
