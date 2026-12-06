package app.energymonitor

import app.energymonitor.data.files.FileAttachmentStore
import app.energymonitor.data.files.FileJournalStore
import app.energymonitor.data.files.JournalLoad
import app.energymonitor.data.pdf.FileReportStore
import app.energymonitor.data.pdf.ReportWriter
import app.energymonitor.domain.FileFormat
import app.energymonitor.domain.JournalCsv
import app.energymonitor.domain.MeterType
import app.energymonitor.domain.ReadingRecord
import app.energymonitor.domain.ReportBlock
import app.energymonitor.domain.ReportDocument
import app.energymonitor.viewmodel.AttachmentsViewModel
import app.energymonitor.viewmodel.FileJournalViewModel
import app.energymonitor.viewmodel.ReportViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.file.Files
import java.util.TimeZone

/**
 * Інтеграційні перевірки: ViewModel працює зі справжніми сховищами на диску,
 * а не з підробками в пам'яті, тож перевіряється не окремий клас, а шлях від
 * дії користувача до файлу й назад.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LayerIntegrationTest {

    @get:Rule
    val main = MainDispatcherRule()

    private fun tempDir() = Files.createTempDirectory("integration").toFile().apply { deleteOnExit() }

    private fun TestScope.journalViewModel(store: FileJournalStore): FileJournalViewModel {
        val vm = FileJournalViewModel(store, zone = TimeZone.getTimeZone("UTC"), computation = main.dispatcher)
        backgroundScope.launch(main.dispatcher) { vm.state.collect { } }
        return vm
    }

    @Test
    fun `запис із форми потрапляє у файл CSV і читається новим ViewModel`() = runTest {
        val dir = tempDir()
        val store = FileJournalStore(dir, Dispatchers.Unconfined)
        val first = journalViewModel(store)

        first.updateForm { it.copy(label = "Щит №1", voltage = "230", current = "16", powerFactor = "0.95", type = MeterType.SWITCHBOARD) }
        first.addEntry()
        first.updateForm { it.copy(label = "Серверна, ряд А", current = "8") }
        first.addEntry()

        val onDisk = File(dir, "energy_journal.csv").readText()
        assertTrue(onDisk, onDisk.startsWith(JournalCsv.HEADER.joinToString(",")))
        assertTrue(onDisk, onDisk.contains("\"Серверна, ряд А\""))

        val second = journalViewModel(FileJournalStore(dir, Dispatchers.Unconfined))
        assertEquals(2, second.state.value.total)
        assertEquals(setOf("Щит №1", "Серверна, ряд А"), second.state.value.visible.map { it.label }.toSet())
    }

    @Test
    fun `пошкоджений рядок блокує додавання, а очищення відновлює роботу`() = runTest {
        val dir = tempDir()
        File(dir, "energy_journal.csv").writeText(
            JournalCsv.HEADER.joinToString(",") + "\n" +
                "Добрий,2026-12-01T10:00:00Z,230,10,0.9,server_room\n" +
                "Зламаний,вчора,230,10,0.9,server_room\n"
        )
        val vm = journalViewModel(FileJournalStore(dir, Dispatchers.Unconfined))
        assertEquals(1, vm.state.value.total)
        assertEquals(1, vm.state.value.issues.size)

        vm.updateForm { it.copy(label = "Новий", current = "5") }
        vm.addEntry()
        assertTrue(vm.state.value.notice!!.isError)
        assertEquals(1, vm.state.value.total)

        vm.repairFile()
        assertTrue(vm.state.value.issues.isEmpty())
        vm.addEntry()
        assertEquals(2, vm.state.value.total)
        assertFalse(File(dir, "energy_journal.csv").readText().contains("Зламаний"))
    }

    @Test
    fun `той самий запис зберігається у JSON і CSV окремими файлами`() = runTest {
        val dir = tempDir()
        val store = FileJournalStore(dir, Dispatchers.Unconfined)
        val vm = journalViewModel(store)

        vm.updateForm { it.copy(label = "Щит", current = "10") }
        vm.addEntry()
        vm.setFormat(FileFormat.JSON)
        assertEquals(0, vm.state.value.total)
        vm.updateForm { it.copy(label = "Щит", current = "10") }
        vm.addEntry()

        assertTrue(File(dir, "energy_journal.csv").isFile)
        assertTrue(File(dir, "energy_journal.json").isFile)
        assertTrue(store.load(FileFormat.JSON) is JournalLoad.Loaded)
    }

    @Test
    fun `фото імпортується через ViewModel у файлове сховище і видаляється`() = runTest {
        val root = tempDir()
        val store = FileAttachmentStore(root, Dispatchers.Unconfined)
        val vm = AttachmentsViewModel(store) {
            Result.success(app.energymonitor.data.MetersSnapshot(listOf(
                app.energymonitor.domain.Meter("m1", "Щит", "Корпус", 1, 6.0)
            ), emptyList()))
        }
        backgroundScope.launch(main.dispatcher) { vm.state.collect { } }

        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0x0D, 1, 2, 3, 4)
        val fake = byteArrayOf(1, 2, 3, 4, 5)
        vm.import(
            listOf(
                app.energymonitor.data.files.IncomingFile("щит.png", null, png.size.toLong()) { ByteArrayInputStream(png) },
                app.energymonitor.data.files.IncomingFile("фото.jpg", null, fake.size.toLong()) { ByteArrayInputStream(fake) }
            )
        )

        val state = vm.state.value
        assertEquals(1, state.visible.size)
        assertTrue(state.notice!!.contains("Додано файлів: 1"))
        assertTrue(state.notice!!.contains("Відхилено"))
        val stored = vm.fileOf(state.visible.single())
        assertTrue(stored.isFile)

        vm.delete(state.visible.single().id)
        assertFalse(stored.exists())
        assertTrue(vm.state.value.visible.isEmpty())
    }

    /** Замість PDF пише текстовий вміст документа: перевіряється ланцюг "дані → зміст → файл у каталозі звітів". */
    private class TextReportWriter(private val directory: File) : ReportWriter {
        override suspend fun write(document: ReportDocument, fileName: String, onProgress: (Int, Int) -> Unit): File {
            directory.mkdirs()
            val text = buildString {
                appendLine(document.title)
                document.blocks.forEach { block ->
                    when (block) {
                        is ReportBlock.Heading -> appendLine("# ${block.text}")
                        is ReportBlock.Paragraph -> appendLine(block.text)
                        is ReportBlock.Table -> block.rows.forEach { appendLine(it.joinToString(" | ")) }
                        else -> Unit
                    }
                }
            }
            onProgress(1, 1)
            return File(directory, fileName).apply { writeText(text) }
        }
    }

    @Test
    fun `звіт проходить шлях від показників бази до файлу у каталозі звітів`() = runTest {
        val dir = tempDir()
        val store = FileReportStore(dir, Dispatchers.Unconfined)
        val now = 1_796_000_000_000L
        val vm = ReportViewModel(
            readings = readingsRepositoryOf(
                ReadingRecord(1, "Серверна", now - 1_000, 230.0, 10.0, 0.9),
                ReadingRecord(2, "Щит", now - 2_000, 230.0, 30.0, 0.9)
            ),
            writer = TextReportWriter(dir),
            store = store,
            clock = { now },
            zone = TimeZone.getTimeZone("UTC"),
            computation = main.dispatcher
        )
        backgroundScope.launch(main.dispatcher) { vm.state.collect { } }
        vm.update { it.copy(title = "Звіт: інтеграція") }

        vm.generate()

        val report = vm.state.value.reports.single()
        assertTrue(report.name, report.name.startsWith("Звіт"))
        val content = report.file.readText()
        assertTrue(content, content.contains("Серверна"))
        assertTrue(content, content.contains("Перевантаження"))
        assertTrue(content, content.contains("# Методика розрахунку"))
    }
}
