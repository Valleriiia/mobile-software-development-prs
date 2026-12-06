package app.energymonitor

import app.energymonitor.data.MeterDirectory
import app.energymonitor.data.MetersSnapshot
import app.energymonitor.domain.AttachmentKind
import app.energymonitor.domain.AttachmentSort
import app.energymonitor.domain.Meter
import app.energymonitor.domain.MeterType
import app.energymonitor.viewmodel.AttachmentsViewModel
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

@OptIn(ExperimentalCoroutinesApi::class)
class AttachmentsViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private fun meter(id: String, name: String) = Meter(
        id = id,
        name = name,
        building = "Корпус 1",
        floor = 1,
        contractPowerKw = 6.0,
        type = MeterType.SWITCHBOARD
    )

    private val meters = listOf(meter("m1", "Серверна"), meter("m2", "Щит"))
    private val directory = MeterDirectory { Result.success(MetersSnapshot(meters, emptyList())) }

    private fun TestScope.viewModel(
        store: FakeAttachmentStore = FakeAttachmentStore(),
        directory: MeterDirectory = this@AttachmentsViewModelTest.directory
    ): AttachmentsViewModel {
        val vm = AttachmentsViewModel(store, directory)
        backgroundScope.launch(main.dispatcher) { vm.state.collect { } }
        return vm
    }

    @Test
    fun `перший об'єкт вибирається автоматично і його файли завантажуються`() = runTest {
        val store = FakeAttachmentStore()
        store.import("m1", incomingFile("акт.pdf"))
        store.import("m2", incomingFile("інший.pdf"))

        val vm = viewModel(store)

        val state = vm.state.value
        assertEquals("m1", state.selectedMeterId)
        assertEquals(listOf("акт"), state.visible.map { it.displayName })
        assertFalse(state.metersLoading)
        assertEquals("Серверна", state.selectedMeter!!.name)
    }

    @Test
    fun `вибір іншого об'єкта показує його файли`() = runTest {
        val store = FakeAttachmentStore()
        store.import("m1", incomingFile("акт.pdf"))
        store.import("m2", incomingFile("схема.pdf"))
        val vm = viewModel(store)

        vm.selectMeter("m2")

        assertEquals(listOf("схема"), vm.state.value.visible.map { it.displayName })
    }

    @Test
    fun `помилка довідника показується, а повтор її знімає`() = runTest {
        var fail = true
        val flaky = MeterDirectory {
            if (fail) Result.failure(IOException("Немає зв'язку")) else Result.success(MetersSnapshot(meters, emptyList()))
        }
        val vm = viewModel(directory = flaky)
        assertNotNull(vm.state.value.metersError)
        assertNull(vm.state.value.selectedMeterId)

        fail = false
        vm.loadMeters(force = true)

        assertNull(vm.state.value.metersError)
        assertEquals("m1", vm.state.value.selectedMeterId)
    }

    @Test
    fun `порожній довідник не вибирає нічого`() = runTest {
        val vm = viewModel(directory = MeterDirectory { Result.success(MetersSnapshot(emptyList(), emptyList())) })
        assertNull(vm.state.value.selectedMeterId)
        assertTrue(vm.state.value.visible.isEmpty())
    }

    @Test
    fun `імпорт додає файли і підсумовує результат`() = runTest {
        val vm = viewModel()

        vm.import(listOf(incomingFile("а.pdf"), incomingFile("б.jpg")))

        val state = vm.state.value
        assertEquals(2, state.visible.size)
        assertEquals("Додано файлів: 2", state.notice)
        assertFalse(state.importing)
        assertEquals(2, state.summary.count)
    }

    @Test
    fun `відхилені файли пояснюються у повідомленні`() = runTest {
        val store = FakeAttachmentStore().apply { rejected = setOf("вірус.exe", "ще.exe", "і.exe", "четвертий.exe") }
        val vm = viewModel(store)

        vm.import(listOf(incomingFile("добрий.pdf"), incomingFile("вірус.exe"), incomingFile("ще.exe"), incomingFile("і.exe"), incomingFile("четвертий.exe")))

        val notice = vm.state.value.notice!!
        assertTrue(notice, notice.startsWith("Додано файлів: 1. Відхилено: вірус.exe: Непідтримуваний тип"))
        assertTrue(notice, notice.endsWith("(і ще 1)"))
    }

    @Test
    fun `імпорт без вибраного об'єкта або без файлів нічого не робить`() = runTest {
        val store = FakeAttachmentStore()
        val noMeters = viewModel(store, MeterDirectory { Result.success(MetersSnapshot(emptyList(), emptyList())) })
        noMeters.import(listOf(incomingFile("а.pdf")))
        assertTrue(store.items.isEmpty())

        val vm = viewModel(store)
        vm.import(emptyList())
        assertNull(vm.state.value.notice)
    }

    @Test
    fun `перейменування оновлює список`() = runTest {
        val store = FakeAttachmentStore()
        val vm = viewModel(store)
        vm.import(listOf(incomingFile("акт.pdf")))
        val id = vm.state.value.visible.single().id

        val error = vm.rename(id, "Паспорт")

        assertNull(error)
        assertEquals("Паспорт", vm.state.value.visible.single().displayName)
    }

    @Test
    fun `некоректна назва повертає причину і нічого не змінює`() = runTest {
        val vm = viewModel()
        vm.import(listOf(incomingFile("акт.pdf"), incomingFile("схема.pdf")))
        val first = vm.state.value.visible.first { it.displayName == "акт" }

        assertNotNull(vm.rename(first.id, "   "))
        assertNotNull(vm.rename(first.id, "схема"))
        assertNotNull(vm.rename(first.id, "а/б"))
        assertTrue(vm.state.value.visible.any { it.displayName == "акт" })
    }

    @Test
    fun `перейменування видаленого файлу повідомляє про це`() = runTest {
        val vm = viewModel()
        assertEquals("Файл уже видалено", vm.rename("немає", "Назва"))
    }

    @Test
    fun `видалення прибирає файл зі списку`() = runTest {
        val vm = viewModel()
        vm.import(listOf(incomingFile("акт.pdf")))
        val id = vm.state.value.visible.single().id

        vm.delete(id)

        assertTrue(vm.state.value.visible.isEmpty())
        assertEquals("Файл видалено", vm.state.value.notice)
    }

    @Test
    fun `фільтр за типом і сортування застосовуються до списку`() = runTest {
        val vm = viewModel()
        vm.import(listOf(incomingFile("а.pdf"), incomingFile("б.jpg"), incomingFile("в.docx")))

        vm.setKind(AttachmentKind.IMAGE)
        assertEquals(listOf("б"), vm.state.value.visible.map { it.displayName })

        vm.setKind(null)
        vm.setSort(AttachmentSort.NAME)
        vm.toggleDirection()
        assertEquals(listOf("а", "б", "в"), vm.state.value.visible.map { it.displayName })
        vm.toggleDirection()
        assertEquals(listOf("в", "б", "а"), vm.state.value.visible.map { it.displayName })
    }

    @Test
    fun `режим відображення й повідомлення`() = runTest {
        val vm = viewModel()
        assertTrue(vm.state.value.gridMode)
        vm.setGridMode(false)
        assertFalse(vm.state.value.gridMode)

        vm.showNotice("Немає програми для відкриття")
        assertEquals("Немає програми для відкриття", vm.state.value.notice)
        vm.dismissNotice()
        assertNull(vm.state.value.notice)
    }
}
