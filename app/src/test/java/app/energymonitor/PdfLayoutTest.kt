package app.energymonitor

import app.energymonitor.domain.DrawOp
import app.energymonitor.domain.PageSpec
import app.energymonitor.domain.PdfPage
import app.energymonitor.domain.PdfPaginator
import app.energymonitor.domain.PdfText
import app.energymonitor.domain.PdfTextStyle
import app.energymonitor.domain.ReportBlock
import app.energymonitor.domain.ReportDocument
import app.energymonitor.domain.TextMeasurer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Умовний шрифт: ширина символу — половина кегля, тож розкладка не залежить від Android. */
private object FakeMeasurer : TextMeasurer {
    override fun width(text: String, style: PdfTextStyle) = text.length * style.size * 0.5f
}

private val spec = PageSpec()

private fun layout(vararg blocks: ReportBlock, title: String = "Звіт") =
    PdfPaginator(FakeMeasurer, spec).layout(ReportDocument(title, "підзаголовок", blocks.toList()))

private fun PdfPage.texts() = ops.filterIsInstance<DrawOp.Text>()

private fun List<PdfPage>.allTexts() = flatMap { it.texts().map { t -> t.text } }

private fun bodyParagraph(words: Int) = ReportBlock.Paragraph((1..words).joinToString(" ") { "слово$it" })

class PdfTextWrapTest {

    private fun wrap(text: String, width: Float) = PdfText.wrap(text, width, PdfTextStyle.BODY, FakeMeasurer)

    @Test
    fun `короткий текст лишається одним рядком`() {
        assertEquals(listOf("один два"), wrap("один два", 500f))
    }

    @Test
    fun `рядки переносяться по словах і не перевищують ширину`() {
        val lines = wrap((1..40).joinToString(" ") { "слово" }, 200f)
        assertTrue(lines.size > 1)
        assertTrue(lines.all { FakeMeasurer.width(it, PdfTextStyle.BODY) <= 200f })
        assertEquals(40, lines.joinToString(" ").split(" ").size)
    }

    @Test
    fun `явні переведення рядка зберігаються`() {
        assertEquals(listOf("а", "б", "", "в"), wrap("а\nб\n\nв", 500f))
    }

    @Test
    fun `слово без пробілів ширше за рядок ламається посимвольно`() {
        val word = "а".repeat(100)
        val lines = wrap("перед $word після", 100f)
        assertTrue(lines.all { FakeMeasurer.width(it, PdfTextStyle.BODY) <= 100f })
        // Жодна літера слова не втрачена: у "перед" і "після" літери "а" немає.
        assertEquals(100, lines.joinToString("").count { it == 'а' })
    }

    @Test
    fun `порожній текст дає один порожній рядок`() {
        assertEquals(listOf(""), wrap("", 100f))
    }
}

class PdfPaginatorTest {

    @Test
    fun `порожній звіт займає одну сторінку із заголовком і нумерацією`() {
        val pages = layout()
        assertEquals(1, pages.size)
        val texts = pages[0].texts().map { it.text }
        assertTrue(texts.contains("Звіт"))
        assertTrue(texts.contains("Сторінка 1 з 1"))
    }

    @Test
    fun `довгий абзац переходить на наступні сторінки без втрат слів`() {
        val pages = layout(bodyParagraph(2500))
        assertTrue("очікувалось кілька сторінок, а їх ${pages.size}", pages.size > 1)
        val words = pages.allTexts().filter { it.startsWith("слово") || it.contains(" слово") }
            .flatMap { it.split(" ") }.filter { it.startsWith("слово") }
        assertEquals(2500, words.size)
    }

    @Test
    fun `нумерація сторінок збігається з кількістю`() {
        val pages = layout(bodyParagraph(2500))
        pages.forEachIndexed { i, page ->
            assertEquals(i + 1, page.number)
            assertTrue(page.texts().any { it.text == "Сторінка ${i + 1} з ${pages.size}" })
        }
    }

    @Test
    fun `увесь вміст лежить у межах полів`() {
        val pages = layout(
            ReportBlock.Heading("Розділ"),
            bodyParagraph(600),
            ReportBlock.Table(
                headers = listOf("А", "Б", "В"),
                rows = (1..120).map { listOf("рядок $it", "x".repeat(60), "$it") },
                weights = listOf(2f, 3f, 1f),
                rightAligned = setOf(2)
            ),
            ReportBlock.BarChart("Графік", (1..30).map { "п$it" }, (1..30).map { it * 1.5 })
        )
        pages.forEach { page ->
            page.ops.forEach { op ->
                when (op) {
                    is DrawOp.Text -> {
                        assertTrue("${op.text} за нижньою межею: ${op.baseline}", op.baseline <= spec.height - spec.margin + 0.5f)
                        assertTrue(op.baseline >= spec.margin)
                    }
                    is DrawOp.Rect -> {
                        assertTrue(op.x >= spec.margin - 0.5f && op.x + op.width <= spec.width - spec.margin + 0.5f)
                        assertTrue(op.y + op.height <= spec.contentBottom + 0.5f)
                    }
                    is DrawOp.Line -> assertTrue(op.x1 >= spec.margin - 0.5f && op.x2 <= spec.width - spec.margin + 0.5f)
                }
            }
        }
    }

    @Test
    fun `шапка таблиці повторюється на кожній сторінці`() {
        val rows = (1..150).map { listOf("запис $it", "значення") }
        val pages = layout(ReportBlock.Table(listOf("Назва", "Значення"), rows, listOf(1f, 1f)))
        assertTrue(pages.size > 1)
        pages.forEach { page -> assertTrue("немає шапки на сторінці ${page.number}", page.texts().any { it.text == "Назва" }) }
    }

    @Test
    fun `кожен рядок таблиці з'являється рівно один раз`() {
        val rows = (1..150).map { listOf("запис-$it", "x") }
        val pages = layout(ReportBlock.Table(listOf("Назва", "Значення"), rows, listOf(1f, 1f)))
        val all = pages.allTexts()
        (1..150).forEach { n -> assertEquals("запис-$n", 1, all.count { it == "запис-$n" }) }
    }

    @Test
    fun `праве вирівнювання числових стовпців`() {
        val pages = layout(ReportBlock.Table(listOf("Назва", "Число"), listOf(listOf("а", "42")), listOf(1f, 1f), setOf(1)))
        val number = pages[0].texts().first { it.text == "42" }
        assertEquals(app.energymonitor.domain.PdfAlign.RIGHT, number.align)
    }

    @Test
    fun `довга комірка обрізається, а не займає сторінку`() {
        val pages = layout(ReportBlock.Table(listOf("А"), listOf(listOf("слово ".repeat(2000))), listOf(1f)))
        assertEquals(1, pages.size)
        assertTrue(pages[0].allTextsContain("…"))
    }

    private fun PdfPage.allTextsContain(part: String) = texts().any { it.text.contains(part) }

    @Test
    fun `заголовок не лишається самотнім унизу сторінки`() {
        // Абзац підібраний так, щоб заголовок опинився за кілька рядків до низу сторінки.
        for (words in 150..400 step 7) {
            val pages = layout(bodyParagraph(words), ReportBlock.Heading("Наступний розділ"), ReportBlock.Paragraph("текст після заголовка"))
            val headingPage = pages.first { page -> page.texts().any { it.text == "Наступний розділ" } }
            val heading = headingPage.texts().first { it.text == "Наступний розділ" }
            val lineBelow = headingPage.texts().any { it.baseline > heading.baseline && !it.text.startsWith("Сторінка") && it.style != PdfTextStyle.SMALL }
            assertTrue("після заголовка немає тексту на сторінці при $words словах", lineBelow)
        }
    }

    @Test
    fun `діаграма не розрізається між сторінками`() {
        for (words in 150..500 step 11) {
            val pages = layout(bodyParagraph(words), ReportBlock.BarChart("Графік", listOf("а", "б", "в"), listOf(1.0, 2.0, 3.0)))
            val chartPages = pages.filter { page -> page.ops.any { it is DrawOp.Rect } }
            assertEquals("діаграма на двох сторінках при $words словах", 1, chartPages.size)
            val rects = chartPages[0].ops.filterIsInstance<DrawOp.Rect>()
            assertEquals(3, rects.size)
            assertTrue(chartPages[0].texts().any { it.text == "Графік" })
        }
    }

    @Test
    fun `розрив сторінки відкриває нову сторінку`() {
        val pages = layout(ReportBlock.Paragraph("перша"), ReportBlock.PageBreak, ReportBlock.Paragraph("друга"))
        assertEquals(2, pages.size)
        assertTrue(pages[1].texts().any { it.text == "друга" })
    }

    @Test
    fun `розрив сторінки на початку нічого не додає`() {
        // Заголовок документа вже зайняв верх першої сторінки, тож розрив одразу після нього дає другу сторінку,
        // але два розриви поспіль не створюють порожніх сторінок.
        val pages = layout(ReportBlock.PageBreak, ReportBlock.PageBreak, ReportBlock.Paragraph("текст"))
        assertEquals(2, pages.size)
        assertTrue(pages.all { page -> page.texts().any { it.text.startsWith("Сторінка") } })
    }

    @Test
    fun `діаграма без даних показує пояснення`() {
        val pages = layout(ReportBlock.BarChart("Порожня", emptyList(), emptyList()))
        assertTrue(pages[0].texts().any { it.text == "Немає даних" })
    }

    @Test
    fun `ключ і значення розміщуються у двох стовпцях`() {
        val pages = layout(ReportBlock.KeyValues(listOf("Об'єкт" to "Серверна", "Автор" to "Валерія")))
        val key = pages[0].texts().first { it.text == "Об'єкт" }
        val value = pages[0].texts().first { it.text == "Серверна" }
        assertTrue(value.x > key.x)
        assertEquals(key.baseline, value.baseline, 0.01f)
    }

    @Test
    fun `верх осі діаграми кругле число не менше максимуму`() {
        assertEquals(1.0, PdfPaginator.niceCeiling(0.0), 0.0)
        assertEquals(1.0, PdfPaginator.niceCeiling(0.7), 1e-9)
        assertEquals(2.0, PdfPaginator.niceCeiling(1.3), 1e-9)
        assertEquals(5.0, PdfPaginator.niceCeiling(3.9), 1e-9)
        assertEquals(10.0, PdfPaginator.niceCeiling(7.2), 1e-9)
        assertEquals(50.0, PdfPaginator.niceCeiling(42.0), 1e-9)
        assertEquals(200.0, PdfPaginator.niceCeiling(110.0), 1e-9)
    }

    @Test
    fun `повторна розкладка того самого документа дає той самий результат`() {
        val document = ReportDocument("Звіт", "п", listOf(bodyParagraph(1000), ReportBlock.Heading("Розділ")))
        val paginator = PdfPaginator(FakeMeasurer, spec)
        assertEquals(paginator.layout(document), paginator.layout(document))
    }
}
