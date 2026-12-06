package app.energymonitor

import app.energymonitor.domain.FileFormat
import app.energymonitor.domain.JournalSort
import app.energymonitor.domain.JournalTime
import app.energymonitor.domain.MeterType
import app.energymonitor.domain.ParseIssue
import app.energymonitor.domain.PeriodPreset
import app.energymonitor.viewmodel.FileJournalViewModel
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
import java.util.TimeZone

@OptIn(ExperimentalCoroutinesApi::class)
class FileJournalViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val utc = TimeZone.getTimeZone("UTC")
    private val now = JournalTime.parse("2026-12-04T12:00:00Z")!!

    private fun entry(label: String, time: String, current: Double = 10.0, type: MeterType = MeterType.SERVER_ROOM) =
        journalEntry(label = label, time = time, current = current, type = type)

    /** state — це stateIn з WhileSubscribed, тож без підписника він не оновлюється: тест підписується на фоні. */
    private fun TestScope.viewModel(store: InMemoryJournalStore): FileJournalViewModel {
        val vm = FileJournalViewModel(store, clock = { now }, zone = utc, computation = main.dispatcher)
        backgroundScope.launch(main.dispatcher) { vm.state.collect { } }
        return vm
    }

    private fun InMemoryJournalStore.withDefaultFile(vararg entries: app.energymonitor.domain.JournalEntry) = apply {
        files[FileFormat.CSV] = entries.toList()
    }

    @Test
    fun `при відкритті файл читається і записи показуються`() = runTest {
        val store = InMemoryJournalStore().withDefaultFile(
            entry("Серверна", "2026-12-03T10:00:00Z"),
            entry("Освітлення", "2026-12-03T11:00:00Z", type = MeterType.LIGHTING)
        )
        val vm = viewModel(store)

        val state = vm.state.value
        assertFalse(state.loading)
        assertEquals(2, state.total)
        assertEquals(2, state.visible.size)
        assertNotNull(state.summary)
        assertEquals(200L, state.fileSizeBytes)
    }

    @Test
    fun `відсутній файл це порожній журнал, а не помилка`() = runTest {
        val vm = viewModel(InMemoryJournalStore())
        val state = vm.state.value
        assertEquals(0, state.total)
        assertNull(state.fileSizeBytes)
        assertNull(state.loadError)
        assertNull(state.summary)
    }

    @Test
    fun `помилка читання показується з причиною`() = runTest {
        val store = InMemoryJournalStore().apply { loadError = "Заголовок CSV не збігається" }
        val vm = viewModel(store)
        assertEquals("Заголовок CSV не збігається", vm.state.value.loadError)
        assertEquals(0, vm.state.value.total)
    }

    @Test
    fun `некоректне число у формі не доходить до файлу`() = runTest {
        val store = InMemoryJournalStore()
        val vm = viewModel(store)

        vm.updateForm { it.copy(label = "Щит", voltage = "abc", current = "10") }
        vm.addEntry()

        assertEquals("Напруга має бути числом", vm.state.value.form.error)
        assertTrue(store.appended.isEmpty())
    }

    @Test
    fun `значення поза межами пояснюється`() = runTest {
        val store = InMemoryJournalStore()
        val vm = viewModel(store)

        vm.updateForm { it.copy(label = "Щит", voltage = "999", current = "10") }
        vm.addEntry()
        assertTrue(vm.state.value.form.error!!.contains("Напруга"))

        vm.updateForm { it.copy(voltage = "230", current = "0") }
        vm.addEntry()
        assertTrue(vm.state.value.form.error!!.contains("Струм"))

        vm.updateForm { it.copy(current = "10", label = "   ") }
        vm.addEntry()
        assertTrue(vm.state.value.form.error!!.contains("назву"))
        assertTrue(store.appended.isEmpty())
    }

    @Test
    fun `редагування поля знімає повідомлення про помилку`() = runTest {
        val vm = viewModel(InMemoryJournalStore())
        vm.updateForm { it.copy(label = "", current = "10") }
        vm.addEntry()
        assertNotNull(vm.state.value.form.error)
        vm.updateForm { it.copy(label = "Щит") }
        assertNull(vm.state.value.form.error)
    }

    @Test
    fun `коректний запис дописується у файл і з'являється у списку`() = runTest {
        val store = InMemoryJournalStore()
        val vm = viewModel(store)

        vm.updateForm {
            it.copy(label = "  Щит №2  ", voltage = "231,5", current = "12.5", powerFactor = "0.9", type = MeterType.HVAC)
        }
        vm.addEntry()

        val saved = store.appended.single()
        assertEquals("Щит №2", saved.label)
        assertEquals(231.5, saved.voltage, 0.0)
        assertEquals(MeterType.HVAC, saved.stationType)
        assertEquals(now, saved.timestampMillis)
        val state = vm.state.value
        assertEquals(1, state.total)
        assertEquals("", state.form.label)
        assertEquals("", state.form.current)
        assertEquals(false, state.notice!!.isError)
        assertTrue(state.notice!!.text.contains("1"))
        assertFalse(state.saving)
    }

    @Test
    fun `збій запису лишає форму заповненою і пояснює причину`() = runTest {
        val store = InMemoryJournalStore().apply { appendError = "У файлі 2 пошкоджених рядків" }
        val vm = viewModel(store)

        vm.updateForm { it.copy(label = "Щит", current = "10") }
        vm.addEntry()

        val state = vm.state.value
        assertTrue(state.notice!!.isError)
        assertEquals("У файлі 2 пошкоджених рядків", state.notice!!.text)
        assertEquals("Щит", state.form.label)
        assertFalse(state.saving)
    }

    @Test
    fun `поки запис триває, другий не стартує`() = runTest {
        val store = InMemoryJournalStore().apply { appendGate = CompletableDeferred() }
        val vm = viewModel(store)
        vm.updateForm { it.copy(label = "Щит", current = "10") }

        vm.addEntry()
        assertTrue(vm.state.value.saving)
        vm.addEntry()
        store.appendGate!!.complete(Unit)

        assertEquals(1, store.appended.size)
        assertFalse(vm.state.value.saving)
    }

    @Test
    fun `перемикання формату читає інший файл`() = runTest {
        val store = InMemoryJournalStore().withDefaultFile(entry("А", "2026-12-03T10:00:00Z"), entry("Б", "2026-12-03T11:00:00Z"))
        store.files[FileFormat.JSON] = listOf(entry("В", "2026-12-03T12:00:00Z"))
        val vm = viewModel(store)
        assertEquals(2, vm.state.value.total)

        vm.setFormat(FileFormat.JSON)

        assertEquals(FileFormat.JSON, vm.state.value.format)
        assertEquals(1, vm.state.value.total)
        assertEquals("В", vm.state.value.visible.single().label)
    }

    @Test
    fun `той самий формат повторно не читається`() = runTest {
        val store = InMemoryJournalStore()
        val vm = viewModel(store)
        val calls = store.loadCalls
        vm.setFormat(FileFormat.CSV)
        assertEquals(calls, store.loadCalls)
    }

    @Test
    fun `готовий період відсікає старі записи без читання файлу`() = runTest {
        val store = InMemoryJournalStore().withDefaultFile(
            entry("Свіжий", "2026-12-04T11:00:00Z"),
            entry("Давній", "2026-12-01T11:00:00Z")
        )
        val vm = viewModel(store)
        val calls = store.loadCalls

        vm.setPreset(PeriodPreset.DAY)
        assertEquals(listOf("Свіжий"), vm.state.value.visible.map { it.label })

        vm.setPreset(PeriodPreset.ALL)
        assertEquals(2, vm.state.value.visible.size)
        assertEquals(calls, store.loadCalls)
    }

    @Test
    fun `власний період діє, а помилкове введення лишає попередній`() = runTest {
        val store = InMemoryJournalStore().withDefaultFile(
            entry("Перший", "2026-12-01T10:00:00Z"),
            entry("Третій", "2026-12-03T10:00:00Z")
        )
        val vm = viewModel(store)

        vm.setRangeText("02.12.2026", "")
        assertNull(vm.state.value.preset)
        assertEquals(listOf("Третій"), vm.state.value.visible.map { it.label })

        vm.setRangeText("вчора", "")
        assertNotNull(vm.state.value.rangeError)
        assertEquals(listOf("Третій"), vm.state.value.visible.map { it.label })

        vm.setRangeText("", "")
        assertNull(vm.state.value.rangeError)
        assertEquals(2, vm.state.value.visible.size)
    }

    @Test
    fun `початок пізніше за кінець є помилкою введення`() = runTest {
        val vm = viewModel(InMemoryJournalStore())
        vm.setRangeText("10.12.2026", "01.12.2026")
        assertNotNull(vm.state.value.rangeError)
    }

    @Test
    fun `фільтр за типом станції`() = runTest {
        val store = InMemoryJournalStore().withDefaultFile(
            entry("Серверна", "2026-12-03T10:00:00Z"),
            entry("Світло", "2026-12-03T11:00:00Z", type = MeterType.LIGHTING)
        )
        val vm = viewModel(store)

        vm.toggleType(MeterType.LIGHTING)
        assertEquals(listOf("Світло"), vm.state.value.visible.map { it.label })

        vm.toggleType(MeterType.LIGHTING)
        assertEquals(2, vm.state.value.visible.size)

        vm.toggleType(MeterType.SERVER_ROOM)
        vm.clearTypes()
        assertEquals(2, vm.state.value.visible.size)
    }

    @Test
    fun `сортування й напрям`() = runTest {
        val store = InMemoryJournalStore().withDefaultFile(
            entry("Слабкий", "2026-12-03T10:00:00Z", current = 5.0),
            entry("Сильний", "2026-12-03T11:00:00Z", current = 25.0)
        )
        val vm = viewModel(store)

        vm.setSort(JournalSort.POWER)
        assertEquals("Сильний", vm.state.value.visible.first().label)
        vm.toggleDirection()
        assertEquals("Слабкий", vm.state.value.visible.first().label)
    }

    @Test
    fun `підсумки й графік рахуються за видимою вибіркою`() = runTest {
        val store = InMemoryJournalStore().withDefaultFile(
            entry("А", "2026-12-02T10:00:00Z"),
            entry("Б", "2026-12-03T10:00:00Z"),
            entry("В", "2026-12-03T11:00:00Z")
        )
        val vm = viewModel(store)
        assertEquals(3, vm.state.value.summary!!.count)
        assertEquals(2, vm.state.value.days.size)

        vm.setRangeText("03.12.2026", "03.12.2026")
        assertEquals(2, vm.state.value.summary!!.count)
        assertEquals(1, vm.state.value.days.size)
    }

    @Test
    fun `демо-набір завантажується лише в порожній журнал`() = runTest {
        val store = InMemoryJournalStore()
        val vm = viewModel(store)

        vm.loadDemo()
        assertEquals(1, store.saved.size)
        assertTrue(vm.state.value.total > 200)

        vm.loadDemo()
        assertEquals(1, store.saved.size)
    }

    @Test
    fun `демо-набір не завантажується поверх даних користувача`() = runTest {
        val store = InMemoryJournalStore().withDefaultFile(entry("Мій", "2026-12-03T10:00:00Z"))
        val vm = viewModel(store)
        vm.loadDemo()
        assertTrue(store.saved.isEmpty())
    }

    @Test
    fun `очищення пошкоджених рядків переписує файл коректними записами`() = runTest {
        val good = entry("Добрий", "2026-12-03T10:00:00Z")
        val store = InMemoryJournalStore().withDefaultFile(good)
        store.issues[FileFormat.CSV] = listOf(ParseIssue(3, "Дата «вчора» не відповідає формату"))
        val vm = viewModel(store)
        assertEquals(1, vm.state.value.issues.size)

        vm.repairFile()

        assertEquals(listOf(good), store.saved.single().second)
        assertTrue(vm.state.value.issues.isEmpty())
        assertTrue(vm.state.value.notice!!.text.contains("1"))
    }

    @Test
    fun `очищення без пошкоджених рядків нічого не робить`() = runTest {
        val store = InMemoryJournalStore().withDefaultFile(entry("Добрий", "2026-12-03T10:00:00Z"))
        val vm = viewModel(store)
        vm.repairFile()
        assertTrue(store.saved.isEmpty())
    }

    @Test
    fun `видалення файлу очищує журнал`() = runTest {
        val store = InMemoryJournalStore().withDefaultFile(entry("А", "2026-12-03T10:00:00Z"))
        val vm = viewModel(store)

        vm.deleteFile()

        assertEquals("Файл видалено", vm.state.value.notice!!.text)
        assertEquals(0, vm.state.value.total)
        assertNull(vm.state.value.fileSizeBytes)
    }

    @Test
    fun `повідомлення можна закрити`() = runTest {
        val store = InMemoryJournalStore().withDefaultFile(entry("А", "2026-12-03T10:00:00Z"))
        val vm = viewModel(store)
        vm.deleteFile()
        vm.dismissNotice()
        assertNull(vm.state.value.notice)
    }
}
