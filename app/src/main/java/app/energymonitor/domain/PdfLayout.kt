package app.energymonitor.domain

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow

/** Розмір сторінки в пунктах (1/72 дюйма). За замовчуванням A4. */
data class PageSpec(
    val width: Float = 595f,
    val height: Float = 842f,
    val margin: Float = 48f,
    val footerHeight: Float = 28f
) {
    val contentWidth: Float get() = width - 2 * margin
    val contentTop: Float get() = margin
    val contentBottom: Float get() = height - margin - footerHeight
}

enum class PdfTextStyle(val size: Float, val bold: Boolean) {
    TITLE(22f, true),
    SUBTITLE(11f, false),
    H1(15f, true),
    H2(12.5f, true),
    BODY(10.5f, false),
    BODY_BOLD(10.5f, true),
    SMALL(8.5f, false),
    TABLE_HEADER(9.5f, true),
    TABLE_CELL(9.5f, false)
}

object PdfColors {
    const val TEXT = 0xFF1B1B1F.toInt()
    const val MUTED = 0xFF5C5F66.toInt()
    const val RULE = 0xFFC4C7CF.toInt()
    const val HEADER_BG = 0xFFE3E8F2.toInt()
    const val ZEBRA = 0xFFF5F7FB.toInt()
    const val BAR = 0xFF2E6FDB.toInt()
    const val ACCENT = 0xFF0B4F9C.toInt()
}

enum class PdfAlign { LEFT, CENTER, RIGHT }

/** Вимірювач тексту. Реальна реалізація спирається на Paint, у тестах підставляється проста модель. */
interface TextMeasurer {
    fun width(text: String, style: PdfTextStyle): Float
    fun lineHeight(style: PdfTextStyle): Float = style.size * 1.4f
}

/** Примітиви малювання вже з координатами на сторінці; renderer лише відтворює їх. */
sealed interface DrawOp {
    /** [baseline] — вертикальна позиція нижньої лінії літер, [x] — ліва, права чи середня точка залежно від [align]. */
    data class Text(
        val x: Float,
        val baseline: Float,
        val text: String,
        val style: PdfTextStyle,
        val color: Int = PdfColors.TEXT,
        val align: PdfAlign = PdfAlign.LEFT
    ) : DrawOp

    data class Line(
        val x1: Float,
        val y1: Float,
        val x2: Float,
        val y2: Float,
        val thickness: Float = 0.7f,
        val color: Int = PdfColors.RULE
    ) : DrawOp

    data class Rect(val x: Float, val y: Float, val width: Float, val height: Float, val color: Int) : DrawOp
}

data class PdfPage(val number: Int, val ops: List<DrawOp>)

object PdfText {

    /**
     * Розбиває текст на рядки не ширші за [maxWidth]. Явні переведення рядка
     * зберігаються, слово ширше за рядок ламається посимвольно, інакше довга назва без
     * пробілів вилізла б за поле сторінки.
     */
    fun wrap(text: String, maxWidth: Float, style: PdfTextStyle, measurer: TextMeasurer): List<String> {
        val result = mutableListOf<String>()
        text.split('\n').forEach { paragraph ->
            var line = ""
            paragraph.split(' ').filter { it.isNotEmpty() }.forEach { word ->
                var rest = word
                while (measurer.width(rest, style) > maxWidth && rest.length > 1) {
                    // Слово, що не вміщується навіть у порожній рядок, ламається посимвольно,
                    // а початий рядок перед цим закривається.
                    if (line.isNotEmpty()) {
                        result += line
                        line = ""
                    }
                    var cut = rest.length - 1
                    while (cut > 1 && measurer.width(rest.substring(0, cut), style) > maxWidth) cut--
                    result += rest.substring(0, cut)
                    rest = rest.substring(cut)
                }
                val candidate = if (line.isEmpty()) rest else "$line $rest"
                if (line.isNotEmpty() && measurer.width(candidate, style) > maxWidth) {
                    result += line
                    line = rest
                } else {
                    line = candidate
                }
            }
            result += line
        }
        return result
    }
}

/**
 * Розкладає [ReportDocument] по сторінках. Алгоритм послідовний: курсор рухається
 * згори вниз, а коли наступний елемент не вміщується, відкривається нова сторінка.
 * Правила, що дають звіту пристойний вигляд:
 *  - заголовок не лишається внизу сторінки без тексту після нього;
 *  - рядок таблиці не розривається, а на новій сторінці повторюється шапка;
 *  - діаграма ніколи не розрізається між сторінками;
 *  - абзаци переносяться по рядках.
 * Усе обчислюється заздалегідь у [DrawOp], тому нумерація "Сторінка N з M" відома до малювання.
 */
class PdfPaginator(
    private val measurer: TextMeasurer,
    private val spec: PageSpec = PageSpec()
) {
    private val pages = mutableListOf<MutableList<DrawOp>>()
    private var ops = mutableListOf<DrawOp>()
    private var y = 0f

    fun layout(document: ReportDocument): List<PdfPage> {
        pages.clear()
        startPage()
        drawTitle(document)
        document.blocks.forEach { block ->
            when (block) {
                is ReportBlock.Heading -> heading(block)
                is ReportBlock.Paragraph -> paragraph(block.text)
                is ReportBlock.KeyValues -> keyValues(block)
                is ReportBlock.Table -> table(block)
                is ReportBlock.BarChart -> barChart(block)
                ReportBlock.PageBreak -> if (y > spec.contentTop) startPage()
            }
        }
        return finish(document)
    }

    private fun startPage() {
        ops = mutableListOf()
        pages += ops
        y = spec.contentTop
    }

    /** Гарантує, що нижче по сторінці є [height] вільного місця, інакше відкриває нову. */
    private fun ensureSpace(height: Float) {
        if (y + height > spec.contentBottom && y > spec.contentTop) startPage()
    }

    private fun text(x: Float, top: Float, value: String, style: PdfTextStyle, color: Int = PdfColors.TEXT, align: PdfAlign = PdfAlign.LEFT) {
        ops += DrawOp.Text(x, top + style.size, value, style, color, align)
    }

    private fun drawTitle(document: ReportDocument) {
        val width = spec.contentWidth
        PdfText.wrap(document.title, width, PdfTextStyle.TITLE, measurer).forEach { line ->
            text(spec.margin, y, line, PdfTextStyle.TITLE, PdfColors.ACCENT)
            y += measurer.lineHeight(PdfTextStyle.TITLE)
        }
        PdfText.wrap(document.subtitle, width, PdfTextStyle.SUBTITLE, measurer).forEach { line ->
            text(spec.margin, y, line, PdfTextStyle.SUBTITLE, PdfColors.MUTED)
            y += measurer.lineHeight(PdfTextStyle.SUBTITLE)
        }
        y += 4f
        ops += DrawOp.Line(spec.margin, y, spec.width - spec.margin, y, thickness = 1.5f, color = PdfColors.ACCENT)
        y += 14f
    }

    private fun heading(block: ReportBlock.Heading) {
        val style = if (block.level == 1) PdfTextStyle.H1 else PdfTextStyle.H2
        val lineHeight = measurer.lineHeight(style)
        val before = if (y > spec.contentTop) 12f else 0f
        // Разом із заголовком мають поміститися ще два рядки тексту.
        ensureSpace(before + lineHeight + 8f + 2 * measurer.lineHeight(PdfTextStyle.BODY))
        if (y > spec.contentTop) y += before
        PdfText.wrap(block.text, spec.contentWidth, style, measurer).forEach { line ->
            text(spec.margin, y, line, style, PdfColors.ACCENT)
            y += lineHeight
        }
        if (block.level == 1) {
            ops += DrawOp.Line(spec.margin, y + 1f, spec.width - spec.margin, y + 1f)
            y += 8f
        } else {
            y += 4f
        }
    }

    private fun paragraph(value: String) {
        val lineHeight = measurer.lineHeight(PdfTextStyle.BODY)
        PdfText.wrap(value, spec.contentWidth, PdfTextStyle.BODY, measurer).forEach { line ->
            ensureSpace(lineHeight)
            text(spec.margin, y, line, PdfTextStyle.BODY)
            y += lineHeight
        }
        y += 6f
    }

    private fun keyValues(block: ReportBlock.KeyValues) {
        val keyWidth = spec.contentWidth * 0.38f
        val valueWidth = spec.contentWidth - keyWidth - 8f
        val lineHeight = measurer.lineHeight(PdfTextStyle.BODY)
        block.rows.forEach { (key, value) ->
            val valueLines = PdfText.wrap(value, valueWidth, PdfTextStyle.BODY, measurer)
            val keyLines = PdfText.wrap(key, keyWidth - 8f, PdfTextStyle.BODY_BOLD, measurer)
            val height = max(valueLines.size, keyLines.size).coerceAtLeast(1) * lineHeight
            ensureSpace(height + 3f)
            keyLines.forEachIndexed { i, line ->
                text(spec.margin, y + i * lineHeight, line, PdfTextStyle.BODY_BOLD, PdfColors.MUTED)
            }
            valueLines.forEachIndexed { i, line -> text(spec.margin + keyWidth, y + i * lineHeight, line, PdfTextStyle.BODY) }
            y += height
            ops += DrawOp.Line(spec.margin, y + 1f, spec.width - spec.margin, y + 1f, thickness = 0.4f)
            y += 3f
        }
        y += 6f
    }

    private fun table(block: ReportBlock.Table) {
        val padding = 4f
        val totalWeight = block.weights.sum()
        val widths = block.weights.map { it / totalWeight * spec.contentWidth }
        val lineHeight = measurer.lineHeight(PdfTextStyle.TABLE_CELL)

        fun cellLines(text: String, column: Int, style: PdfTextStyle): List<String> {
            val lines = PdfText.wrap(text, widths[column] - 2 * padding, style, measurer)
            // Дуже довгий вміст комірки обрізається, щоб один рядок не зайняв усю сторінку.
            return if (lines.size > MAX_CELL_LINES) lines.take(MAX_CELL_LINES - 1) + (lines[MAX_CELL_LINES - 1].dropLast(1) + "…") else lines
        }

        fun drawRow(cells: List<String>, style: PdfTextStyle, background: Int?) {
            val lines = cells.mapIndexed { column, cell -> cellLines(cell, column, style) }
            val height = lines.maxOf { it.size }.coerceAtLeast(1) * lineHeight + 2 * padding
            if (background != null) ops += DrawOp.Rect(spec.margin, y, spec.contentWidth, height, background)
            var x = spec.margin
            lines.forEachIndexed { column, columnLines ->
                val right = column in block.rightAligned
                columnLines.forEachIndexed { i, line ->
                    val textX = if (right) x + widths[column] - padding else x + padding
                    text(textX, y + padding + i * lineHeight, line, style, align = if (right) PdfAlign.RIGHT else PdfAlign.LEFT)
                }
                x += widths[column]
            }
            y += height
            ops += DrawOp.Line(spec.margin, y, spec.width - spec.margin, y, thickness = 0.4f)
        }

        fun rowHeight(cells: List<String>, style: PdfTextStyle) =
            cells.mapIndexed { column, cell -> cellLines(cell, column, style).size }.max().coerceAtLeast(1) * lineHeight + 2 * padding

        fun header() = drawRow(block.headers, PdfTextStyle.TABLE_HEADER, PdfColors.HEADER_BG)

        // Шапка не залишається сама внизу сторінки: разом із нею має вміститися перший рядок.
        ensureSpace(rowHeight(block.headers, PdfTextStyle.TABLE_HEADER) + (block.rows.firstOrNull()?.let { rowHeight(it, PdfTextStyle.TABLE_CELL) } ?: 0f))
        header()
        block.rows.forEachIndexed { index, row ->
            if (y + rowHeight(row, PdfTextStyle.TABLE_CELL) > spec.contentBottom) {
                startPage()
                header()
            }
            drawRow(row, PdfTextStyle.TABLE_CELL, if (index % 2 == 1) PdfColors.ZEBRA else null)
        }
        y += 10f
    }

    private fun barChart(block: ReportBlock.BarChart) {
        val titleHeight = measurer.lineHeight(PdfTextStyle.H2) + 4f
        val plotHeight = CHART_PLOT_HEIGHT
        val labelsHeight = 24f
        ensureSpace(titleHeight + plotHeight + labelsHeight + 12f)

        PdfText.wrap(block.title, spec.contentWidth, PdfTextStyle.H2, measurer).take(1).forEach { line ->
            text(spec.margin, y, line, PdfTextStyle.H2)
        }
        y += titleHeight

        if (block.values.isEmpty()) {
            text(spec.margin, y, "Немає даних", PdfTextStyle.BODY, PdfColors.MUTED)
            y += plotHeight + labelsHeight + 12f
            return
        }

        val axisWidth = 36f
        val plotLeft = spec.margin + axisWidth
        val plotWidth = spec.contentWidth - axisWidth
        val top = y
        val bottom = top + plotHeight
        val maxValue = niceCeiling(block.values.max())

        // Сітка: нульова, середня й верхня горизонталі з підписами осі.
        listOf(0.0, 0.5, 1.0).forEach { part ->
            val lineY = bottom - (plotHeight * part).toFloat()
            ops += DrawOp.Line(plotLeft, lineY, plotLeft + plotWidth, lineY, thickness = 0.4f)
            text(plotLeft - 4f, lineY - PdfTextStyle.SMALL.size / 2f, (maxValue * part).fmt(if (maxValue < 10) 1 else 0), PdfTextStyle.SMALL, PdfColors.MUTED, PdfAlign.RIGHT)
        }

        val slot = plotWidth / block.values.size
        val barWidth = slot * 0.7f
        val showValues = block.values.size <= MAX_LABELED_BARS
        block.values.forEachIndexed { i, value ->
            val barHeight = (value / maxValue * plotHeight).toFloat()
            val left = plotLeft + i * slot + (slot - barWidth) / 2f
            ops += DrawOp.Rect(left, bottom - barHeight, barWidth, barHeight, PdfColors.BAR)
            if (showValues) {
                text(left + barWidth / 2f, bottom - barHeight - PdfTextStyle.SMALL.size - 2f, value.fmt(1), PdfTextStyle.SMALL, PdfColors.MUTED, PdfAlign.CENTER)
            }
        }

        // Підписи осі X проріджуються за найширшим підписом, щоб сусідні не накладалися.
        val widest = block.labels.maxOfOrNull { measurer.width(it, PdfTextStyle.SMALL) } ?: 0f
        val step = ceil((widest + 4f) / slot).toInt().coerceAtLeast(1)
        block.labels.forEachIndexed { i, label ->
            if (i % step == 0) {
                text(plotLeft + i * slot + slot / 2f, bottom + 3f, label, PdfTextStyle.SMALL, PdfColors.MUTED, PdfAlign.CENTER)
            }
        }
        y = bottom + labelsHeight + 12f
    }

    private fun finish(document: ReportDocument): List<PdfPage> {
        val total = pages.size
        return pages.mapIndexed { index, pageOps ->
            val footerY = spec.height - spec.margin - 6f
            val footer = listOf(
                DrawOp.Line(spec.margin, footerY - 12f, spec.width - spec.margin, footerY - 12f, thickness = 0.4f),
                DrawOp.Text(spec.margin, footerY, document.title.take(60), PdfTextStyle.SMALL, PdfColors.MUTED),
                DrawOp.Text(spec.width - spec.margin, footerY, "Сторінка ${index + 1} з $total", PdfTextStyle.SMALL, PdfColors.MUTED, PdfAlign.RIGHT)
            )
            PdfPage(index + 1, pageOps + footer)
        }
    }

    companion object {
        const val MAX_CELL_LINES = 6
        const val CHART_PLOT_HEIGHT = 110f
        const val MAX_LABELED_BARS = 12

        /** Найближче "кругле" число (1, 2, 5 × 10^k) не менше за [value]: верх осі, що не обрізає стовпчик. */
        fun niceCeiling(value: Double): Double {
            if (value <= 0.0) return 1.0
            val magnitude = 10.0.pow(floor(log10(value)))
            val normalized = value / magnitude
            val nice = when {
                normalized <= 1.0 -> 1.0
                normalized <= 2.0 -> 2.0
                normalized <= 5.0 -> 5.0
                else -> 10.0
            }
            return nice * magnitude
        }
    }
}
