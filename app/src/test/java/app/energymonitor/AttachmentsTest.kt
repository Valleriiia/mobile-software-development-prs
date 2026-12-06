package app.energymonitor

import app.energymonitor.domain.Attachment
import app.energymonitor.domain.AttachmentGallery
import app.energymonitor.domain.AttachmentInspector
import app.energymonitor.domain.AttachmentKind
import app.energymonitor.domain.AttachmentNames
import app.energymonitor.domain.AttachmentQuery
import app.energymonitor.domain.AttachmentSort
import app.energymonitor.domain.ContentFormat
import app.energymonitor.domain.ImageSampling
import app.energymonitor.domain.Inspection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

private val JPEG_HEADER = bytes(0xFF, 0xD8, 0xFF, 0xE0, 0, 0x10, 'J'.code, 'F'.code, 'I'.code, 'F'.code)
private val PNG_HEADER = bytes(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0x0D)
private val PDF_HEADER = "%PDF-1.7\n".toByteArray()
private val ZIP_HEADER = bytes(0x50, 0x4B, 0x03, 0x04, 0x14, 0, 6, 0)
private val WEBP_HEADER = "RIFF".toByteArray() + bytes(0x24, 0, 0, 0) + "WEBPVP8 ".toByteArray()

class AttachmentInspectorTest {

    private fun accepted(header: ByteArray, name: String? = null, mime: String? = null, size: Long? = 1000) =
        (AttachmentInspector.inspect(header, name, mime, size) as? Inspection.Accepted)?.format

    private fun rejection(header: ByteArray, name: String? = null, mime: String? = null, size: Long? = 1000) =
        (AttachmentInspector.inspect(header, name, mime, size) as? Inspection.Rejected)?.reason

    @Test
    fun `формат визначається за вмістом`() {
        assertEquals(ContentFormat.JPEG, accepted(JPEG_HEADER))
        assertEquals(ContentFormat.PNG, accepted(PNG_HEADER))
        assertEquals(ContentFormat.WEBP, accepted(WEBP_HEADER))
        assertEquals(ContentFormat.PDF, accepted(PDF_HEADER))
    }

    @Test
    fun `DOCX потребує і підпису архіву, і заяви джерела`() {
        assertEquals(ContentFormat.DOCX, accepted(ZIP_HEADER, name = "акт.docx"))
        assertEquals(ContentFormat.DOCX, accepted(ZIP_HEADER, mime = ContentFormat.DOCX.mimeType))
        assertNotNull(rejection(ZIP_HEADER, name = "архів.zip"))
        assertNotNull(rejection(ZIP_HEADER))
    }

    @Test
    fun `розширення не впливає на визначений формат зображення`() {
        assertEquals(ContentFormat.PNG, accepted(PNG_HEADER, name = "фото.jpg"))
        assertEquals(ContentFormat.JPEG, accepted(JPEG_HEADER, name = "ФОТО.JPEG"))
    }

    @Test
    fun `розбіжність типу вмісту й розширення відхиляється`() {
        assertNotNull(rejection(PNG_HEADER, name = "документ.pdf"))
        assertNotNull(rejection(PDF_HEADER, name = "знімок.png"))
        assertNotNull(rejection(JPEG_HEADER, name = "акт.docx"))
    }

    @Test
    fun `невідоме розширення не заважає, якщо вміст підтримується`() {
        assertEquals(ContentFormat.PDF, accepted(PDF_HEADER, name = "звіт.bin"))
        assertEquals(ContentFormat.PDF, accepted(PDF_HEADER, name = "звіт"))
    }

    @Test
    fun `непідтримуваний вміст відхиляється`() {
        assertNotNull(rejection("MZ executable".toByteArray(), name = "фото.jpg"))
        assertNotNull(rejection("просто текст".toByteArray()))
        assertNotNull(rejection(bytes(0xFF, 0xD8)))
    }

    @Test
    fun `порожні й завеликі файли відхиляються`() {
        assertEquals("Файл порожній", rejection(JPEG_HEADER, size = 0))
        assertEquals("Файл порожній", rejection(ByteArray(0), size = null))
        assertNotNull(rejection(JPEG_HEADER, size = AttachmentInspector.MAX_SIZE_BYTES + 1))
        assertEquals(ContentFormat.JPEG, accepted(JPEG_HEADER, size = AttachmentInspector.MAX_SIZE_BYTES))
        assertEquals(ContentFormat.JPEG, accepted(JPEG_HEADER, size = null))
    }

    @Test
    fun `короткий заголовок WEBP не вважається зображенням`() {
        assertNotNull(rejection("RIFF".toByteArray() + bytes(1, 2, 3, 4)))
    }
}

class AttachmentNamesTest {

    @Test
    fun `ім'я й розширення`() {
        assertEquals("звіт.2026", AttachmentNames.baseName("звіт.2026.pdf"))
        assertEquals("pdf", AttachmentNames.extensionOf("Звіт.PDF"))
        assertEquals("файл", AttachmentNames.baseName("файл"))
        assertEquals("", AttachmentNames.extensionOf("файл"))
        assertEquals(".hidden", AttachmentNames.baseName(".hidden"))
        assertEquals("", AttachmentNames.extensionOf("кінець."))
    }

    @Test
    fun `заборонені символи замінюються`() {
        assertEquals("a_b_c", AttachmentNames.sanitize("a/b:c"))
        assertEquals("Акт 1", AttachmentNames.sanitize("  Акт    1  "))
        assertEquals("файл", AttachmentNames.sanitize("..."))
        assertEquals("файл", AttachmentNames.sanitize("   "))
        assertEquals(AttachmentNames.MAX_LENGTH, AttachmentNames.sanitize("а".repeat(200)).length)
    }

    @Test
    fun `перевірка нової назви`() {
        val taken = listOf("Акт.pdf", "Схема.pdf")
        assertNull(AttachmentNames.validate("Паспорт", "pdf", taken))
        assertNotNull(AttachmentNames.validate("", "pdf", taken))
        assertNotNull(AttachmentNames.validate("   ", "pdf", taken))
        assertNotNull(AttachmentNames.validate("а/б", "pdf", taken))
        assertNotNull(AttachmentNames.validate("...", "pdf", taken))
        assertNotNull(AttachmentNames.validate("а".repeat(81), "pdf", taken))
        assertNull(AttachmentNames.validate("а".repeat(80), "pdf", taken))
    }

    @Test
    fun `унікальність без урахування регістру й лише в межах розширення`() {
        val taken = listOf("Акт.pdf")
        assertNotNull(AttachmentNames.validate("акт", "pdf", taken))
        assertNull(AttachmentNames.validate("акт", "docx", taken))
    }

    @Test
    fun `унікальна назва отримує лічильник`() {
        assertEquals("Акт", AttachmentNames.unique("Акт", "pdf", emptyList()))
        assertEquals("Акт (2)", AttachmentNames.unique("Акт", "pdf", listOf("акт.pdf")))
        assertEquals("Акт (3)", AttachmentNames.unique("Акт", "pdf", listOf("Акт.pdf", "Акт (2).pdf")))
        assertEquals("Акт", AttachmentNames.unique("Акт", "docx", listOf("Акт.pdf")))
    }

    @Test
    fun `лічильник не виводить назву за ліміт`() {
        val base = "б".repeat(AttachmentNames.MAX_LENGTH)
        val result = AttachmentNames.unique(base, "pdf", listOf("$base.pdf"))
        assertTrue(result.length <= AttachmentNames.MAX_LENGTH)
        assertTrue(result.endsWith(" (2)"))
    }
}

class AttachmentGalleryTest {

    private fun item(name: String, kind: AttachmentKind, added: Long, size: Long) = Attachment(
        id = "id-$name",
        meterId = "m1",
        displayName = name,
        extension = if (kind == AttachmentKind.IMAGE) "jpg" else if (kind == AttachmentKind.PDF) "pdf" else "docx",
        kind = kind,
        mimeType = "x/x",
        addedAtMillis = added,
        sizeBytes = size
    )

    private val items = listOf(
        item("Щит", AttachmentKind.IMAGE, added = 300, size = 5_000),
        item("Акт", AttachmentKind.PDF, added = 100, size = 900),
        item("Лічильник", AttachmentKind.IMAGE, added = 200, size = 7_000),
        item("Договір", AttachmentKind.DOCUMENT, added = 400, size = 300)
    )

    private fun names(query: AttachmentQuery) = AttachmentGallery.apply(items, query).map { it.displayName }

    @Test
    fun `за замовчуванням спочатку нові`() {
        assertEquals(listOf("Договір", "Щит", "Лічильник", "Акт"), names(AttachmentQuery()))
    }

    @Test
    fun `фільтр за типом`() {
        assertEquals(listOf("Щит", "Лічильник"), names(AttachmentQuery(kind = AttachmentKind.IMAGE)))
        assertEquals(listOf("Акт"), names(AttachmentQuery(kind = AttachmentKind.PDF)))
        assertTrue(AttachmentGallery.apply(emptyList(), AttachmentQuery(kind = AttachmentKind.PDF)).isEmpty())
    }

    @Test
    fun `сортування за типом групує зображення, PDF і документи`() {
        assertEquals(
            listOf("Лічильник", "Щит", "Акт", "Договір"),
            names(AttachmentQuery(sort = AttachmentSort.TYPE, descending = false))
        )
    }

    @Test
    fun `сортування за назвою й розміром`() {
        assertEquals(
            listOf("Акт", "Договір", "Лічильник", "Щит"),
            names(AttachmentQuery(sort = AttachmentSort.NAME, descending = false))
        )
        assertEquals(
            listOf("Лічильник", "Щит", "Акт", "Договір"),
            names(AttachmentQuery(sort = AttachmentSort.SIZE, descending = true))
        )
    }

    @Test
    fun `підсумок за об'єктом`() {
        val summary = AttachmentGallery.summary(items)
        assertEquals(4, summary.count)
        assertEquals(2, summary.imageCount)
        assertEquals(2, summary.documentCount)
        assertEquals(13_200L, summary.totalBytes)
    }

    @Test
    fun `зміна назви не міняє ім'я на диску`() {
        val original = items.first()
        val renamed = original.copy(displayName = "Нова назва")
        assertEquals(original.storedName, renamed.storedName)
        assertEquals("Нова назва.jpg", renamed.fileName)
    }
}

class ImageSamplingTest {

    @Test
    fun `знімок камери зменшується до мініатюри`() {
        assertEquals(8, ImageSampling.sampleSize(4000, 3000, 256))
        assertEquals(2, ImageSampling.sampleSize(4000, 3000, 768))
    }

    @Test
    fun `мале зображення не зменшується`() {
        assertEquals(1, ImageSampling.sampleSize(200, 200, 256))
        assertEquals(1, ImageSampling.sampleSize(300, 300, 256))
    }

    @Test
    fun `менша сторона обмежує зменшення`() {
        assertEquals(1, ImageSampling.sampleSize(4000, 400, 256))
        assertEquals(2, ImageSampling.sampleSize(4000, 600, 256))
    }

    @Test
    fun `некоректні розміри дають одиницю`() {
        assertEquals(1, ImageSampling.sampleSize(0, 100, 256))
        assertEquals(1, ImageSampling.sampleSize(100, -1, 256))
        assertEquals(1, ImageSampling.sampleSize(4000, 3000, 0))
    }
}
