package app.energymonitor

import app.energymonitor.data.pdf.FileReportStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class FileReportStoreTest {

    private fun newDir() = Files.createTempDirectory("reports").toFile().apply { deleteOnExit() }

    @Test
    fun `порожній або відсутній каталог дає порожній список`() = runBlocking {
        assertTrue(FileReportStore(File(newDir(), "немає"), Dispatchers.Unconfined).list().isEmpty())
        assertTrue(FileReportStore(newDir(), Dispatchers.Unconfined).list().isEmpty())
    }

    @Test
    fun `у списку лише PDF від нових до старих`() = runBlocking {
        val dir = newDir()
        File(dir, "старий.pdf").apply { writeText("%PDF-1"); setLastModified(1_000) }
        File(dir, "новий.PDF").apply { writeText("%PDF-12"); setLastModified(5_000) }
        File(dir, "чернетка.pdf.tmp").writeText("тимчасовий")
        File(dir, "нотатки.txt").writeText("текст")

        val list = FileReportStore(dir, Dispatchers.Unconfined).list()
        assertEquals(listOf("новий.PDF", "старий.pdf"), list.map { it.name })
        assertEquals(7L, list.first().sizeBytes)
    }

    @Test
    fun `видалення прибирає файл`() = runBlocking {
        val dir = newDir()
        File(dir, "звіт.pdf").writeText("%PDF")
        val store = FileReportStore(dir, Dispatchers.Unconfined)
        assertTrue(store.delete("звіт.pdf"))
        assertFalse(File(dir, "звіт.pdf").exists())
        assertFalse(store.delete("звіт.pdf"))
    }

    @Test
    fun `видалити файл поза каталогом звітів не можна`() = runBlocking {
        val dir = newDir()
        val outside = File(dir.parentFile, "чужий-${System.nanoTime()}.pdf").apply { writeText("x"); deleteOnExit() }
        val store = FileReportStore(dir, Dispatchers.Unconfined)
        assertFalse(store.delete("../${outside.name}"))
        assertTrue(outside.exists())
    }
}
