package app.energymonitor.data.pdf

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import app.energymonitor.domain.DrawOp
import app.energymonitor.domain.PageSpec
import app.energymonitor.domain.PdfAlign
import app.energymonitor.domain.PdfPage
import app.energymonitor.domain.PdfPaginator
import app.energymonitor.domain.PdfTextStyle
import app.energymonitor.domain.ReportDocument
import app.energymonitor.domain.TextMeasurer
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * Малює звіт у системний [PdfDocument]. Розкладка (які рядки на якій сторінці)
 * вже зроблена в [PdfPaginator], тому тут лише відтворення готових операцій.
 *
 * Про ресурси: графіки малюються векторно прямо на полотні, без проміжних
 * Bitmap, тож сторінка не тримає в пам'яті растрових зображень; Paint створюються
 * один раз на стиль, а не на кожен рядок; скасування перевіряється перед кожною
 * сторінкою. Файл пишеться у тимчасовий і лише після успіху перейменовується, тож
 * скасований або перерваний звіт не лишає недописаного PDF.
 */
class AndroidPdfReportWriter(
    private val directory: File,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default
) : ReportWriter {

    private val spec = PageSpec()

    override suspend fun write(
        document: ReportDocument,
        fileName: String,
        onProgress: (done: Int, total: Int) -> Unit
    ): File = withContext(dispatcher) {
        if (!directory.exists() && !directory.mkdirs()) throw IOException("Не вдалося створити каталог звітів")

        // Paint не потокобезпечний: розкладка й малювання виконуються в одній корутині, тож шарять його безпечно.
        val paints = PaintSet()
        val pages = PdfPaginator(paints, spec).layout(document)
        val target = File(directory, fileName)
        val temp = File(directory, "$fileName.tmp")

        val pdf = PdfDocument()
        try {
            pages.forEachIndexed { index, page ->
                ensureActive()
                val info = PdfDocument.PageInfo.Builder(spec.width.toInt(), spec.height.toInt(), page.number).create()
                val pdfPage = pdf.startPage(info)
                draw(pdfPage.canvas, page, paints)
                pdf.finishPage(pdfPage)
                onProgress(index + 1, pages.size)
            }
            ensureActive()
            temp.outputStream().use { pdf.writeTo(it) }
            if (!temp.renameTo(target)) {
                target.delete()
                if (!temp.renameTo(target)) throw IOException("Не вдалося зберегти звіт")
            }
            target
        } catch (e: Throwable) {
            temp.delete()
            throw e
        } finally {
            pdf.close()
        }
    }

    private fun draw(canvas: Canvas, page: PdfPage, paints: PaintSet) {
        page.ops.forEach { op ->
            when (op) {
                is DrawOp.Text -> {
                    val paint = paints.textPaint(op.style).apply {
                        color = op.color
                        textAlign = when (op.align) {
                            PdfAlign.LEFT -> Paint.Align.LEFT
                            PdfAlign.CENTER -> Paint.Align.CENTER
                            PdfAlign.RIGHT -> Paint.Align.RIGHT
                        }
                    }
                    canvas.drawText(op.text, op.x, op.baseline, paint)
                }
                is DrawOp.Line -> {
                    paints.shape.apply {
                        style = Paint.Style.STROKE
                        strokeWidth = op.thickness
                        color = op.color
                    }
                    canvas.drawLine(op.x1, op.y1, op.x2, op.y2, paints.shape)
                }
                is DrawOp.Rect -> {
                    paints.shape.apply {
                        style = Paint.Style.FILL
                        color = op.color
                    }
                    canvas.drawRect(op.x, op.y, op.x + op.width, op.y + op.height, paints.shape)
                }
            }
        }
    }

    /** Набір Paint за стилями тексту; він же вимірює ширину рядків для розкладки. */
    private class PaintSet : TextMeasurer {
        private val byStyle = HashMap<PdfTextStyle, Paint>()
        val shape = Paint(Paint.ANTI_ALIAS_FLAG)

        fun textPaint(style: PdfTextStyle): Paint = byStyle.getOrPut(style) {
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = style.size
                typeface = if (style.bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            }
        }

        override fun width(text: String, style: PdfTextStyle): Float = textPaint(style).measureText(text)
    }
}
