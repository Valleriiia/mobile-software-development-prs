package app.energymonitor

import app.energymonitor.domain.ChartRange
import app.energymonitor.domain.ReadingRecord
import app.energymonitor.domain.ReportBlock
import app.energymonitor.domain.ReportSection
import app.energymonitor.viewmodel.ReportProgress
import app.energymonitor.viewmodel.ReportViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.IOException
import java.util.TimeZone

@OptIn(ExperimentalCoroutinesApi::class)
class ReportViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val now = 1_796_000_000_000L
    private val readings = arrayOf(
        ReadingRecord(1, "Щит", now - 60_000, 230.0, 20.0, 0.9),
        ReadingRecord(2, "Серверна", now - 120_000, 230.0, 10.0, 0.95),
        ReadingRecord(3, "Серверна", now - 180_000, 231.0, 12.0, 0.95)
    )

    private class Rig(
        val vm: ReportViewModel,
        val writer: FakeReportWriter,
        val store: FakeReportStore
    )

    private fun TestScope.rig(vararg records: ReadingRecord = readings, configure: FakeReportWriter.() -> Unit = {}): Rig {
        val store = FakeReportStore()
        val writer = FakeReportWriter(store).apply(configure)
        val vm = ReportViewModel(
            readings = readingsRepositoryOf(*records),
            writer = writer,
            store = store,
            clock = { now },
            zone = TimeZone.getTimeZone("UTC"),
            computation = main.dispatcher
        )
        backgroundScope.launch(main.dispatcher) { vm.state.collect { } }
        return Rig(vm, writer, store)
    }

    @Test
    fun `список об'єктів береться з показників без повторів і впорядкований`() = runTest {
        val rig = rig()
        assertEquals(listOf("Серверна", "Щит"), rig.vm.state.value.availableLabels)
    }

    @Test
    fun `форма має розумні початкові значення`() = runTest {
        val form = rig().vm.state.value.form
        assertEquals("Звіт про енергоспоживання", form.title)
        assertEquals(ReportSection.values().toSet(), form.sections)
        assertNull(form.objectLabel)
    }

    @Test
    fun `без жодного розділу звіт не формується`() = runTest {
        val rig = rig()
        ReportSection.values().forEach { rig.vm.toggleSection(it) }

        rig.vm.generate()

        assertTrue(rig.writer.documents.isEmpty())
        assertTrue(rig.vm.state.value.message!!.isError)
    }

    @Test
    fun `успішна генерація зберігає файл і оновлює список звітів`() = runTest {
        val rig = rig()
        rig.vm.update { it.copy(title = "Звіт за грудень", author = "Валерія", range = ChartRange.WEEK) }

        rig.vm.generate()

        val state = rig.vm.state.value
        assertEquals(ReportProgress.Idle, state.progress)
        assertFalse(state.isRunning)
        assertEquals(1, rig.writer.documents.size)
        assertEquals("Звіт за грудень", rig.writer.documents.single().title)
        assertEquals(1, state.reports.size)
        assertTrue(state.reports.single().name.endsWith(".pdf"))
        assertEquals(false, state.message!!.isError)
        assertTrue(state.message!!.text.contains(state.reports.single().name))
    }

    @Test
    fun `документ відповідає обраним параметрам`() = runTest {
        val rig = rig()
        rig.vm.update { it.copy(objectLabel = "Серверна", notes = "Висновок автора") }
        rig.vm.toggleSection(ReportSection.SHARES)
        rig.vm.toggleSection(ReportSection.CHART)

        rig.vm.generate()

        val document = rig.writer.documents.single()
        val headings = document.blocks.filterIsInstance<ReportBlock.Heading>().map { it.text }
        assertFalse(headings.contains(ReportSection.SHARES.title))
        assertFalse(headings.contains(ReportSection.CHART.title))
        assertTrue(headings.contains(ReportSection.NOTES.title))
        val table = document.blocks.filterIsInstance<ReportBlock.Table>().single()
        assertTrue(table.rows.all { it[1] == "Серверна" })
        assertTrue(document.blocks.filterIsInstance<ReportBlock.Paragraph>().any { it.text == "Висновок автора" })
    }

    @Test
    fun `прогрес по сторінках доходить до кінця і скидається`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val rig = rig { this.gate = gate; pages = 4 }

        rig.vm.generate()

        assertEquals(ReportProgress.Rendering(4, 4), rig.vm.state.value.progress)
        assertEquals(1f, (rig.vm.state.value.progress as ReportProgress.Rendering).fraction, 0f)
        gate.complete(Unit)
        assertEquals(ReportProgress.Idle, rig.vm.state.value.progress)
    }

    @Test
    fun `поки триває генерація, другий запуск ігнорується`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val rig = rig { this.gate = gate }

        rig.vm.generate()
        rig.vm.generate()
        gate.complete(Unit)

        assertEquals(1, rig.writer.documents.size)
    }

    @Test
    fun `помилка запису пояснюється, а екран повертається у спокій`() = runTest {
        val rig = rig { failure = IOException("На пристрої немає місця") }

        rig.vm.generate()

        val state = rig.vm.state.value
        assertEquals(ReportProgress.Idle, state.progress)
        assertTrue(state.message!!.isError)
        assertTrue(state.message!!.text.contains("На пристрої немає місця"))
        assertTrue(state.reports.isEmpty())
    }

    @Test
    fun `скасування зупиняє генерацію без помилки`() = runTest {
        val rig = rig { neverFinishes = true }

        rig.vm.generate()
        assertTrue(rig.vm.state.value.isRunning)
        rig.vm.cancel()

        val state = rig.vm.state.value
        assertEquals(ReportProgress.Idle, state.progress)
        assertEquals(false, state.message!!.isError)
        assertTrue(state.message!!.text.contains("скасовано"))
        assertTrue(state.reports.isEmpty())
    }

    @Test
    fun `після скасування можна запустити генерацію знову`() = runTest {
        val rig = rig { neverFinishes = true }
        rig.vm.generate()
        rig.vm.cancel()

        rig.writer.neverFinishes = false
        rig.vm.generate()

        assertEquals(2, rig.writer.documents.size)
        assertEquals(1, rig.vm.state.value.reports.size)
    }

    @Test
    fun `об'єкт, зниклий із даних, перестає бути вибраним`() = runTest {
        val local = InMemoryReadingsLocal(readings.toList())
        val store = FakeReportStore()
        val vm = ReportViewModel(
            readings = app.energymonitor.data.ReadingsRepository(local, OfflineRemote()),
            writer = FakeReportWriter(store),
            store = store,
            clock = { now },
            computation = main.dispatcher
        )
        backgroundScope.launch(main.dispatcher) { vm.state.collect { } }
        vm.update { it.copy(objectLabel = "Щит") }
        assertEquals("Щит", vm.state.value.form.objectLabel)

        local.items.value = local.items.value.filter { it.label != "Щит" }

        assertNull(vm.state.value.form.objectLabel)
        assertEquals(listOf("Серверна"), vm.state.value.availableLabels)
    }

    @Test
    fun `порожня база не заважає сформувати звіт`() = runTest {
        val rig = rig(records = emptyArray())
        rig.vm.generate()
        assertEquals(1, rig.writer.documents.size)
        assertNotNull(rig.vm.state.value.reports.singleOrNull())
    }

    @Test
    fun `видалення звіту оновлює список`() = runTest {
        val rig = rig()
        rig.vm.generate()
        val name = rig.vm.state.value.reports.single().name

        rig.vm.delete(name)

        assertTrue(rig.vm.state.value.reports.isEmpty())
        assertEquals("Звіт видалено", rig.vm.state.value.message!!.text)
    }

    @Test
    fun `видалення відсутнього звіту повідомляє про помилку`() = runTest {
        val rig = rig()
        rig.vm.delete("немає.pdf")
        assertTrue(rig.vm.state.value.message!!.isError)
    }
}
