package app.energymonitor

import app.energymonitor.data.files.FileAttachmentStore
import app.energymonitor.data.files.ImportResult
import app.energymonitor.data.files.IncomingFile
import app.energymonitor.data.files.RenameResult
import app.energymonitor.domain.AttachmentInspector
import app.energymonitor.domain.AttachmentKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files

private val PNG = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0x0D, 1, 2, 3, 4)
private val PDF = "%PDF-1.7\n1 0 obj\n<<>>\nendobj\n".toByteArray()

private fun incoming(name: String?, bytes: ByteArray, mime: String? = null, declaredSize: Long? = bytes.size.toLong()) =
    IncomingFile(name, mime, declaredSize) { ByteArrayInputStream(bytes) }

/** Потік, що ніколи не закінчується: перевіряє, що копіювання зупиняється на ліміті розміру. */
private class EndlessStream(private val header: ByteArray) : InputStream() {
    private var position = 0L
    override fun read(): Int = if (position < header.size) header[position++.toInt()].toInt() and 0xFF else { position++; 0 }
}

/**
 * Перевірки на справжніх файлах у тимчасовому каталозі. Ідентифікатори й час
 * підставлені детерміновані, щоб імена файлів і порядок у тестах були передбачувані.
 */
class FileAttachmentStoreTest {

    private var counter = 0

    private fun newStore(root: File = Files.createTempDirectory("attachments").toFile().apply { deleteOnExit() }) =
        FileAttachmentStore(root, Dispatchers.Unconfined, clock = { 1_000L + counter }, newId = { "id${++counter}" })

    @Test
    fun `фото імпортується, зберігається на диску й потрапляє у список`() = runBlocking {
        val store = newStore()
        val added = store.import("m1", incoming("щит.png", PNG)) as ImportResult.Added

        assertEquals(AttachmentKind.IMAGE, added.attachment.kind)
        assertEquals("щит", added.attachment.displayName)
        assertEquals("png", added.attachment.extension)
        assertEquals(PNG.size.toLong(), added.attachment.sizeBytes)
        assertTrue(store.fileOf(added.attachment).isFile)
        assertEquals(listOf(added.attachment), store.list("m1"))
    }

    @Test
    fun `розширення береться з вмісту, а не з імені`() = runBlocking {
        val store = newStore()
        val added = store.import("m1", incoming("фото.jpg", PNG)) as ImportResult.Added
        assertEquals("png", added.attachment.extension)
        assertEquals("фото.png", added.attachment.fileName)
    }

    @Test
    fun `непідтримуваний вміст відхиляється і нічого не лишає`() = runBlocking {
        val store = newStore()
        val result = store.import("m1", incoming("нотатки.txt", "просто текст".toByteArray()))
        assertTrue(result is ImportResult.Rejected)
        assertTrue(store.list("m1").isEmpty())
    }

    @Test
    fun `розбіжність типу вмісту й розширення відхиляється`() = runBlocking {
        val store = newStore()
        assertTrue(store.import("m1", incoming("акт.pdf", PNG)) is ImportResult.Rejected)
        assertTrue(store.list("m1").isEmpty())
    }

    @Test
    fun `однакові назви отримують лічильник`() = runBlocking {
        val store = newStore()
        val first = store.import("m1", incoming("акт.pdf", PDF)) as ImportResult.Added
        val second = store.import("m1", incoming("акт.pdf", PDF)) as ImportResult.Added
        val third = store.import("m1", incoming("Акт.pdf", PDF)) as ImportResult.Added
        assertEquals("акт", first.attachment.displayName)
        assertEquals("акт (2)", second.attachment.displayName)
        assertEquals("Акт (3)", third.attachment.displayName)
        assertEquals(3, store.list("m1").size)
    }

    @Test
    fun `небезпечна назва джерела очищується`() = runBlocking {
        val store = newStore()
        val added = store.import("m1", incoming("a:b*c?.pdf", PDF)) as ImportResult.Added
        assertEquals("a_b_c_", added.attachment.displayName)
    }

    @Test
    fun `потік без заявленого розміру обмежується лімітом`() = runBlocking {
        val store = newStore()
        val jpegHeader = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
        val file = IncomingFile("велике.jpg", null, null) { EndlessStream(jpegHeader) }

        val result = store.import("m1", file)
        assertTrue(result is ImportResult.Rejected)
        assertTrue((result as ImportResult.Rejected).reason.contains("більший"))
        assertTrue(store.list("m1").isEmpty())
        val leftovers = store.fileOf(
            app.energymonitor.domain.Attachment("id1", "m1", "x", "jpg", AttachmentKind.IMAGE, "", 0, 0)
        ).parentFile!!.list()!!.toList()
        assertTrue("Тимчасові файли мають видалятися: $leftovers", leftovers.isEmpty())
    }

    @Test
    fun `заявлений завеликий розмір відхиляється до копіювання`() = runBlocking {
        val store = newStore()
        val file = incoming("велике.pdf", PDF, declaredSize = AttachmentInspector.MAX_SIZE_BYTES + 1)
        assertTrue(store.import("m1", file) is ImportResult.Rejected)
    }

    @Test
    fun `порожній файл відхиляється`() = runBlocking {
        val store = newStore()
        assertTrue(store.import("m1", incoming("порожній.pdf", ByteArray(0), declaredSize = null)) is ImportResult.Rejected)
    }

    @Test
    fun `джерело, що не відкривається, дає відмову, а не збій`() = runBlocking {
        val store = newStore()
        val broken = IncomingFile("акт.pdf", null, 100) { throw IOException("диск недоступний") }
        val result = store.import("m1", broken) as ImportResult.Rejected
        assertEquals("акт.pdf", result.fileName)
    }

    @Test
    fun `перейменування змінює назву, але не файл на диску`() = runBlocking {
        val store = newStore()
        val added = (store.import("m1", incoming("акт.pdf", PDF)) as ImportResult.Added).attachment
        val renamed = (store.rename(added.id, "  Паспорт щита  ") as RenameResult.Renamed).attachment

        assertEquals("Паспорт щита", renamed.displayName)
        assertEquals("Паспорт щита.pdf", renamed.fileName)
        assertEquals(store.fileOf(added), store.fileOf(renamed))
        assertTrue(store.fileOf(renamed).isFile)
        assertEquals("Паспорт щита", store.list("m1").single().displayName)
    }

    @Test
    fun `перейменування відхиляє порожню, заборонену й зайняту назву`() = runBlocking {
        val store = newStore()
        val first = (store.import("m1", incoming("акт.pdf", PDF)) as ImportResult.Added).attachment
        store.import("m1", incoming("схема.pdf", PDF))

        assertTrue(store.rename(first.id, "  ") is RenameResult.Invalid)
        assertTrue(store.rename(first.id, "а/б") is RenameResult.Invalid)
        assertTrue(store.rename(first.id, "СХЕМА") is RenameResult.Invalid)
        assertEquals("акт", store.list("m1").first { it.id == first.id }.displayName)
    }

    @Test
    fun `можна повернути файлу його власну назву в іншому регістрі`() = runBlocking {
        val store = newStore()
        val added = (store.import("m1", incoming("акт.pdf", PDF)) as ImportResult.Added).attachment
        assertTrue(store.rename(added.id, "Акт") is RenameResult.Renamed)
    }

    @Test
    fun `перейменування невідомого файлу`() = runBlocking {
        assertEquals(RenameResult.NotFound, newStore().rename("немає", "Назва"))
    }

    @Test
    fun `видалення прибирає файл і запис`() = runBlocking {
        val store = newStore()
        val added = (store.import("m1", incoming("акт.pdf", PDF)) as ImportResult.Added).attachment
        assertTrue(store.delete(added.id))
        assertFalse(store.fileOf(added).exists())
        assertTrue(store.list("m1").isEmpty())
        assertFalse(store.delete(added.id))
    }

    @Test
    fun `файли різних об'єктів не змішуються`() = runBlocking {
        val store = newStore()
        store.import("m1", incoming("акт.pdf", PDF))
        store.import("m2", incoming("акт.pdf", PDF))
        store.import("m2", incoming("щит.png", PNG))
        assertEquals(1, store.list("m1").size)
        assertEquals(2, store.list("m2").size)
        // Однакова назва в різних об'єктів не отримує лічильника.
        assertEquals("акт", store.list("m2").first { it.extension == "pdf" }.displayName)
    }

    @Test
    fun `файл, що зник з диску, зникає зі списку`() = runBlocking {
        val store = newStore()
        val added = (store.import("m1", incoming("акт.pdf", PDF)) as ImportResult.Added).attachment
        assertTrue(store.fileOf(added).delete())
        assertTrue(store.list("m1").isEmpty())
    }

    @Test
    fun `ідентифікатор об'єкта не виводить файл за межі сховища`() = runBlocking {
        val root = Files.createTempDirectory("attachments").toFile().apply { deleteOnExit() }
        val store = newStore(root)
        val added = (store.import("../../etc", incoming("акт.pdf", PDF)) as ImportResult.Added).attachment
        val path = store.fileOf(added).canonicalPath
        assertTrue(path, path.startsWith(root.canonicalPath + File.separator))
    }

    @Test
    fun `індекс переживає створення нового сховища`() = runBlocking {
        val root = Files.createTempDirectory("attachments").toFile().apply { deleteOnExit() }
        val added = (newStore(root).import("m1", incoming("акт.pdf", PDF)) as ImportResult.Added).attachment
        assertEquals(listOf(added), newStore(root).list("m1"))
    }

    @Test
    fun `пошкоджений індекс відкладається вбік і не ламає сховище`() = runBlocking {
        val root = Files.createTempDirectory("attachments").toFile().apply { deleteOnExit() }
        File(root, "index.json").writeText("{{{{")
        val store = newStore(root)
        assertTrue(store.list("m1").isEmpty())
        assertNotNull(root.list()!!.firstOrNull { it.startsWith("index.corrupted") })
        assertTrue(store.import("m1", incoming("акт.pdf", PDF)) is ImportResult.Added)
    }
}
