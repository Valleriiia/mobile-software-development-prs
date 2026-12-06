package app.energymonitor

import app.energymonitor.data.files.FileJournalStore
import app.energymonitor.data.files.JournalLoad
import app.energymonitor.domain.FileFormat
import app.energymonitor.domain.JournalCsv
import app.energymonitor.domain.JournalTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import kotlin.concurrent.thread

/**
 * Перевірки на справжніх файлах у тимчасовому каталозі. Диспетчер Unconfined
 * лишає всю роботу в потоці тесту, тож перевірка не залежить від планувальника.
 */
class FileJournalStoreTest {

    private fun newStore(): Pair<FileJournalStore, File> {
        val dir = Files.createTempDirectory("journal").toFile().apply { deleteOnExit() }
        return FileJournalStore(File(dir, "data"), Dispatchers.Unconfined) to dir
    }

    @Test
    fun `відсутній файл повідомляється окремим станом`() = runBlocking {
        val (store, _) = newStore()
        assertEquals(JournalLoad.Missing, store.load(FileFormat.CSV))
    }

    @Test
    fun `збережене читається назад у CSV`() = runBlocking {
        val (store, _) = newStore()
        val entries = listOf(journalEntry(), journalEntry(label = "Щит", time = "2026-12-02T10:00:00Z"))
        assertTrue(store.save(FileFormat.CSV, entries).isSuccess)

        val loaded = store.load(FileFormat.CSV) as JournalLoad.Loaded
        assertEquals(entries, loaded.result.entries)
        assertTrue(loaded.sizeBytes > 0)
        assertTrue(store.fileFor(FileFormat.CSV).name.endsWith(".csv"))
    }

    @Test
    fun `формати зберігаються окремими файлами`() = runBlocking {
        val (store, _) = newStore()
        store.save(FileFormat.CSV, listOf(journalEntry()))
        assertEquals(JournalLoad.Missing, store.load(FileFormat.JSON))
    }

    @Test
    fun `додавання створює файл і лічить записи`() = runBlocking {
        val (store, _) = newStore()
        assertEquals(1, store.append(FileFormat.CSV, journalEntry()).getOrThrow())
        assertEquals(2, store.append(FileFormat.CSV, journalEntry(label = "Б")).getOrThrow())
        assertEquals(3, store.append(FileFormat.CSV, journalEntry(label = "В")).getOrThrow())

        val loaded = store.load(FileFormat.CSV) as JournalLoad.Loaded
        assertEquals(listOf("Серверна", "Б", "В"), loaded.result.entries.map { it.label })
    }

    @Test
    fun `файл із пошкодженими рядками не перезаписується`() = runBlocking {
        val (store, _) = newStore()
        val file = store.fileFor(FileFormat.CSV)
        file.parentFile!!.mkdirs()
        val original = JournalCsv.HEADER.joinToString(",") + "\n" +
            "Добрий,2026-12-01T10:00:00Z,230,10,0.9,server_room\n" +
            "Зламаний,вчора,230,10,0.9,server_room\n"
        file.writeText(original)

        val result = store.append(FileFormat.CSV, journalEntry())
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()!!.message!!.contains("пошкоджених"))
        assertEquals(original, file.readText())
    }

    @Test
    fun `чужий файл не перезаписується при додаванні`() = runBlocking {
        val (store, _) = newStore()
        val file = store.fileFor(FileFormat.CSV)
        file.parentFile!!.mkdirs()
        file.writeText("name,value\nA,1\n")

        assertTrue(store.append(FileFormat.CSV, journalEntry()).isFailure)
        assertEquals("name,value\nA,1\n", file.readText())
        assertTrue(store.load(FileFormat.CSV) is JournalLoad.Failed)
    }

    @Test
    fun `після запису не лишається тимчасового файлу`() = runBlocking {
        val (store, _) = newStore()
        store.save(FileFormat.CSV, listOf(journalEntry()))
        store.save(FileFormat.CSV, listOf(journalEntry(), journalEntry(label = "Б")))
        val names = store.fileFor(FileFormat.CSV).parentFile!!.list()!!.toList()
        assertEquals(listOf("energy_journal.csv"), names)
    }

    @Test
    fun `повторний запис замінює вміст`() = runBlocking {
        val (store, _) = newStore()
        store.save(FileFormat.CSV, listOf(journalEntry(), journalEntry(label = "Б")))
        store.save(FileFormat.CSV, listOf(journalEntry(label = "Лише один")))
        val loaded = store.load(FileFormat.CSV) as JournalLoad.Loaded
        assertEquals(listOf("Лише один"), loaded.result.entries.map { it.label })
    }

    @Test
    fun `видалення повертає чи був файл`() = runBlocking {
        val (store, _) = newStore()
        store.save(FileFormat.CSV, listOf(journalEntry()))
        assertTrue(store.delete(FileFormat.CSV).getOrThrow())
        assertFalse(store.delete(FileFormat.CSV).getOrThrow())
        assertEquals(JournalLoad.Missing, store.load(FileFormat.CSV))
    }

    @Test
    fun `одночасні додавання не втрачають записів`() {
        val (store, _) = newStore()
        val workers = List(20) { index ->
            thread {
                runBlocking {
                    store.append(
                        FileFormat.CSV,
                        journalEntry(label = "Запис $index", time = JournalTime.format(1_700_000_000_000L + index * 1000L))
                    )
                }
            }
        }
        workers.forEach { it.join() }

        val loaded = runBlocking { store.load(FileFormat.CSV) } as JournalLoad.Loaded
        assertEquals(20, loaded.result.entries.size)
        assertEquals(20, loaded.result.entries.map { it.label }.toSet().size)
        assertTrue(loaded.result.issues.isEmpty())
    }

    @Test
    fun `порожній файл читається як порожній журнал`() = runBlocking {
        val (store, _) = newStore()
        val file = store.fileFor(FileFormat.CSV)
        file.parentFile!!.mkdirs()
        file.writeText("")
        val loaded = store.load(FileFormat.CSV) as JournalLoad.Loaded
        assertTrue(loaded.result.entries.isEmpty())
        assertNotNull(loaded.sizeBytes)
    }
}
